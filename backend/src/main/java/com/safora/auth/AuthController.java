package com.safora.auth;

import com.safora.common.ApiException;
import com.safora.config.AuthUserPrincipal;
import com.safora.config.ClientIpResolver;
import com.safora.config.InMemoryRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final OtpService otpService;
    private final AuthCookies authCookies;
    private final ClientIpResolver clientIpResolver;
    private final InMemoryRateLimiter rateLimiter;

    public AuthController(AuthService authService,
                          OtpService otpService,
                          AuthCookies authCookies,
                          ClientIpResolver clientIpResolver,
                          InMemoryRateLimiter rateLimiter) {
        this.authService = authService;
        this.otpService = otpService;
        this.authCookies = authCookies;
        this.clientIpResolver = clientIpResolver;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping("/csrf")
    public ResponseEntity<AuthDtos.CsrfResponse> csrf(HttpServletResponse response) {
        String token = CryptoUtils.generateOpaqueToken();
        authCookies.issueCsrfCookie(response, token);
        return ResponseEntity.ok(new AuthDtos.CsrfResponse(token));
    }

    @PostMapping("/register")
    public ResponseEntity<AuthDtos.AuthResponse> register(@Valid @RequestBody AuthDtos.RegisterRequest request,
                                                          HttpServletRequest httpRequest,
                                                          HttpServletResponse httpResponse) {
        enforceRateLimit("register:" + clientIpResolver.resolve(httpRequest), 10, Duration.ofMinutes(15), httpResponse);
        AuthService.IssuedSession session = authService.register(request);
        if (session.clientType() == ClientType.WEB) {
            authCookies.setAuthCookies(httpResponse, session.accessToken(), session.refreshToken());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(session.toResponseBody());
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody AuthDtos.LoginRequest request,
                                   HttpServletRequest httpRequest,
                                   HttpServletResponse httpResponse) {
        String ip = clientIpResolver.resolve(httpRequest);
        enforceRateLimit("login:" + ip, 10, Duration.ofMinutes(1), httpResponse);
        enforceRateLimit("login-id:" + request.identifier().trim().toLowerCase(Locale.ROOT), 10, Duration.ofMinutes(1), httpResponse);

        AuthService.LoginOutcome outcome = authService.login(request);
        if (outcome.isMfaRequired()) {
            return ResponseEntity.ok(outcome.mfaChallenge());
        }
        AuthService.IssuedSession session = outcome.session();
        if (session.clientType() == ClientType.WEB) {
            authCookies.setAuthCookies(httpResponse, session.accessToken(), session.refreshToken());
        }
        return ResponseEntity.ok(session.toResponseBody());
    }

    @PostMapping("/admin/verify-totp")
    public ResponseEntity<AuthDtos.AuthResponse> verifyTotp(@Valid @RequestBody AuthDtos.VerifyTotpRequest request,
                                                            HttpServletRequest httpRequest,
                                                            HttpServletResponse httpResponse) {
        enforceRateLimit("totp:" + clientIpResolver.resolve(httpRequest), 10, Duration.ofMinutes(1), httpResponse);
        AuthService.IssuedSession session = authService.verifyAdminTotp(request);
        if (session.clientType() == ClientType.WEB) {
            authCookies.setAuthCookies(httpResponse, session.accessToken(), session.refreshToken());
        }
        return ResponseEntity.ok(session.toResponseBody());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthDtos.AuthResponse> refresh(@RequestBody(required = false) AuthDtos.RefreshRequest request,
                                                         HttpServletRequest httpRequest,
                                                         HttpServletResponse httpResponse) {
        enforceRateLimit("refresh:" + clientIpResolver.resolve(httpRequest), 30, Duration.ofMinutes(1), httpResponse);
        String rawToken = resolveRefreshToken(request == null ? null : request.refreshToken(), httpRequest);
        AuthService.IssuedSession session = authService.refresh(rawToken);
        if (session.clientType() == ClientType.WEB) {
            authCookies.setAuthCookies(httpResponse, session.accessToken(), session.refreshToken());
        }
        return ResponseEntity.ok(session.toResponseBody());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestBody(required = false) AuthDtos.LogoutRequest request,
                                       HttpServletRequest httpRequest,
                                       HttpServletResponse httpResponse) {
        String rawToken = resolveRefreshToken(request == null ? null : request.refreshToken(), httpRequest);
        if (rawToken != null && !rawToken.isBlank()) {
            authService.logout(rawToken);
        }
        authCookies.clearAuthCookies(httpResponse);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<AuthDtos.MessageResponse> changePassword(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody AuthDtos.ChangePasswordRequest request,
            HttpServletRequest httpRequest) {
        String keepToken = resolveRefreshToken(request.refreshToken(), httpRequest);
        authService.changePassword(principal.userId(), request, keepToken);
        return ResponseEntity.ok(new AuthDtos.MessageResponse("Password updated."));
    }

    @PostMapping("/otp/request")
    public ResponseEntity<AuthDtos.OtpRequestResponse> requestOtp(@Valid @RequestBody AuthDtos.OtpRequest request,
                                                                  HttpServletRequest httpRequest,
                                                                  HttpServletResponse httpResponse) {
        enforceRateLimit("otp-req-ip:" + clientIpResolver.resolve(httpRequest), 10, Duration.ofMinutes(5), httpResponse);
        enforceRateLimit("otp-req-phone:" + request.phone(), 5, Duration.ofMinutes(5), httpResponse);
        return ResponseEntity.ok(otpService.request(request));
    }

    @PostMapping("/otp/verify")
    public ResponseEntity<AuthDtos.OtpVerifyResponse> verifyOtp(@Valid @RequestBody AuthDtos.OtpVerifyRequest request,
                                                                HttpServletRequest httpRequest,
                                                                HttpServletResponse httpResponse) {
        enforceRateLimit("otp-ver:" + clientIpResolver.resolve(httpRequest), 15, Duration.ofMinutes(5), httpResponse);
        return ResponseEntity.ok(otpService.verify(request));
    }

    private String resolveRefreshToken(String bodyToken, HttpServletRequest request) {
        if (bodyToken != null && !bodyToken.isBlank()) {
            return bodyToken;
        }
        return AuthCookies.readCookie(request, AuthCookies.REFRESH_COOKIE).orElse(null);
    }

    private void enforceRateLimit(String key, int maxRequests, Duration window, HttpServletResponse response) {
        InMemoryRateLimiter.Result result = rateLimiter.tryAcquire(key, maxRequests, window);
        if (!result.allowed()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(result.retryAfterSeconds()));
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests. Please try again later.");
        }
    }
}
