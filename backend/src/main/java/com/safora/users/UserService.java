package com.safora.users;

import com.safora.auth.CryptoUtils;
import com.safora.auth.RefreshTokenService;
import com.safora.auth.UserMfaRepository;
import com.safora.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final RefreshTokenService refreshTokenService;
    private final UserMfaRepository userMfaRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    public UserService(UserRepository userRepository,
                       RefreshTokenService refreshTokenService,
                       UserMfaRepository userMfaRepository,
                       PasswordEncoder passwordEncoder,
                       JdbcTemplate jdbcTemplate) {
        this.userRepository = userRepository;
        this.refreshTokenService = refreshTokenService;
        this.userMfaRepository = userMfaRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(UUID userId) {
        User user = userRepository.findById(userId)
                .filter(u -> u.getStatus() != UserStatus.DELETED)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required."));
        UUID shopId = resolveShopId(user);
        return new UserProfileResponse(
                user.getId(), user.getName(), user.getPhone(), user.getEmail(),
                user.getRole(), user.getStatus(), user.isMustChangePassword(),
                user.getPrivacyAcceptedAt(), shopId
        );
    }

    private UUID resolveShopId(User user) {
        if (user.getRole() == UserRole.STAFF) {
            List<UUID> ids = jdbcTemplate.queryForList(
                    "SELECT shop_id FROM shop_staff WHERE user_id = ? AND active = true LIMIT 1",
                    UUID.class, user.getId());
            return ids.isEmpty() ? null : ids.getFirst();
        }
        if (user.getRole() == UserRole.OWNER) {
            List<UUID> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM shops WHERE owner_id = ? ORDER BY created_at DESC LIMIT 1",
                    UUID.class, user.getId());
            return ids.isEmpty() ? null : ids.getFirst();
        }
        return null;
    }

    @Transactional
    public void deleteAndAnonymize(UUID userId) {
        User user = userRepository.findById(userId)
                .filter(u -> u.getStatus() != UserStatus.DELETED)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required."));

        Instant now = Instant.now();
        refreshTokenService.revokeAllForUser(userId, now);
        userMfaRepository.deleteByUserId(userId);
        jdbcTemplate.update("DELETE FROM device_tokens WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM vehicles WHERE customer_id = ?", userId);

        String unusableHash = passwordEncoder.encode(CryptoUtils.generateOpaqueToken());
        user.anonymize(unusableHash, now);
        userRepository.save(user);
    }
}
