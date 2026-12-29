package com.safora;

import com.safora.audit.AuditAction;
import com.safora.audit.AuditLog;
import com.safora.audit.AuditLogRepository;
import com.safora.auth.AdminCliRunner;
import com.safora.auth.TotpService;
import com.safora.config.InMemoryRateLimiter;
import com.safora.media.MediaStorage;
import com.safora.users.User;
import com.safora.users.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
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
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestPropertySource(properties = {
        "safora.app-env=test",
        "safora.otp-provider=dummy",
        "safora.allowed-origin=https://app.safora.test",
        "safora.cookie-secure=true",
        "safora.imagekit-max-file-bytes=5242880"
})
class ShopAndAdminIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void registerDynamicKeys(DynamicPropertyRegistry registry) {
        SecureRandom random = new SecureRandom();
        byte[] jwtBytes = new byte[32];
        byte[] mfaBytes = new byte[32];
        random.nextBytes(jwtBytes);
        random.nextBytes(mfaBytes);
        registry.add("safora.jwt-secret", () -> Base64.getEncoder().encodeToString(jwtBytes));
        registry.add("safora.mfa-encryption-key", () -> Base64.getEncoder().encodeToString(mfaBytes));
    }

    @LocalServerPort
    private int port;

    @Autowired
    private FakeMediaStorage fakeStorage;

    @Autowired
    private AdminCliRunner adminCliRunner;

    @Autowired
    private TotpService totpService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private InMemoryRateLimiter rateLimiter;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void resetState() {
        rateLimiter.clear();
        fakeStorage.reset();
        jdbcTemplate.execute("TRUNCATE audit_log, approvals, shop_fees, service_prices, services, " +
                "shop_documents, shop_photos, shop_hours, shop_staff, booking_events, bookings, " +
                "shop_daily_counters, shops, refresh_tokens, otp_challenges, user_mfa, device_tokens, vehicles, users CASCADE");
    }

    @Test
    void fullShopLifecycleApprovalReapprovalMediaSafetyAndDiscoveryWork() throws Exception {
        String owner1Token = registerAndGetToken("Owner1", "9810000001", "o1@example.com", "OWNER");
        String owner2Token = registerAndGetToken("Owner2", "9810000002", "o2@example.com", "OWNER");
        String customerToken = registerAndGetToken("Cust1", "9810000003", "c1@example.com", "CUSTOMER");
        String adminToken = createAndLoginAdmin("9810000004", "admin1@safora.in", "AdminPass123!");

        // Create shop 1 (CAR shop) -> starts PENDING, hidden from public discovery
        HttpResponse<String> createRes = post("/api/v1/shops", """
                {
                  "name": "Shine Point",
                  "phone": "9810000010",
                  "address": "10 MG Road",
                  "city": "Pune",
                  "pinCode": "411001",
                  "latitude": 18.5204,
                  "longitude": 73.8567,
                  "bays": 2,
                  "shopType": "CAR",
                  "hours": [{"weekday": 1, "opensAt": "09:00", "closesAt": "20:00", "closed": false}]
                }
                """, bearer(owner1Token));
        assertThat(createRes.statusCode()).isEqualTo(201);
        assertThat(createRes.body()).contains("\"status\":\"PENDING\"");
        String shop1Id = extractJson(createRes.body(), "id");

        // Hidden from public while PENDING
        assertThat(get("/api/v1/shops/" + shop1Id, Map.of()).statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/shops", Map.of()).body()).doesNotContain(shop1Id);

        // Ownership check: owner2 cannot update shop1
        assertThat(put("/api/v1/shops/" + shop1Id, """
                {"name":"Hijack","phone":"9810000010","address":"X","city":"Pune","pinCode":"411001","latitude":18.5,"longitude":73.8,"bays":2,"shopType":"CAR"}
                """, bearer(owner2Token)).statusCode()).isEqualTo(403);

        // Upload signature works for owner1, forbidden for owner2
        assertThat(post("/api/v1/shops/" + shop1Id + "/media/signature", """
                {"target":"PHOTO","kind":"FRONT","mimeType":"image/jpeg","sizeBytes":200000}
                """, bearer(owner2Token)).statusCode()).isEqualTo(403);

        HttpResponse<String> sigRes = post("/api/v1/shops/" + shop1Id + "/media/signature", """
                {"target":"PHOTO","kind":"FRONT","mimeType":"image/jpeg","sizeBytes":200000}
                """, bearer(owner1Token));
        assertThat(sigRes.statusCode()).isEqualTo(200);
        assertThat(sigRes.body()).contains("/shops/" + shop1Id + "/photos").doesNotContain("fake-private");

        // Verification fails: file in ANOTHER shop's folder -> 403, NOT deleted!
        String otherShopFile = "other-shop-file-1";
        fakeStorage.putFile(otherShopFile, "/shops/" + UUID.randomUUID() + "/photos/x.jpg",
                "https://ik.fake/x.jpg", "image/jpeg", 1000, false);
        assertThat(post("/api/v1/shops/" + shop1Id + "/photos",
                "{\"kind\":\"FRONT\",\"imagekitFileId\":\"" + otherShopFile + "\"}",
                bearer(owner1Token)).statusCode()).isEqualTo(403);
        assertThat(fakeStorage.deletedIds).doesNotContain(otherShopFile);

        // Verification fails: non-private document inside OWN folder -> 400 AND deleted!
        String publicDocId = "bad-public-doc";
        fakeStorage.putFile(publicDocId, "/shops/" + shop1Id + "/documents/addr.pdf",
                "https://ik.fake/addr.pdf", "application/pdf", 10000, false);
        assertThat(post("/api/v1/shops/" + shop1Id + "/documents",
                "{\"kind\":\"ADDRESS_PROOF\",\"imagekitFileId\":\"" + publicDocId + "\"}",
                bearer(owner1Token)).statusCode()).isEqualTo(400);
        assertThat(fakeStorage.deletedIds).contains(publicDocId);

        // Verification fails: oversized photo inside OWN folder -> 400 AND deleted!
        String bigPhotoId = "big-photo-1";
        fakeStorage.putFile(bigPhotoId, "/shops/" + shop1Id + "/photos/big.jpg",
                "https://ik.fake/big.jpg", "image/jpeg", 6_000_000, false);
        assertThat(post("/api/v1/shops/" + shop1Id + "/photos",
                "{\"kind\":\"FRONT\",\"imagekitFileId\":\"" + bigPhotoId + "\"}",
                bearer(owner1Token)).statusCode()).isEqualTo(400);
        assertThat(fakeStorage.deletedIds).contains(bigPhotoId);

        // Cannot approve incomplete shop
        assertThat(post("/api/v1/admin/shops/" + shop1Id + "/decision",
                "{\"decision\":\"APPROVED\"}", bearer(adminToken)).statusCode()).isEqualTo(400);

        // Register valid FRONT photo & private ADDRESS_PROOF document
        fakeStorage.putFile("front-1", "/shops/" + shop1Id + "/photos/front.jpg",
                "https://ik.fake/front.jpg", "image/jpeg", 100_000, false);
        HttpResponse<String> photoRes = post("/api/v1/shops/" + shop1Id + "/photos",
                "{\"kind\":\"FRONT\",\"imagekitFileId\":\"front-1\"}", bearer(owner1Token));
        assertThat(photoRes.statusCode()).isEqualTo(201);
        String frontPhotoId = extractJson(photoRes.body(), "id");

        fakeStorage.putFile("doc-1", "/shops/" + shop1Id + "/documents/addr.pdf",
                "https://ik.fake/addr.pdf", "application/pdf", 120_000, true);
        HttpResponse<String> docRes = post("/api/v1/shops/" + shop1Id + "/documents",
                "{\"kind\":\"ADDRESS_PROOF\",\"imagekitFileId\":\"doc-1\"}", bearer(owner1Token));
        assertThat(docRes.statusCode()).isEqualTo(201);
        String doc1Id = extractJson(docRes.body(), "id");

        // Document metadata & signed URLs: owner1 + admin OK, owner2 + customer forbidden
        assertThat(get("/api/v1/shops/" + shop1Id + "/documents", bearer(owner1Token)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/shops/" + shop1Id + "/documents", bearer(owner2Token)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/shops/" + shop1Id + "/documents/" + doc1Id + "/url", bearer(owner1Token)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/shops/" + shop1Id + "/documents/" + doc1Id + "/url", bearer(owner2Token)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/shops/" + shop1Id + "/documents/" + doc1Id + "/url", bearer(customerToken)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/admin/shops/" + shop1Id + "/documents/" + doc1Id + "/url", bearer(adminToken)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/admin/shops/" + shop1Id + "/documents/" + doc1Id + "/url", bearer(owner1Token)).statusCode()).isEqualTo(403);

        // Enforce vehicle restriction: CAR shop cannot add BIKE_WASH
        assertThat(post("/api/v1/shops/" + shop1Id + "/services", """
                {"name":"Bike Wash","type":"BIKE_WASH","prices":[{"vehicleType":"BIKE","pricePaise":8000,"durationMin":15}]}
                """, bearer(owner1Token)).statusCode()).isEqualTo(400);

        // Add mandatory CAR_NORMAL & CAR_PREMIUM + CUSTOM service
        assertThat(post("/api/v1/shops/" + shop1Id + "/services", """
                {"name":"Normal Wash","type":"CAR_NORMAL","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":25000,"durationMin":25},
                  {"vehicleType":"SEDAN","pricePaise":30000,"durationMin":30},
                  {"vehicleType":"SUV","pricePaise":40000,"durationMin":40}
                ]}
                """, bearer(owner1Token)).statusCode()).isEqualTo(201);
        assertThat(post("/api/v1/shops/" + shop1Id + "/services", """
                {"name":"Premium Wash","type":"CAR_PREMIUM","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":45000,"durationMin":45},
                  {"vehicleType":"SEDAN","pricePaise":55000,"durationMin":50},
                  {"vehicleType":"SUV","pricePaise":70000,"durationMin":60}
                ]}
                """, bearer(owner1Token)).statusCode()).isEqualTo(201);
        assertThat(post("/api/v1/shops/" + shop1Id + "/services", """
                {"name":"Underbody Clean","type":"CUSTOM","prices":[{"vehicleType":"SUV","pricePaise":20000,"durationMin":20}]}
                """, bearer(owner1Token)).statusCode()).isEqualTo(201);

        // Reject without reason fails; reject with reason succeeds; resubmit returns to PENDING
        assertThat(post("/api/v1/admin/shops/" + shop1Id + "/decision",
                "{\"decision\":\"REJECTED\"}", bearer(adminToken)).statusCode()).isEqualTo(400);
        assertThat(post("/api/v1/admin/shops/" + shop1Id + "/decision",
                "{\"decision\":\"REJECTED\",\"reason\":\"Unclear proof\"}", bearer(adminToken)).statusCode()).isEqualTo(200);
        assertThat(post("/api/v1/shops/" + shop1Id + "/resubmit", "{}", bearer(owner1Token)).statusCode()).isEqualTo(200);

        // Approve shop -> visible publicly
        assertThat(post("/api/v1/admin/shops/" + shop1Id + "/decision",
                "{\"decision\":\"APPROVED\"}", bearer(adminToken)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/shops/" + shop1Id, Map.of()).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/shops?pinCode=411001&vehicle=HATCHBACK&sort=cheapest", Map.of()).body())
                .contains(shop1Id)
                .contains("\"onlineBookingEnabled\":false");

        // Add 0-paise testing fee row -> onlineBookingEnabled becomes true
        UUID adminId = userRepository.findActiveByEmail("admin1@safora.in").orElseThrow().getId();
        jdbcTemplate.update(
                "INSERT INTO shop_fees (shop_id, admin_id, amount_paise, valid_from, valid_to, reference) " +
                        "VALUES (?::uuid, ?, 0, now() - interval '1 day', now() + interval '30 days', 'TEST-FREE')",
                shop1Id, adminId
        );
        assertThat(get("/api/v1/shops?pinCode=411001", Map.of()).body()).contains("\"onlineBookingEnabled\":true");

        // Required FRONT photo & ADDRESS_PROOF cannot be deleted while APPROVED (409)
        assertThat(delete("/api/v1/shops/" + shop1Id + "/photos/" + frontPhotoId, bearer(owner1Token)).statusCode())
                .isEqualTo(409);
        assertThat(delete("/api/v1/shops/" + shop1Id + "/documents/" + doc1Id, bearer(owner1Token)).statusCode())
                .isEqualTo(409);

        // Replacing FRONT photo IS allowed while APPROVED
        fakeStorage.putFile("front-2", "/shops/" + shop1Id + "/photos/front2.jpg",
                "https://ik.fake/front2.jpg", "image/jpeg", 100_000, false);
        assertThat(post("/api/v1/shops/" + shop1Id + "/photos",
                "{\"kind\":\"FRONT\",\"imagekitFileId\":\"front-2\"}", bearer(owner1Token)).statusCode()).isEqualTo(201);
        assertThat(fakeStorage.deletedIds).contains("front-1");

        // Material change (name) resets APPROVED -> PENDING, hides from public, writes audit_log
        HttpResponse<String> materialUpdate = put("/api/v1/shops/" + shop1Id, """
                {"name":"Shine Point Renamed","phone":"9810000010","address":"10 MG Road","city":"Pune","pinCode":"411001","latitude":18.5204,"longitude":73.8567,"bays":2,"shopType":"CAR"}
                """, bearer(owner1Token));
        assertThat(materialUpdate.statusCode()).isEqualTo(200);
        assertThat(materialUpdate.body()).contains("\"status\":\"PENDING\"");
        assertThat(get("/api/v1/shops/" + shop1Id, Map.of()).statusCode()).isEqualTo(404);

        Integer reapprovalAudits = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_log WHERE shop_id = ?::uuid AND action = 'SHOP_REAPPROVAL_REQUIRED'",
                Integer.class, shop1Id);
        assertThat(reapprovalAudits).isGreaterThanOrEqualTo(1);
    }

    @Test
    void staffManagementRevokesSessionsAndAdminPasswordResetWorks() throws Exception {
        String ownerToken = registerAndGetToken("Owner", "9820000001", "o20@example.com", "OWNER");
        String otherOwnerToken = registerAndGetToken("Owner2", "9820000002", "o21@example.com", "OWNER");

        String shopId = extractJson(post("/api/v1/shops", """
                {"name":"Bay One","phone":"9820000010","address":"5 Park St","city":"Pune","pinCode":"411002","latitude":18.53,"longitude":73.86,"bays":2,"shopType":"BIKE"}
                """, bearer(ownerToken)).body(), "id");

        // Owner creates phone-only staff account
        HttpResponse<String> addStaff = post("/api/v1/shops/" + shopId + "/staff", """
                {"name":"Ravi","phone":"9820000099","email":null,"temporaryPassword":"TempPassword1!"}
                """, bearer(ownerToken));
        assertThat(addStaff.statusCode()).isEqualTo(201);
        String staffUserId = extractJson(addStaff.body(), "userId");

        // Other owner cannot manage this shop's staff
        assertThat(get("/api/v1/shops/" + shopId + "/staff", bearer(otherOwnerToken)).statusCode()).isEqualTo(403);
        assertThat(patch("/api/v1/shops/" + shopId + "/staff/" + staffUserId,
                "{\"active\":false}", bearer(otherOwnerToken)).statusCode()).isEqualTo(403);

        // Staff logs in and changes password
        HttpResponse<String> staffLogin = post("/api/v1/auth/login",
                "{\"identifier\":\"9820000099\",\"password\":\"TempPassword1!\",\"clientType\":\"MOBILE\"}",
                Map.of());
        String staffAccess = extractJson(staffLogin.body(), "accessToken");
        String staffRefresh = extractJson(staffLogin.body(), "refreshToken");
        assertThat(post("/api/v1/auth/change-password",
                "{\"currentPassword\":\"TempPassword1!\",\"newPassword\":\"NewStrongPass1!\"}",
                bearer(staffAccess)).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/users/me", bearer(staffAccess)).body()).contains(shopId);

        // Reset staff password -> revokes refresh tokens AND immediately forces password change
        assertThat(patch("/api/v1/shops/" + shopId + "/staff/" + staffUserId,
                "{\"temporaryPassword\":\"ResetTempPass1!\"}", bearer(ownerToken)).statusCode()).isEqualTo(200);
        assertThat(post("/api/v1/auth/refresh", "{\"refreshToken\":\"" + staffRefresh + "\"}", Map.of()).statusCode())
                .isEqualTo(401);
        assertThat(get("/api/v1/shops/mine", bearer(staffAccess)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/shops/mine", bearer(staffAccess)).body()).contains("PASSWORD_CHANGE_REQUIRED");

        // Deactivate staff -> revokes sessions AND immediately blocks access JWT
        HttpResponse<String> staffLogin2 = post("/api/v1/auth/login",
                "{\"identifier\":\"9820000099\",\"password\":\"ResetTempPass1!\",\"clientType\":\"MOBILE\"}",
                Map.of());
        String staffAccess2 = extractJson(staffLogin2.body(), "accessToken");
        String staffRefresh2 = extractJson(staffLogin2.body(), "refreshToken");
        assertThat(patch("/api/v1/shops/" + shopId + "/staff/" + staffUserId,
                "{\"active\":false}", bearer(ownerToken)).statusCode()).isEqualTo(200);
        assertThat(post("/api/v1/auth/refresh", "{\"refreshToken\":\"" + staffRefresh2 + "\"}", Map.of()).statusCode())
                .isEqualTo(401);
        assertThat(get("/api/v1/users/me", bearer(staffAccess2)).statusCode()).isEqualTo(403);

        // Admin password reset CLI command revokes sessions and writes audit_log
        String adminUri = adminCliRunner.createAdmin("Admin2", "9820000050", "adm2@safora.in", "OldAdminPass1!");
        String challenge = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"adm2@safora.in\",\"password\":\"OldAdminPass1!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "mfaChallengeToken");
        String adminRefresh = extractJson(post("/api/v1/auth/admin/verify-totp",
                "{\"mfaChallengeToken\":\"" + challenge + "\",\"code\":\""
                        + totpService.generateCodeAt(extractSecretFromOtpAuth(adminUri), Instant.now())
                        + "\",\"clientType\":\"MOBILE\"}", Map.of()).body(), "refreshToken");

        adminCliRunner.resetPassword("adm2@safora.in", "NewAdminPass9!");
        assertThat(post("/api/v1/auth/refresh", "{\"refreshToken\":\"" + adminRefresh + "\"}", Map.of()).statusCode())
                .isEqualTo(401);
        assertThat(post("/api/v1/auth/login",
                "{\"identifier\":\"adm2@safora.in\",\"password\":\"OldAdminPass1!\",\"clientType\":\"MOBILE\"}",
                Map.of()).statusCode()).isEqualTo(401);
        assertThat(post("/api/v1/auth/login",
                "{\"identifier\":\"adm2@safora.in\",\"password\":\"NewAdminPass9!\",\"clientType\":\"MOBILE\"}",
                Map.of()).statusCode()).isEqualTo(200);

        User admin = userRepository.findActiveByEmail("adm2@safora.in").orElseThrow();
        List<AuditLog> audits = auditLogRepository.findByTargetUserIdOrderByCreatedAtDesc(admin.getId());
        assertThat(audits).extracting(AuditLog::getAction).contains(AuditAction.ADMIN_PASSWORD_RESET);
        assertThat(audits.toString()).doesNotContain("NewAdminPass9!");
    }

    @TestConfiguration
    static class FakeStorageConfig {
        @Bean
        @Primary
        FakeMediaStorage fakeMediaStorage() {
            return new FakeMediaStorage();
        }
    }

    static class FakeMediaStorage implements MediaStorage {
        final Map<String, FileDetails> files = new ConcurrentHashMap<>();
        final Set<String> deletedIds = ConcurrentHashMap.newKeySet();

        void putFile(String fileId, String filePath, String url, String mime, long size, boolean isPrivate) {
            files.put(fileId, new FileDetails(fileId, filePath, url, mime, size, isPrivate));
        }

        void reset() {
            files.clear();
            deletedIds.clear();
        }

        @Override
        public UploadAuthPayload createUploadAuth(String folder, String fileName, boolean isPrivateFile, String checks) {
            return new UploadAuthPayload(
                    "https://upload.imagekit.io/api/v2/files/upload",
                    "fake-jwt-token",
                    "fake-public-key",
                    "https://ik.fake",
                    folder,
                    fileName,
                    isPrivateFile,
                    checks,
                    Instant.now().getEpochSecond() + 600
            );
        }

        @Override
        public Optional<FileDetails> getFileDetails(String fileId) {
            return Optional.ofNullable(files.get(fileId));
        }

        @Override
        public SignedUrl createSignedUrl(String filePath, long expiresInSeconds) {
            return new SignedUrl("https://ik.fake" + filePath + "?ik-t=9999999999&ik-s=fakesig", expiresInSeconds);
        }

        @Override
        public void deleteFile(String fileId) {
            deletedIds.add(fileId);
            files.remove(fileId);
        }
    }

    private String registerAndGetToken(String name, String phone, String email, String role) throws Exception {
        HttpResponse<String> res = post("/api/v1/auth/register",
                "{\"name\":\"" + name + "\",\"phone\":\"" + phone + "\",\"email\":\"" + email
                        + "\",\"password\":\"password123\",\"role\":\"" + role
                        + "\",\"privacyAccepted\":true,\"clientType\":\"MOBILE\"}",
                Map.of());
        assertThat(res.statusCode()).isEqualTo(201);
        return extractJson(res.body(), "accessToken");
    }

    private String createAndLoginAdmin(String phone, String email, String password) throws Exception {
        String uri = adminCliRunner.createAdmin("Admin", phone, email, password);
        String challenge = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"" + email + "\",\"password\":\"" + password + "\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "mfaChallengeToken");
        String code = totpService.generateCodeAt(extractSecretFromOtpAuth(uri), Instant.now());
        return extractJson(post("/api/v1/auth/admin/verify-totp",
                "{\"mfaChallengeToken\":\"" + challenge + "\",\"code\":\"" + code + "\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "accessToken");
    }

    private static Map<String, String> bearer(String token) {
        return Map.of("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> get(String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).GET();
        headers.forEach(b::header);
        return httpClient.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
        headers.forEach(b::header);
        return httpClient.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> put(String path, String json, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(json));
        headers.forEach(b::header);
        return httpClient.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> patch(String path, String json, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").method("PATCH", HttpRequest.BodyPublishers.ofString(json));
        headers.forEach(b::header);
        return httpClient.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> delete(String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).DELETE();
        headers.forEach(b::header);
        return httpClient.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String extractJson(String body, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\":\"([^\"]+)\"").matcher(body);
        assertThat(m.find()).as("Expected JSON field '%s' in %s", key, body).isTrue();
        return m.group(1);
    }

    private static String extractSecretFromOtpAuth(String uri) {
        Matcher m = Pattern.compile("secret=([^&]+)").matcher(uri);
        assertThat(m.find()).isTrue();
        return URLDecoder.decode(m.group(1), StandardCharsets.UTF_8);
    }
}
