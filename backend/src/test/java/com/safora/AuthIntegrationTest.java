package com.safora;

import com.safora.audit.AuditAction;
import com.safora.audit.AuditLog;
import com.safora.audit.AuditLogRepository;
import com.safora.auth.AdminCliRunner;
import com.safora.auth.AuthCookies;
import com.safora.auth.DummyOtpSender;
import com.safora.auth.JwtService;
import com.safora.auth.OtpPurpose;
import com.safora.auth.OtpSender;
import com.safora.auth.StaffAccountService;
import com.safora.auth.TotpService;
import com.safora.common.ErrorResponseWriter;
import com.safora.config.AuthUserPrincipal;
import com.safora.config.InMemoryRateLimiter;
import com.safora.config.JwtAuthenticationFilter;
import com.safora.config.MustChangePasswordFilter;
import com.safora.users.User;
import com.safora.users.UserRepository;
import com.safora.users.UserStatus;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestPropertySource(properties = {
        "safora.app-env=test",
        "safora.otp-provider=dummy",
        "safora.allowed-origin=https://app.safora.test",
        "safora.cookie-secure=true",
        "safora.login-max-attempts=5",
        "safora.login-lockout-minutes=15"
})
class AuthIntegrationTest {

    private static final String ORIGIN = "https://app.safora.test";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void registerDynamicKeys(DynamicPropertyRegistry registry) {
        SecureRandom random = new SecureRandom();
        byte[] jwtBytes = new byte[32];
        byte[] mfaBytes = new byte[32];
        byte[] proxyBytes = new byte[24];
        byte[] startCodeBytes = new byte[32];
        random.nextBytes(jwtBytes);
        random.nextBytes(mfaBytes);
        random.nextBytes(proxyBytes);
        random.nextBytes(startCodeBytes);
        registry.add("safora.jwt-secret", () -> Base64.getEncoder().encodeToString(jwtBytes));
        registry.add("safora.mfa-encryption-key", () -> Base64.getEncoder().encodeToString(mfaBytes));
        registry.add("safora.proxy-shared-secret", () -> Base64.getEncoder().encodeToString(proxyBytes));
        registry.add("safora.start-code-key", () -> Base64.getEncoder().encodeToString(startCodeBytes));
    }

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private StaffAccountService staffAccountService;

    @Autowired
    private AdminCliRunner adminCliRunner;

    @Autowired
    private TotpService totpService;

    @Autowired
    private OtpSender otpSender;

    @Autowired
    private InMemoryRateLimiter rateLimiter;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void resetState() {
        rateLimiter.clear();
        jdbcTemplate.execute("TRUNCATE audit_log, refresh_tokens, otp_challenges, user_mfa, device_tokens, vehicles, users CASCADE");
    }

