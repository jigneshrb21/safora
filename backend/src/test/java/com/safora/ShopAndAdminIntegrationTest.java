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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
        byte[] startCodeBytes = new byte[32];
        random.nextBytes(jwtBytes);
        random.nextBytes(mfaBytes);
        random.nextBytes(startCodeBytes);
        registry.add("safora.jwt-secret", () -> Base64.getEncoder().encodeToString(jwtBytes));
        registry.add("safora.mfa-encryption-key", () -> Base64.getEncoder().encodeToString(mfaBytes));
        registry.add("safora.start-code-key", () -> Base64.getEncoder().encodeToString(startCodeBytes));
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

    @Test
    void mandatoryRatesProtectedForApprovedAndSuspendedShops() throws Exception {
        String ownerToken = registerAndGetToken("OwnerMR", "9830000001", "omr@example.com", "OWNER");
        String adminToken = createAndLoginAdmin("9830000002", "admmr@safora.in", "AdminPass123!");

        String shopId = extractJson(post("/api/v1/shops", """
                {"name":"Rate Guard","phone":"9830000010","address":"1 Main St","city":"Pune","pinCode":"411003","latitude":18.52,"longitude":73.85,"bays":2,"shopType":"CAR"}
                """, bearer(ownerToken)).body(), "id");

        fakeStorage.putFile("mr-front", "/shops/" + shopId + "/photos/f.jpg", "https://ik.fake/f.jpg", "image/jpeg", 50_000, false);
        post("/api/v1/shops/" + shopId + "/photos", "{\"kind\":\"FRONT\",\"imagekitFileId\":\"mr-front\"}", bearer(ownerToken));
        fakeStorage.putFile("mr-doc", "/shops/" + shopId + "/documents/d.pdf", "https://ik.fake/d.pdf", "application/pdf", 50_000, true);
        post("/api/v1/shops/" + shopId + "/documents", "{\"kind\":\"ADDRESS_PROOF\",\"imagekitFileId\":\"mr-doc\"}", bearer(ownerToken));

        String normalId = extractJson(post("/api/v1/shops/" + shopId + "/services", """
                {"name":"Normal","type":"CAR_NORMAL","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":25000,"durationMin":25},
                  {"vehicleType":"SEDAN","pricePaise":30000,"durationMin":30},
                  {"vehicleType":"SUV","pricePaise":40000,"durationMin":40}
                ]}
                """, bearer(ownerToken)).body(), "id");
        String premiumId = extractJson(post("/api/v1/shops/" + shopId + "/services", """
                {"name":"Premium","type":"CAR_PREMIUM","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":45000,"durationMin":45},
                  {"vehicleType":"SEDAN","pricePaise":55000,"durationMin":50},
                  {"vehicleType":"SUV","pricePaise":70000,"durationMin":60}
                ]}
                """, bearer(ownerToken)).body(), "id");

        // Approve shop
        assertThat(post("/api/v1/admin/shops/" + shopId + "/decision",
                "{\"decision\":\"APPROVED\"}", bearer(adminToken)).statusCode()).isEqualTo(200);

        // APPROVED: deactivating CAR_NORMAL or dropping SUV price -> 409 MANDATORY_RATES_REQUIRED
        HttpResponse<String> delNormal = delete("/api/v1/shops/" + shopId + "/services/" + normalId, bearer(ownerToken));
        assertThat(delNormal.statusCode()).isEqualTo(409);
        assertThat(delNormal.body()).contains("MANDATORY_RATES_REQUIRED");

        HttpResponse<String> dropSuv = put("/api/v1/shops/" + shopId + "/services/" + normalId, """
                {"name":"Normal","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":25000,"durationMin":25},
                  {"vehicleType":"SEDAN","pricePaise":30000,"durationMin":30}
                ]}
                """, bearer(ownerToken));
        assertThat(dropSuv.statusCode()).isEqualTo(409);
        assertThat(dropSuv.body()).contains("MANDATORY_RATES_REQUIRED");

        // Suspend shop -> still protected (409)
        assertThat(post("/api/v1/admin/shops/" + shopId + "/decision",
                "{\"decision\":\"SUSPENDED\",\"reason\":\"Check\"}", bearer(adminToken)).statusCode()).isEqualTo(200);
        assertThat(delete("/api/v1/shops/" + shopId + "/services/" + premiumId, bearer(ownerToken)).statusCode())
                .isEqualTo(409);

        // Updating price while keeping all 3 car types IS allowed
        assertThat(put("/api/v1/shops/" + shopId + "/services/" + normalId, """
                {"name":"Normal Updated","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":27000,"durationMin":25},
                  {"vehicleType":"SEDAN","pricePaise":32000,"durationMin":30},
                  {"vehicleType":"SUV","pricePaise":42000,"durationMin":40}
                ]}
                """, bearer(ownerToken)).statusCode()).isEqualTo(200);

        // Verify SUV price was preserved after rolled-back drop attempt
        Integer suvCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM service_prices WHERE service_id = ?::uuid AND vehicle_type = 'SUV'",
                Integer.class, normalId);
        assertThat(suvCount).isEqualTo(1);
    }

    @Test
    void duplicateImageKitFileRejectedWithoutDeletingAndPhotoCapEnforcedConcurrently() throws Exception {
        String ownerToken = registerAndGetToken("OwnerCap", "9840000001", "ocap@example.com", "OWNER");
        String shopId = extractJson(post("/api/v1/shops", """
                {"name":"Cap Shop","phone":"9840000010","address":"2 Main St","city":"Pune","pinCode":"411004","latitude":18.52,"longitude":73.85,"bays":2,"shopType":"BIKE"}
                """, bearer(ownerToken)).body(), "id");

        // Upload and register 9 photos (leaving 1 slot before cap of 10)
        fakeStorage.putFile("cap-front", "/shops/" + shopId + "/photos/0.jpg", "https://ik.fake/0.jpg", "image/jpeg", 10_000, false);
        assertThat(post("/api/v1/shops/" + shopId + "/photos",
                "{\"kind\":\"FRONT\",\"imagekitFileId\":\"cap-front\"}", bearer(ownerToken)).statusCode()).isEqualTo(201);

        // Re-attaching an already-attached fileId returns 409 AND never deletes it from storage
        HttpResponse<String> dupPhoto = post("/api/v1/shops/" + shopId + "/photos",
                "{\"kind\":\"GALLERY\",\"imagekitFileId\":\"cap-front\"}", bearer(ownerToken));
        assertThat(dupPhoto.statusCode()).isEqualTo(409);
        assertThat(dupPhoto.body()).contains("MEDIA_ALREADY_ATTACHED");
        assertThat(fakeStorage.deletedIds).doesNotContain("cap-front");
        assertThat(fakeStorage.files).containsKey("cap-front");

        // Same check for document registration reusing an attached photo fileId
        HttpResponse<String> dupDoc = post("/api/v1/shops/" + shopId + "/documents",
                "{\"kind\":\"ADDRESS_PROOF\",\"imagekitFileId\":\"cap-front\"}", bearer(ownerToken));
        assertThat(dupDoc.statusCode()).isEqualTo(409);
        assertThat(dupDoc.body()).contains("MEDIA_ALREADY_ATTACHED");
        assertThat(fakeStorage.deletedIds).doesNotContain("cap-front");

        for (int i = 1; i <= 8; i++) {
            String fid = "cap-g-" + i;
            fakeStorage.putFile(fid, "/shops/" + shopId + "/photos/" + i + ".jpg",
                    "https://ik.fake/" + i + ".jpg", "image/jpeg", 10_000, false);
            assertThat(post("/api/v1/shops/" + shopId + "/photos",
                    "{\"kind\":\"GALLERY\",\"imagekitFileId\":\"" + fid + "\"}", bearer(ownerToken)).statusCode())
                    .isEqualTo(201);
        }

        // Now at 9 photos; fire 2 parallel uploads -> exactly 1 succeeds (201), 1 fails (409 MEDIA_LIMIT_EXCEEDED)
        String raceA = "cap-race-a";
        String raceB = "cap-race-b";
        fakeStorage.putFile(raceA, "/shops/" + shopId + "/photos/raceA.jpg", "https://ik.fake/a.jpg", "image/jpeg", 10_000, false);
        fakeStorage.putFile(raceB, "/shops/" + shopId + "/photos/raceB.jpg", "https://ik.fake/b.jpg", "image/jpeg", 10_000, false);

        List<String> raceIds = List.of(raceA, raceB);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> statuses = new ArrayList<>();
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (String fid : raceIds) {
                futures.add(executor.submit((Callable<Integer>) () -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return post("/api/v1/shops/" + shopId + "/photos",
                            "{\"kind\":\"GALLERY\",\"imagekitFileId\":\"" + fid + "\"}", bearer(ownerToken)).statusCode();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<Integer> f : futures) {
                statuses.add(f.get(15, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(1);

        Integer totalPhotos = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM shop_photos WHERE shop_id = ?::uuid", Integer.class, shopId);
        assertThat(totalPhotos).isEqualTo(10);
    }

    @Test
    void ownerManageEndpointWorksAcrossStatusesHidesStorageIdsAndDeniesStaff() throws Exception {
        String ownerToken = registerAndGetToken("Owner", "9400000001", "owner-m@safora.test", "OWNER");
        String otherOwnerToken = registerAndGetToken("Other Owner", "9400000002", "other-m@safora.test", "OWNER");
        String adminToken = createAndLoginAdmin("9400000099", "admin-m@safora.test", "AdminPass123!");

        HttpResponse<String> createRes = post("/api/v1/shops",
                "{\"name\":\"Draft Wash\",\"phone\":\"9400000001\",\"address\":\"1 Road\",\"city\":\"Pune\","
                        + "\"pinCode\":\"411001\",\"latitude\":18.5,\"longitude\":73.8,\"bays\":2,\"shopType\":\"BIKE\","
                        + "\"hours\":[{\"weekday\":1,\"opensAt\":\"09:00\",\"closesAt\":\"19:00\",\"closed\":false}]}",
                bearer(ownerToken));
        assertThat(createRes.statusCode()).isEqualTo(201);
        String shopId = extractJson(createRes.body(), "id");

        // Upload front photo + address proof + services while PENDING
        fakeStorage.putFile("ik_front_m", "/shops/" + shopId + "/photos/front.jpg",
                "https://ik.fake/shops/" + shopId + "/photos/front.jpg", "image/jpeg", 12345, false);
        assertThat(post("/api/v1/shops/" + shopId + "/photos",
                "{\"kind\":\"FRONT\",\"imagekitFileId\":\"ik_front_m\"}", bearer(ownerToken)).statusCode()).isEqualTo(201);

        fakeStorage.putFile("ik_addr_m", "/shops/" + shopId + "/documents/addr.pdf",
                "https://ik.fake/shops/" + shopId + "/documents/addr.pdf", "application/pdf", 22222, true);
        assertThat(post("/api/v1/shops/" + shopId + "/documents",
                "{\"kind\":\"ADDRESS_PROOF\",\"imagekitFileId\":\"ik_addr_m\"}", bearer(ownerToken)).statusCode()).isEqualTo(201);

        HttpResponse<String> bikeSvc = post("/api/v1/shops/" + shopId + "/services",
                "{\"name\":\"Bike Wash\",\"type\":\"BIKE_WASH\",\"prices\":[{\"vehicleType\":\"BIKE\",\"pricePaise\":10000,\"durationMin\":15}]}",
                bearer(ownerToken));
        assertThat(bikeSvc.statusCode()).isEqualTo(201);

        HttpResponse<String> customSvc = post("/api/v1/shops/" + shopId + "/services",
                "{\"name\":\"Chain Lube\",\"type\":\"CUSTOM\",\"prices\":[{\"vehicleType\":\"BIKE\",\"pricePaise\":5000,\"durationMin\":10}]}",
                bearer(ownerToken));
        assertThat(customSvc.statusCode()).isEqualTo(201);
        String customSvcId = extractJson(customSvc.body(), "id");
        assertThat(delete("/api/v1/shops/" + shopId + "/services/" + customSvcId, bearer(ownerToken)).statusCode()).isEqualTo(204);

        // Create staff member linked to this shop
        assertThat(post("/api/v1/shops/" + shopId + "/staff",
                "{\"name\":\"Staff M\",\"phone\":\"9400000003\",\"temporaryPassword\":\"TempPass123!\"}",
                bearer(ownerToken)).statusCode()).isEqualTo(201);
        String staffTempToken = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"9400000003\",\"password\":\"TempPass123!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "accessToken");
        assertThat(post("/api/v1/auth/change-password",
                "{\"currentPassword\":\"TempPass123!\",\"newPassword\":\"NewStaffPass123!\"}",
                bearer(staffTempToken)).statusCode()).isEqualTo(200);
        String staffToken = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"9400000003\",\"password\":\"NewStaffPass123!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "accessToken");

        // Owner can read /manage while PENDING; sees both active and inactive services, photo URL, NO storage IDs or doc links
        HttpResponse<String> managePending = get("/api/v1/shops/" + shopId + "/manage", bearer(ownerToken));
        assertThat(managePending.statusCode()).isEqualTo(200);
        assertThat(managePending.body()).contains("\"status\":\"PENDING\"");
        assertThat(managePending.body()).contains("Bike Wash");
        assertThat(managePending.body()).contains("Chain Lube");
        assertThat(managePending.body()).contains("\"active\":false");
        assertThat(managePending.body()).contains("front.jpg");
        assertThat(managePending.body()).doesNotContain("imagekitFileId");
        assertThat(managePending.body()).doesNotContain("filePath");
        assertThat(managePending.body()).doesNotContain("ik_front_m");
        assertThat(managePending.body()).doesNotContain("ik_addr_m");
        assertThat(managePending.body()).doesNotContain("documents");

        // Staff and other owner denied
        assertThat(get("/api/v1/shops/" + shopId + "/manage", bearer(staffToken)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/shops/" + shopId + "/manage", bearer(otherOwnerToken)).statusCode()).isEqualTo(403);

        // Reject and verify latestRejectionReason + latestStatusReason
        assertThat(post("/api/v1/admin/shops/" + shopId + "/decision",
                "{\"decision\":\"REJECTED\",\"reason\":\"Blurry front photo\"}", bearer(adminToken)).statusCode()).isEqualTo(200);
        HttpResponse<String> mineRejected = get("/api/v1/shops/mine", bearer(ownerToken));
        assertThat(mineRejected.statusCode()).isEqualTo(200);
        assertThat(mineRejected.body()).contains("\"latestRejectionReason\":\"Blurry front photo\"");
        assertThat(mineRejected.body()).contains("\"latestStatusReason\":\"Blurry front photo\"");

        // Resubmit, approve, suspend -> latestStatusReason shows suspension reason while latestRejectionReason is null
        assertThat(post("/api/v1/shops/" + shopId + "/resubmit", "{}", bearer(ownerToken)).statusCode()).isEqualTo(200);
        assertThat(post("/api/v1/admin/shops/" + shopId + "/decision",
                "{\"decision\":\"APPROVED\",\"reason\":\"Looks good\"}", bearer(adminToken)).statusCode()).isEqualTo(200);
        assertThat(post("/api/v1/admin/shops/" + shopId + "/decision",
                "{\"decision\":\"SUSPENDED\",\"reason\":\"Safety audit pending\"}", bearer(adminToken)).statusCode()).isEqualTo(200);

        HttpResponse<String> mineSuspended = get("/api/v1/shops/mine", bearer(ownerToken));
        assertThat(mineSuspended.statusCode()).isEqualTo(200);
        assertThat(mineSuspended.body()).contains("\"latestStatusReason\":\"Safety audit pending\"");
        assertThat(mineSuspended.body()).contains("\"latestRejectionReason\":null");

        HttpResponse<String> manageSuspended = get("/api/v1/shops/" + shopId + "/manage", bearer(ownerToken));
        assertThat(manageSuspended.statusCode()).isEqualTo(200);
        assertThat(manageSuspended.body()).contains("\"latestStatusReason\":\"Safety audit pending\"");
    }

    @Test
    void openStatePatchAllowsOwnerAndActiveStaffAndDeniesOthers() throws Exception {
        String ownerToken = registerAndGetToken("Owner", "9500000001", "owner-o@safora.test", "OWNER");
        String otherOwnerToken = registerAndGetToken("Other Owner", "9500000002", "other-o@safora.test", "OWNER");
        String customerToken = registerAndGetToken("Customer", "9500000003", "cust-o@safora.test", "CUSTOMER");

        String shopId = extractJson(post("/api/v1/shops",
                "{\"name\":\"Quick Wash\",\"phone\":\"9500000001\",\"address\":\"5 Road\",\"city\":\"Pune\","
                        + "\"pinCode\":\"411001\",\"latitude\":18.5,\"longitude\":73.8,\"bays\":2,\"shopType\":\"BIKE\"}",
                bearer(ownerToken)).body(), "id");

        String staffUserId = extractJson(post("/api/v1/shops/" + shopId + "/staff",
                "{\"name\":\"Staff O\",\"phone\":\"9500000004\",\"temporaryPassword\":\"TempPass123!\"}",
                bearer(ownerToken)).body(), "userId");
        String staffTempToken = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"9500000004\",\"password\":\"TempPass123!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "accessToken");
        assertThat(post("/api/v1/auth/change-password",
                "{\"currentPassword\":\"TempPass123!\",\"newPassword\":\"NewStaffPass123!\"}",
                bearer(staffTempToken)).statusCode()).isEqualTo(200);
        String staffToken = extractJson(post("/api/v1/auth/login",
                "{\"identifier\":\"9500000004\",\"password\":\"NewStaffPass123!\",\"clientType\":\"MOBILE\"}",
                Map.of()).body(), "accessToken");

        // Active staff can switch OPEN -> BUSY
        HttpResponse<String> staffRes = patch("/api/v1/shops/" + shopId + "/open-state",
                "{\"openState\":\"BUSY\"}", bearer(staffToken));
        assertThat(staffRes.statusCode()).isEqualTo(200);
        assertThat(staffRes.body()).contains("\"openState\":\"BUSY\"");

        // Owner can switch BUSY -> CLOSED
        HttpResponse<String> ownerRes = patch("/api/v1/shops/" + shopId + "/open-state",
                "{\"openState\":\"CLOSED\"}", bearer(ownerToken));
        assertThat(ownerRes.statusCode()).isEqualTo(200);
        assertThat(ownerRes.body()).contains("\"openState\":\"CLOSED\"");

        // Others denied
        assertThat(patch("/api/v1/shops/" + shopId + "/open-state",
                "{\"openState\":\"OPEN\"}", bearer(otherOwnerToken)).statusCode()).isEqualTo(403);
        assertThat(patch("/api/v1/shops/" + shopId + "/open-state",
                "{\"openState\":\"OPEN\"}", bearer(customerToken)).statusCode()).isEqualTo(403);

        // Deactivated staff loses access
        assertThat(patch("/api/v1/shops/" + shopId + "/staff/" + staffUserId,
                "{\"active\":false}", bearer(ownerToken)).statusCode()).isEqualTo(200);
        assertThat(patch("/api/v1/shops/" + shopId + "/open-state",
                "{\"openState\":\"OPEN\"}", bearer(staffToken)).statusCode()).isIn(401, 403);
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
