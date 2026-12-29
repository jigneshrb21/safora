package com.safora.auth;

import com.safora.common.ApiException;
import com.safora.config.SaforaProperties;
import com.safora.users.User;
import com.safora.users.UserProfileResponse;
import com.safora.users.UserRepository;
import com.safora.users.UserRole;
import com.safora.users.UserStatus;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final UserMfaRepository userMfaRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final TotpService totpService;
    private final SaforaProperties properties;

    public AuthService(UserRepository userRepository,
                       UserMfaRepository userMfaRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService,
                       TotpService totpService,
                       SaforaProperties properties) {
        this.userRepository = userRepository;
        this.userMfaRepository = userMfaRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.totpService = totpService;
        this.properties = properties;
    }

    @Transactional
    public IssuedSession register(AuthDtos.RegisterRequest request) {
        if (request.role() != UserRole.CUSTOMER && request.role() != UserRole.OWNER) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Only CUSTOMER or OWNER accounts can be registered publicly.",
                    Map.of("role", "Must be CUSTOMER or OWNER."));
        }
        String phone = request.phone().trim();
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsActiveByPhone(phone)) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_PHONE", "Phone number is already registered.");
        }
        if (userRepository.existsActiveByEmail(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_EMAIL", "Email is already registered.");
        }

        Instant now = Instant.now();
        User user = new User(
                request.name().trim(),
                phone,
                email,
                passwordEncoder.encode(request.password()),
                request.role(),
                false,
                now
        );
        userRepository.save(user);
        return issueSession(user, request.effectiveClientType(), now);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public LoginOutcome login(AuthDtos.LoginRequest request) {
        Instant now = Instant.now();
        String identifier = request.identifier().trim();
        Optional<User> userOpt = findByIdentifierForUpdate(identifier);

        if (userOpt.isEmpty()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid credentials.");
        }

        User user = userOpt.get();
        if (user.getStatus() == UserStatus.SUSPENDED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_SUSPENDED", "Account is suspended.");
        }
        if (user.getStatus() == UserStatus.DELETED) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid credentials.");
        }
        if (user.isLocked(now)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                    "Account is temporarily locked due to too many failed login attempts.");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            user.recordFailedLogin(properties.loginMaxAttempts(), properties.loginLockoutMinutes(), now);
            userRepository.save(user);
            if (user.isLocked(now)) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                        "Account is temporarily locked due to too many failed login attempts.");
            }
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid credentials.");
        }

        if (user.getRole() == UserRole.ADMIN) {
            userMfaRepository.findByUserIdAndMethod(user.getId(), "TOTP")
                    .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "MFA_NOT_CONFIGURED",
                            "Admin TOTP is not configured. Run the server setup-totp command."));
            String challengeToken = jwtService.generateMfaChallengeToken(user, now);
            return LoginOutcome.mfaChallenge(new AuthDtos.MfaChallengeResponse(true, challengeToken));
        }

        user.resetLoginFailures(now);
        userRepository.save(user);
        return LoginOutcome.session(issueSession(user, request.effectiveClientType(), now));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public IssuedSession verifyAdminTotp(AuthDtos.VerifyTotpRequest request) {
        Instant now = Instant.now();
        UUID userId = jwtService.parseMfaChallengeToken(request.mfaChallengeToken())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Invalid MFA challenge token."));

        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Invalid MFA challenge token."));

        if (user.getRole() != UserRole.ADMIN || user.getStatus() == UserStatus.DELETED) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Invalid MFA challenge token.");
        }
        if (user.getStatus() == UserStatus.SUSPENDED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_SUSPENDED", "Account is suspended.");
        }
        if (user.isLocked(now)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                    "Account is temporarily locked due to too many failed attempts.");
        }

        UserMfa mfa = userMfaRepository.findByUserIdAndMethod(userId, "TOTP")
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOTP", "TOTP is not configured."));

        String secret = CryptoUtils.decryptAesGcm(mfa.getSecretEncrypted(), properties.decodedMfaEncryptionKey());
        OptionalLong matchedStep = totpService.findMatchingStep(secret, request.code(), now);
        if (matchedStep.isEmpty()) {
            user.recordFailedLogin(properties.loginMaxAttempts(), properties.loginLockoutMinutes(), now);
            userRepository.save(user);
            if (user.isLocked(now)) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                        "Account is temporarily locked due to too many failed attempts.");
            }
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOTP", "Invalid authenticator code.");
        }

        if (mfa.getLastUsedStep() != null && matchedStep.getAsLong() <= mfa.getLastUsedStep()) {
            user.recordFailedLogin(properties.loginMaxAttempts(), properties.loginLockoutMinutes(), now);
            userRepository.save(user);
            if (user.isLocked(now)) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                        "Account is temporarily locked due to too many failed attempts.");
            }
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOTP",
                    "This authenticator code has already been used.");
        }

        mfa.markStepUsed(matchedStep.getAsLong(), now);
        userMfaRepository.save(mfa);
        user.resetLoginFailures(now);
        userRepository.save(user);
        return issueSession(user, request.effectiveClientType(), now);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public IssuedSession refresh(String rawRefreshToken) {
        Instant now = Instant.now();
        RefreshTokenService.RotatedRefreshToken rotated = refreshTokenService.rotate(rawRefreshToken, now);
        User user = userRepository.findById(rotated.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Invalid refresh token."));

        if (user.getStatus() == UserStatus.SUSPENDED) {
            refreshTokenService.revokeAllForUser(user.getId(), now);
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_SUSPENDED", "Account is suspended.");
        }
        if (user.getStatus() == UserStatus.DELETED) {
            refreshTokenService.revokeAllForUser(user.getId(), now);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Invalid refresh token.");
        }

        String accessToken = jwtService.generateAccessToken(user, now);
        return new IssuedSession(
                UserProfileResponse.from(user),
                accessToken,
                rotated.issued().rawToken(),
                jwtService.getAccessTtlSeconds(),
                rotated.clientType()
        );
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeByRawToken(rawRefreshToken, Instant.now());
    }

    @Transactional
    public void changePassword(UUID userId, AuthDtos.ChangePasswordRequest request, String keepRefreshToken) {
        Instant now = Instant.now();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required."));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Current password is incorrect.");
        }

        user.changePassword(passwordEncoder.encode(request.newPassword()), false, now);
        userRepository.save(user);
        refreshTokenService.revokeOthersForUser(userId, keepRefreshToken, now);
    }

    private IssuedSession issueSession(User user, ClientType clientType, Instant now) {
        String accessToken = jwtService.generateAccessToken(user, now);
        RefreshTokenService.IssuedRefreshToken refresh = refreshTokenService.issue(user.getId(), clientType, now);
        return new IssuedSession(
                UserProfileResponse.from(user),
                accessToken,
                refresh.rawToken(),
                jwtService.getAccessTtlSeconds(),
                clientType
        );
    }

    private Optional<User> findByIdentifierForUpdate(String identifier) {
        if (identifier.contains("@")) {
            return userRepository.findActiveByEmailForUpdate(identifier.toLowerCase(Locale.ROOT));
        }
        return userRepository.findActiveByPhoneForUpdate(identifier);
    }

    public record IssuedSession(
            UserProfileResponse user,
            String accessToken,
            String refreshToken,
            long expiresInSeconds,
            ClientType clientType
    ) {
        public AuthDtos.AuthResponse toResponseBody() {
            if (clientType == ClientType.WEB) {
                return new AuthDtos.AuthResponse(user, null, null, expiresInSeconds);
            }
            return new AuthDtos.AuthResponse(user, accessToken, refreshToken, expiresInSeconds);
        }
    }

    public record LoginOutcome(IssuedSession session, AuthDtos.MfaChallengeResponse mfaChallenge) {
        static LoginOutcome session(IssuedSession session) {
            return new LoginOutcome(session, null);
        }

        static LoginOutcome mfaChallenge(AuthDtos.MfaChallengeResponse challenge) {
            return new LoginOutcome(null, challenge);
        }

        public boolean isMfaRequired() {
            return mfaChallenge != null;
        }
    }
}