    @Test
    void registerLoginLockoutAndImmediateSuspensionWork() throws Exception {
        // Reject ADMIN registration
        HttpResponse<String> badRole = post("/api/v1/auth/register", """
                {"name":"Hacker","phone":"9876543210","email":"h@example.com","password":"password123","role":"ADMIN","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        assertThat(badRole.statusCode()).isEqualTo(400);

        // Register customer
        HttpResponse<String> reg = post("/api/v1/auth/register", """
                {"name":"Aarav","phone":"9876543210","email":"aarav@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        assertThat(reg.statusCode()).isEqualTo(201);
        String accessToken = extractJson(reg.body(), "accessToken");
        assertThat(accessToken).isNotBlank();

        // Duplicate phone & email rejected
        HttpResponse<String> dupPhone = post("/api/v1/auth/register", """
                {"name":"B","phone":"9876543210","email":"b@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        assertThat(dupPhone.statusCode()).isEqualTo(409);
        assertThat(dupPhone.body()).contains("DUPLICATE_PHONE");

        HttpResponse<String> dupEmail = post("/api/v1/auth/register", """
                {"name":"B","phone":"9876543211","email":"AARAV@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        assertThat(dupEmail.statusCode()).isEqualTo(409);
        assertThat(dupEmail.body()).contains("DUPLICATE_EMAIL");

        // Login by email works
        HttpResponse<String> loginByEmail = post("/api/v1/auth/login", """
                {"identifier":"aarav@example.com","password":"password123","clientType":"MOBILE"}
                """, Map.of());
        assertThat(loginByEmail.statusCode()).isEqualTo(200);

        // 5 failed logins lock account in DB
        for (int i = 0; i < 4; i++) {
            HttpResponse<String> fail = post("/api/v1/auth/login", """
                    {"identifier":"9876543210","password":"wrongpass","clientType":"MOBILE"}
                    """, Map.of());
            assertThat(fail.statusCode()).isEqualTo(401);
        }
        HttpResponse<String> locked = post("/api/v1/auth/login", """
                {"identifier":"9876543210","password":"wrongpass","clientType":"MOBILE"}
                """, Map.of());
        assertThat(locked.statusCode()).isEqualTo(429);
        assertThat(locked.body()).contains("ACCOUNT_LOCKED");

        // Valid password still rejected while locked
        HttpResponse<String> lockedValid = post("/api/v1/auth/login", """
                {"identifier":"9876543210","password":"password123","clientType":"MOBILE"}
                """, Map.of());
        assertThat(lockedValid.statusCode()).isEqualTo(429);

        // Suspend user in DB -> previously issued valid JWT loses access immediately
        User user = userRepository.findActiveByPhone("9876543210").orElseThrow();
        user.updateStatus(UserStatus.SUSPENDED, Instant.now());
        userRepository.save(user);

        HttpResponse<String> meAfterSuspend = get("/api/v1/users/me",
                Map.of("Authorization", "Bearer " + accessToken));
        assertThat(meAfterSuspend.statusCode()).isEqualTo(403);
        assertThat(meAfterSuspend.body()).contains("ACCOUNT_SUSPENDED");
    }

    @Test
    void refreshRotationReuseDetectionAndLogoutWork() throws Exception {
        HttpResponse<String> reg = post("/api/v1/auth/register", """
                {"name":"Riya","phone":"9123456789","email":"riya@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        String refresh1 = extractJson(reg.body(), "refreshToken");

        // Refresh without access token works and rotates
        HttpResponse<String> rot = post("/api/v1/auth/refresh",
                "{\"refreshToken\":\"" + refresh1 + "\"}", Map.of());
        assertThat(rot.statusCode()).isEqualTo(200);
        String refresh2 = extractJson(rot.body(), "refreshToken");
        assertThat(refresh2).isNotBlank().isNotEqualTo(refresh1);

        // Reusing revoked refresh1 revokes refresh2 as well (compromise detection)
        HttpResponse<String> reuse = post("/api/v1/auth/refresh",
                "{\"refreshToken\":\"" + refresh1 + "\"}", Map.of());
        assertThat(reuse.statusCode()).isEqualTo(401);

        HttpResponse<String> afterReuse = post("/api/v1/auth/refresh",
                "{\"refreshToken\":\"" + refresh2 + "\"}", Map.of());
        assertThat(afterReuse.statusCode()).isEqualTo(401);

        // Logout is idempotent
        HttpResponse<String> logout = post("/api/v1/auth/logout",
                "{\"refreshToken\":\"" + refresh2 + "\"}", Map.of());
        assertThat(logout.statusCode()).isEqualTo(204);
    }

    @Test
    void webCookiesRequireCsrfAndMatchingOrigin() throws Exception {
        HttpResponse<String> csrfRes = get("/api/v1/auth/csrf", Map.of());
        assertThat(csrfRes.statusCode()).isEqualTo(200);
        String csrfToken = extractJson(csrfRes.body(), "csrfToken");

        // Register with WEB clientType and valid Origin -> cookies set, tokens omitted from JSON
        HttpResponse<String> webReg = post("/api/v1/auth/register", """
                {"name":"WebUser","phone":"9000100001","email":"web@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"WEB"}
                """, Map.of("Origin", ORIGIN));
        assertThat(webReg.statusCode()).isEqualTo(201);
        assertThat(webReg.body()).doesNotContain("accessToken").doesNotContain("refreshToken");

        List<String> setCookies = webReg.headers().allValues("Set-Cookie");
        assertThat(setCookies).anyMatch(c -> c.startsWith(AuthCookies.ACCESS_COOKIE + "=") && c.contains("HttpOnly") && c.contains("Secure") && c.contains("SameSite=Lax"));
        assertThat(setCookies).anyMatch(c -> c.startsWith(AuthCookies.REFRESH_COOKIE + "=") && c.contains("Path=/api/v1/auth") && c.contains("HttpOnly"));

        String cookieHeader = buildCookieHeader(setCookies) + "; " + AuthCookies.CSRF_COOKIE + "=" + csrfToken;

        // Cookie request without CSRF header -> 403
        HttpResponse<String> noCsrf = post("/api/v1/auth/refresh", "{}",
                Map.of("Origin", ORIGIN, "Cookie", cookieHeader));
        assertThat(noCsrf.statusCode()).isEqualTo(403);

        // Cookie request with bad Origin -> 403
        HttpResponse<String> badOrigin = post("/api/v1/auth/refresh", "{}",
                Map.of("Origin", "https://evil.example", "Cookie", cookieHeader, AuthCookies.CSRF_HEADER, csrfToken));
        assertThat(badOrigin.statusCode()).isEqualTo(403);

        // Cookie request with valid CSRF + matching Origin -> 200
        HttpResponse<String> okRefresh = post("/api/v1/auth/refresh", "{}",
                Map.of("Origin", ORIGIN, "Cookie", cookieHeader, AuthCookies.CSRF_HEADER, csrfToken));
        assertThat(okRefresh.statusCode()).isEqualTo(200);
        assertThat(okRefresh.body()).doesNotContain("accessToken").doesNotContain("refreshToken");
    }

    @Test
    void spoofedForwardedForCannotBypassRateLimit() throws Exception {
        for (int i = 0; i < 10; i++) {
            HttpResponse<String> res = post("/api/v1/auth/login",
                    "{\"identifier\":\"nobody" + i + "@example.com\",\"password\":\"bad\",\"clientType\":\"MOBILE\"}",
                    Map.of("X-Forwarded-For", "1.2.3." + i + ", 198.51.100.77"));
            assertThat(res.statusCode()).isEqualTo(401);
        }
        // 11th request with a brand-new spoofed leftmost IP still shares rightmost Render IP bucket
        HttpResponse<String> limited = post("/api/v1/auth/login",
                "{\"identifier\":\"nobody99@example.com\",\"password\":\"bad\",\"clientType\":\"MOBILE\"}",
                Map.of("X-Forwarded-For", "203.0.113.250, 198.51.100.77"));
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.body()).contains("RATE_LIMITED");
    }

    @Test
    void adminCliTotpLoginAuditLogAndStaffForcedPasswordChangeWork() throws Exception {
        // Admin creation & TOTP via server CLI service
        String otpAuthUri = adminCliRunner.createAdmin("Super Admin", "9800000001", "admin@safora.in", "AdminPass123!");
        String secret = extractSecretFromOtpAuth(otpAuthUri);

        // Step 1 returns mfaChallengeToken (NOT usable as access token)
        HttpResponse<String> step1 = post("/api/v1/auth/login", """
                {"identifier":"admin@safora.in","password":"AdminPass123!","clientType":"MOBILE"}
                """, Map.of());
        assertThat(step1.statusCode()).isEqualTo(200);
        assertThat(step1.body()).contains("\"mfaRequired\":true");
        String challenge = extractJson(step1.body(), "mfaChallengeToken");

        HttpResponse<String> abuse = get("/api/v1/users/me", Map.of("Authorization", "Bearer " + challenge));
        assertThat(abuse.statusCode()).isEqualTo(401);

        // Wrong TOTP fails
        HttpResponse<String> badTotp = post("/api/v1/auth/admin/verify-totp",
                "{\"mfaChallengeToken\":\"" + challenge + "\",\"code\":\"000000\",\"clientType\":\"MOBILE\"}",
                Map.of());
        // If generated happened to be 000000 (1 in 1M), use 111111
        if (badTotp.statusCode() == 200) {
            badTotp = post("/api/v1/auth/admin/verify-totp",
                    "{\"mfaChallengeToken\":\"" + challenge + "\",\"code\":\"111111\",\"clientType\":\"MOBILE\"}",
                    Map.of());
        }
        assertThat(badTotp.statusCode()).isEqualTo(401);

        // Valid TOTP succeeds
        String validCode = totpService.generateCodeAt(secret, Instant.now());
        HttpResponse<String> step2 = post("/api/v1/auth/admin/verify-totp",
                "{\"mfaChallengeToken\":\"" + challenge + "\",\"code\":\"" + validCode + "\",\"clientType\":\"MOBILE\"}",
                Map.of());
        assertThat(step2.statusCode()).isEqualTo(200);
        String adminAccess = extractJson(step2.body(), "accessToken");
        String adminRefresh = extractJson(step2.body(), "refreshToken");

        // Reset TOTP revokes sessions and writes audit_log
        adminCliRunner.resetTotp("admin@safora.in");
        HttpResponse<String> revokedRefresh = post("/api/v1/auth/refresh",
                "{\"refreshToken\":\"" + adminRefresh + "\"}", Map.of());
        assertThat(revokedRefresh.statusCode()).isEqualTo(401);

        User admin = userRepository.findActiveByEmail("admin@safora.in").orElseThrow();
        List<AuditLog> adminAudits = auditLogRepository.findByTargetUserIdOrderByCreatedAtDesc(admin.getId());
        assertThat(adminAudits).extracting(AuditLog::getAction)
                .contains(AuditAction.ADMIN_CREATED, AuditAction.ADMIN_MFA_SETUP, AuditAction.ADMIN_MFA_RESET);
        assertThat(adminAudits.toString()).doesNotContain("AdminPass123!").doesNotContain(secret);

        // Staff created phone-only (email optional) with forced password change
        User staff = staffAccountService.createStaffAccount(admin.getId(), null, "Ravi", "9800000002", null,
                "TempPass123!", "127.0.0.1");
        assertThat(staff.isMustChangePassword()).isTrue();
        assertThat(staff.getEmail()).isNull();

        HttpResponse<String> staffLogin = post("/api/v1/auth/login", """
                {"identifier":"9800000002","password":"TempPass123!","clientType":"MOBILE"}
                """, Map.of());
        assertThat(staffLogin.statusCode()).isEqualTo(200);
        String staffAccess = extractJson(staffLogin.body(), "accessToken");

        // Blocked on role endpoint until password is changed
        HttpResponse<String> blocked = get("/api/v1/__test_roles/staff",
                Map.of("Authorization", "Bearer " + staffAccess));
        assertThat(blocked.statusCode()).isEqualTo(403);
        assertThat(blocked.body()).contains("PASSWORD_CHANGE_REQUIRED");

        // Allowed on GET /users/me and POST /auth/change-password
        assertThat(get("/api/v1/users/me", Map.of("Authorization", "Bearer " + staffAccess)).statusCode())
                .isEqualTo(200);

        HttpResponse<String> changed = post("/api/v1/auth/change-password", """
                {"currentPassword":"TempPass123!","newPassword":"NewStrongPassword1!"}
                """, Map.of("Authorization", "Bearer " + staffAccess));
        assertThat(changed.statusCode()).isEqualTo(200);

        // Same JWT now passes immediately because DB flag is checked on every request!
        assertThat(get("/api/v1/__test_roles/staff", Map.of("Authorization", "Bearer " + staffAccess)).statusCode())
                .isEqualTo(200);

        // Audit log records staff changes with zero password leakage
        staffAccountService.deactivateStaff(admin.getId(), staff.getId(), null, "127.0.0.1");
        assertThat(get("/api/v1/__test_roles/staff", Map.of("Authorization", "Bearer " + staffAccess)).statusCode())
                .isEqualTo(403);
        staffAccountService.reactivateStaff(admin.getId(), staff.getId(), null, "127.0.0.1");
        List<AuditLog> staffAudits = auditLogRepository.findByTargetUserIdOrderByCreatedAtDesc(staff.getId());
        assertThat(staffAudits).extracting(AuditLog::getAction)
                .contains(AuditAction.STAFF_CREATED, AuditAction.STAFF_DEACTIVATED, AuditAction.STAFF_REACTIVATED);
        assertThat(staffAudits.toString()).doesNotContain("TempPass123!");
        assertThat(adminAccess).isNotBlank();
    }

    @Test
    void roleIsolationAndOwnershipChecksEnforced() throws Exception {
        String customerToken = extractJson(post("/api/v1/auth/register", """
                {"name":"Cust","phone":"9700000001","email":"c1@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of()).body(), "accessToken");
        UUID customerId = userRepository.findActiveByPhone("9700000001").orElseThrow().getId();

        String otherCustomerToken = extractJson(post("/api/v1/auth/register", """
                {"name":"Cust2","phone":"9700000002","email":"c2@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of()).body(), "accessToken");

        String ownerToken = extractJson(post("/api/v1/auth/register", """
                {"name":"Own","phone":"9700000003","email":"o1@example.com","password":"password123","role":"OWNER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of()).body(), "accessToken");

        User staff = staffAccountService.createStaffAccount(null, null, "Stf", "9700000004", null, "StaffPass123!", "127.0.0.1");
        String staffTokenTemp = extractJson(post("/api/v1/auth/login", """
                {"identifier":"9700000004","password":"StaffPass123!","clientType":"MOBILE"}
                """, Map.of()).body(), "accessToken");
        post("/api/v1/auth/change-password", """
                {"currentPassword":"StaffPass123!","newPassword":"StaffNewPassword123!"}
                """, Map.of("Authorization", "Bearer " + staffTokenTemp));

        String adminUri = adminCliRunner.createAdmin("Adm", "9700000005", "adm@safora.in", "AdminPass123!");
        String adminChallenge = extractJson(post("/api/v1/auth/login", """
                {"identifier":"adm@safora.in","password":"AdminPass123!","clientType":"MOBILE"}
                """, Map.of()).body(), "mfaChallengeToken");
        String adminToken = extractJson(post("/api/v1/auth/admin/verify-totp",
                "{\"mfaChallengeToken\":\"" + adminChallenge + "\",\"code\":\""
                        + totpService.generateCodeAt(extractSecretFromOtpAuth(adminUri), Instant.now())
                        + "\",\"clientType\":\"MOBILE\"}", Map.of()).body(), "accessToken");

        // Unauthenticated denied
        assertThat(get("/api/v1/__test_roles/customer", Map.of()).statusCode()).isEqualTo(401);

        // Each role can access only its own endpoint
        assertThat(get("/api/v1/__test_roles/customer", Map.of("Authorization", "Bearer " + customerToken)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/__test_roles/owner", Map.of("Authorization", "Bearer " + customerToken)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/__test_roles/staff", Map.of("Authorization", "Bearer " + customerToken)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/__test_roles/admin", Map.of("Authorization", "Bearer " + customerToken)).statusCode()).isEqualTo(403);

        assertThat(get("/api/v1/__test_roles/owner", Map.of("Authorization", "Bearer " + ownerToken)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/__test_roles/admin", Map.of("Authorization", "Bearer " + ownerToken)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/__test_roles/customer", Map.of("Authorization", "Bearer " + ownerToken)).statusCode()).isEqualTo(403);

        assertThat(get("/api/v1/__test_roles/staff", Map.of("Authorization", "Bearer " + staffTokenTemp)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/__test_roles/owner", Map.of("Authorization", "Bearer " + staffTokenTemp)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/__test_roles/admin", Map.of("Authorization", "Bearer " + staffTokenTemp)).statusCode()).isEqualTo(403);

        assertThat(get("/api/v1/__test_roles/admin", Map.of("Authorization", "Bearer " + adminToken)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/__test_roles/customer", Map.of("Authorization", "Bearer " + adminToken)).statusCode()).isEqualTo(403);

        // One customer cannot read another customer's resource
        assertThat(get("/api/v1/__test_roles/users/" + customerId, Map.of("Authorization", "Bearer " + customerToken)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/__test_roles/users/" + customerId, Map.of("Authorization", "Bearer " + otherCustomerToken)).statusCode()).isEqualTo(403);
        assertThat(staff.getId()).isNotNull();
    }

    @Test
    void dummyOtpAndAccountAnonymizationWork() throws Exception {
        // OTP request + verify + single-use check
        HttpResponse<String> req = post("/api/v1/auth/otp/request", """
                {"phone":"9600000001","purpose":"PHONE_VERIFY"}
                """, Map.of());
        assertThat(req.statusCode()).isEqualTo(200);
        String challengeId = extractJson(req.body(), "challengeId");
        String code = ((DummyOtpSender) otpSender).peekLastCode("9600000001", OtpPurpose.PHONE_VERIFY);
        assertThat(code).matches("^[0-9]{6}$");

        HttpResponse<String> ver = post("/api/v1/auth/otp/verify",
                "{\"challengeId\":\"" + challengeId + "\",\"code\":\"" + code + "\"}", Map.of());
        assertThat(ver.statusCode()).isEqualTo(200);
        assertThat(ver.body()).contains("\"verified\":true");

        // Reusing consumed OTP fails
        HttpResponse<String> reuse = post("/api/v1/auth/otp/verify",
                "{\"challengeId\":\"" + challengeId + "\",\"code\":\"" + code + "\"}", Map.of());
        assertThat(reuse.statusCode()).isEqualTo(401);

        // Account deletion anonymizes and frees phone/email
        HttpResponse<String> reg = post("/api/v1/auth/register", """
                {"name":"Gone","phone":"9600000099","email":"gone@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        String token = extractJson(reg.body(), "accessToken");
        UUID userId = userRepository.findActiveByPhone("9600000099").orElseThrow().getId();

        HttpResponse<String> del = delete("/api/v1/users/me", Map.of("Authorization", "Bearer " + token));
        assertThat(del.statusCode()).isEqualTo(204);

        User deleted = userRepository.findById(userId).orElseThrow();
        assertThat(deleted.getStatus()).isEqualTo(UserStatus.DELETED);
        assertThat(deleted.getName()).isEqualTo("Deleted User");
        assertThat(deleted.getPhone()).isNull();
        assertThat(deleted.getEmail()).isNull();

        // Former token immediately fails
        assertThat(get("/api/v1/users/me", Map.of("Authorization", "Bearer " + token)).statusCode()).isEqualTo(401);

        // Same phone and email can now register again
        HttpResponse<String> reReg = post("/api/v1/auth/register", """
                {"name":"New","phone":"9600000099","email":"gone@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        assertThat(reReg.statusCode()).isEqualTo(201);
    }

    @Test
    void concurrentRefreshWithSameTokenAllowsOnlyOneSuccess() throws Exception {
        HttpResponse<String> reg = post("/api/v1/auth/register", """
                {"name":"RaceUser","phone":"9500000001","email":"race1@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        assertThat(reg.statusCode()).isEqualTo(201);
        String refreshToken = extractJson(reg.body(), "refreshToken");

        List<Integer> statuses = runConcurrently(2, i ->
                post("/api/v1/auth/refresh", "{\"refreshToken\":\"" + refreshToken + "\"}", Map.of()).statusCode()
        );

        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 401).count()).isEqualTo(1);
    }

    @Test
    void concurrentFailedLoginsAreAllCountedAndLockAccount() throws Exception {
        HttpResponse<String> reg = post("/api/v1/auth/register", """
                {"name":"LockRace","phone":"9500000002","email":"race2@example.com","password":"password123","role":"CUSTOMER","privacyAccepted":true,"clientType":"MOBILE"}
                """, Map.of());
        assertThat(reg.statusCode()).isEqualTo(201);

        List<Integer> statuses = runConcurrently(5, i ->
                post("/api/v1/auth/login",
                        "{\"identifier\":\"9500000002\",\"password\":\"wrongpass\",\"clientType\":\"MOBILE\"}",
                        Map.of()).statusCode()
        );

        assertThat(statuses.stream().filter(s -> s == 401 || s == 429).count()).isEqualTo(5);
        assertThat(statuses.stream().filter(s -> s == 429).count()).isGreaterThanOrEqualTo(1);

        User after = userRepository.findActiveByPhone("9500000002").orElseThrow();
        assertThat(after.getFailedLoginAttempts()).isEqualTo(5);
        assertThat(after.getLockedUntil()).isNotNull();

        HttpResponse<String> validWhileLocked = post("/api/v1/auth/login",
                "{\"identifier\":\"9500000002\",\"password\":\"password123\",\"clientType\":\"MOBILE\"}",
                Map.of());
        assertThat(validWhileLocked.statusCode()).isEqualTo(429);
        assertThat(validWhileLocked.body()).contains("ACCOUNT_LOCKED");
    }

    @Test
    void totpRejectsReplayedTimeStepSequentiallyAndConcurrently() throws Exception {
        String otpAuthUri = adminCliRunner.createAdmin("TotpAdmin", "9500000003", "totpadmin@safora.in", "AdminPass123!");
        String secret = extractSecretFromOtpAuth(otpAuthUri);
        String code = totpService.generateCodeAt(secret, Instant.now());

        // Obtain two valid MFA challenge tokens
        String challenge1 = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"totpadmin@safora.in\",\"password\":\"AdminPass123!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "mfaChallengeToken");
        String challenge2 = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"totpadmin@safora.in\",\"password\":\"AdminPass123!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "mfaChallengeToken");

        // Concurrent submission of the exact same TOTP code -> only one succeeds
        List<String> challenges = List.of(challenge1, challenge2);
        List<Integer> statuses = runConcurrently(2, i ->
                post("/api/v1/auth/admin/verify-totp",
                        "{\"mfaChallengeToken\":\"" + challenges.get(i) + "\",\"code\":\"" + code + "\",\"clientType\":\"MOBILE\"}",
                        Map.of()).statusCode()
        );
        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 401).count()).isEqualTo(1);

        // Sequential replay of the same code with a fresh challenge also fails
        String challenge3 = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"totpadmin@safora.in\",\"password\":\"AdminPass123!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "mfaChallengeToken");
        HttpResponse<String> replay = post("/api/v1/auth/admin/verify-totp",
                "{\"mfaChallengeToken\":\"" + challenge3 + "\",\"code\":\"" + code + "\",\"clientType\":\"MOBILE\"}",
                Map.of());
        assertThat(replay.statusCode()).isEqualTo(401);
        assertThat(replay.body()).contains("INVALID_TOTP");
    }

    @FunctionalInterface
    private interface IndexedTask {
        int run(int index) throws Exception;
    }

    private List<Integer> runConcurrently(int threads, IndexedTask task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int idx = i;
                futures.add(executor.submit((Callable<Integer>) () -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return task.run(idx);
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get(15, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    @TestConfiguration
    static class TestRoleConfig {

        @Bean
        @Order(1)
        SecurityFilterChain testRoleFilterChain(HttpSecurity http,
                                                JwtService jwtService,
                                                UserRepository userRepository) throws Exception {
            return http
                    .securityMatcher("/api/v1/__test_roles/**")
                    .csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(a -> a.anyRequest().authenticated())
                    .exceptionHandling(ex -> ex
                            .authenticationEntryPoint((req, res, e) ->
                                    ErrorResponseWriter.write(res, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHENTICATED", "Auth required."))
                            .accessDeniedHandler((req, res, e) ->
                                    ErrorResponseWriter.write(res, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "Access denied.")))
                    .addFilterBefore(new JwtAuthenticationFilter(jwtService, userRepository), UsernamePasswordAuthenticationFilter.class)
                    .addFilterAfter(new MustChangePasswordFilter(), JwtAuthenticationFilter.class)
                    .build();
        }

        @RestController
        @RequestMapping("/api/v1/__test_roles")
        static class RoleStubController {

            @GetMapping("/customer")
            @PreAuthorize("hasRole('CUSTOMER')")
            String customer() { return "ok"; }

            @GetMapping("/staff")
            @PreAuthorize("hasRole('STAFF')")
            String staff() { return "ok"; }

            @GetMapping("/owner")
            @PreAuthorize("hasRole('OWNER')")
            String owner() { return "ok"; }

            @GetMapping("/admin")
            @PreAuthorize("hasRole('ADMIN')")
            String admin() { return "ok"; }

            @GetMapping("/users/{id}")
            @PreAuthorize("#id == authentication.principal.userId()")
            String ownUser(@PathVariable UUID id, @AuthenticationPrincipal AuthUserPrincipal principal) {
                return principal.userId().toString();
            }
        }
    }

    private HttpResponse<String> get(String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET();
        headers.forEach(builder::header);
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        headers.forEach(builder::header);
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> delete(String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .DELETE();
        headers.forEach(builder::header);
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String extractJson(String body, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\":\"([^\"]+)\"").matcher(body);
        assertThat(m.find()).as("Expected JSON string field '%s' in %s", key, body).isTrue();
        return m.group(1);
    }

    private static String extractSecretFromOtpAuth(String uri) {
        Matcher m = Pattern.compile("secret=([^&]+)").matcher(uri);
        assertThat(m.find()).isTrue();
        return URLDecoder.decode(m.group(1), StandardCharsets.UTF_8);
    }

    private static String buildCookieHeader(List<String> setCookies) {
        return setCookies.stream()
                .map(c -> c.split(";", 2)[0])
                .reduce((a, b) -> a + "; " + b)
                .orElse("");
    }
}
