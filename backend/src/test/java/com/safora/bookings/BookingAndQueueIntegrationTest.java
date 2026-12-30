package com.safora.bookings;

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
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
        "safora.public-web-base-url=https://app.safora.test"
})
class BookingAndQueueIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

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
    private AdminCliRunner adminCliRunner;

    @Autowired
    private TotpService totpService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryRateLimiter rateLimiter;

    @Autowired
    private BookingExpiryService bookingExpiryService;

    @Autowired
    private FakeMediaStorage fakeStorage;

    private static final java.util.concurrent.atomic.AtomicInteger GLOBAL_SEQ = new java.util.concurrent.atomic.AtomicInteger(1000);
    private final HttpClient client = HttpClient.newHttpClient();
    private int seq = 0;

    @BeforeEach
    void clearState() {
        rateLimiter.clear();
        fakeStorage.clear();
    }

    private record ShopFixture(UUID shopId, UUID ownerId, String ownerToken, String staffToken,
                               UUID normalServiceId, UUID bikeServiceId) {
    }

    private String uniquePhone() {
        return String.format("91%08d", GLOBAL_SEQ.incrementAndGet());
    }

    private String uniqueEmail(String prefix) {
        return prefix + GLOBAL_SEQ.incrementAndGet() + "@safora.test";
    }

    private String registerAndToken(String name, String role) throws Exception {
        String phone = uniquePhone();
        String email = uniqueEmail(role.toLowerCase());
        String body = """
                {"name":"%s","phone":"%s","email":"%s","password":"Password123!","role":"%s","privacyAccepted":true,"clientType":"MOBILE"}
                """.formatted(name, phone, email, role);
        HttpResponse<String> resp = send("POST", "/api/v1/auth/register", body, null);
        assertThat(resp.statusCode()).isEqualTo(201);
        return extractString(resp.body(), "accessToken");
    }

    private String createAdminToken() throws Exception {
        String email = uniqueEmail("admin");
        String phone = uniquePhone();
        String password = "AdminPassword123!";
        String otpAuthUri = adminCliRunner.createAdmin("Admin", phone, email, password);
        Matcher secretMatcher = Pattern.compile("secret=([A-Z2-7]+)").matcher(otpAuthUri);
        assertThat(secretMatcher.find()).isTrue();
        String totpSecret = secretMatcher.group(1);
        User admin = userRepository.findActiveByEmail(email).orElseThrow();
        HttpResponse<String> login = send("POST", "/api/v1/auth/login",
                "{\"identifier\":\"%s\",\"password\":\"%s\",\"clientType\":\"MOBILE\"}".formatted(email, password), null);
        assertThat(login.statusCode()).isEqualTo(200);
        String challenge = extractString(login.body(), "mfaChallengeToken");
        String code = totpService.generateCodeAt(totpSecret, Instant.now());
        HttpResponse<String> verify = send("POST", "/api/v1/auth/admin/verify-totp",
                "{\"mfaChallengeToken\":\"%s\",\"code\":\"%s\",\"clientType\":\"MOBILE\"}".formatted(challenge, code), null);
        assertThat(verify.statusCode()).isEqualTo(200);
        assertThat(admin.getId()).isNotNull();
        return extractString(verify.body(), "accessToken");
    }

    private ShopFixture createApprovedShop(String adminToken, int bays, boolean withActiveFee) throws Exception {
        String ownerToken = registerAndToken("Owner", "OWNER");
        String hoursJson = """
                [
                  {"weekday":1,"opensAt":"08:00","closesAt":"22:00","closed":false},
                  {"weekday":2,"opensAt":"08:00","closesAt":"22:00","closed":false},
                  {"weekday":3,"opensAt":"08:00","closesAt":"22:00","closed":false},
                  {"weekday":4,"opensAt":"08:00","closesAt":"22:00","closed":false},
                  {"weekday":5,"opensAt":"08:00","closesAt":"22:00","closed":false},
                  {"weekday":6,"opensAt":"08:00","closesAt":"22:00","closed":false},
                  {"weekday":7,"opensAt":"08:00","closesAt":"22:00","closed":false}
                ]
                """;
        String shopBody = """
                {"name":"Shop-%d","phone":"9876543210","address":"12 MG Road","city":"Pune","pinCode":"411001",
                 "latitude":18.52,"longitude":73.85,"bays":%d,"shopType":"BOTH","hours":%s}
                """.formatted(++seq, bays, hoursJson);
        HttpResponse<String> created = send("POST", "/api/v1/shops", shopBody, ownerToken);
        assertThat(created.statusCode()).isEqualTo(201);
        UUID shopId = UUID.fromString(extractString(created.body(), "id"));

        // Attach FRONT photo + ADDRESS_PROOF document via fake storage
        String photoId = fakeStorage.putFile("/shops/" + shopId + "/photos/front.jpg", "image/jpeg", 1000, false);
        assertThat(send("POST", "/api/v1/shops/" + shopId + "/photos",
                "{\"kind\":\"FRONT\",\"imagekitFileId\":\"%s\",\"sortOrder\":0}".formatted(photoId), ownerToken).statusCode()).isEqualTo(201);
        String docId = fakeStorage.putFile("/shops/" + shopId + "/documents/addr.pdf", "application/pdf", 1000, true);
        assertThat(send("POST", "/api/v1/shops/" + shopId + "/documents",
                "{\"kind\":\"ADDRESS_PROOF\",\"imagekitFileId\":\"%s\"}".formatted(docId), ownerToken).statusCode()).isEqualTo(201);

        // Mandatory services for BOTH
        HttpResponse<String> bikeSvc = send("POST", "/api/v1/shops/" + shopId + "/services", """
                {"name":"Bike Wash","type":"BIKE_WASH","prices":[{"vehicleType":"BIKE","pricePaise":10000,"durationMin":15}]}
                """, ownerToken);
        assertThat(bikeSvc.statusCode()).isEqualTo(201);
        UUID bikeSvcId = UUID.fromString(extractString(bikeSvc.body(), "id"));

        HttpResponse<String> normalSvc = send("POST", "/api/v1/shops/" + shopId + "/services", """
                {"name":"Normal Car","type":"CAR_NORMAL","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":25000,"durationMin":30},
                  {"vehicleType":"SEDAN","pricePaise":30000,"durationMin":30},
                  {"vehicleType":"SUV","pricePaise":45000,"durationMin":45}
                ]}
                """, ownerToken);
        assertThat(normalSvc.statusCode()).isEqualTo(201);
        UUID normalSvcId = UUID.fromString(extractString(normalSvc.body(), "id"));

        assertThat(send("POST", "/api/v1/shops/" + shopId + "/services", """
                {"name":"Premium Car","type":"CAR_PREMIUM","prices":[
                  {"vehicleType":"HATCHBACK","pricePaise":40000,"durationMin":45},
                  {"vehicleType":"SEDAN","pricePaise":50000,"durationMin":45},
                  {"vehicleType":"SUV","pricePaise":65000,"durationMin":60}
                ]}
                """, ownerToken).statusCode()).isEqualTo(201);

        assertThat(send("POST", "/api/v1/admin/shops/" + shopId + "/decision",
                "{\"decision\":\"APPROVED\"}", adminToken).statusCode()).isEqualTo(200);

        if (withActiveFee) {
            Instant from = Instant.now().minusSeconds(3600);
            Instant to = Instant.now().plusSeconds(86400 * 30L);
            assertThat(send("POST", "/api/v1/admin/shops/" + shopId + "/fees",
                    "{\"amountPaise\":0,\"validFrom\":\"%s\",\"validTo\":\"%s\",\"reference\":\"FREE-TEST\"}".formatted(from, to),
                    adminToken).statusCode()).isEqualTo(201);
        }

        // Create staff account and change temporary password
        String staffPhone = uniquePhone();
        assertThat(send("POST", "/api/v1/shops/" + shopId + "/staff",
                "{\"name\":\"Ravi\",\"phone\":\"%s\",\"temporaryPassword\":\"TempPass123!\"}".formatted(staffPhone),
                ownerToken).statusCode()).isEqualTo(201);
        HttpResponse<String> staffLogin = send("POST", "/api/v1/auth/login",
                "{\"identifier\":\"%s\",\"password\":\"TempPass123!\",\"clientType\":\"MOBILE\"}".formatted(staffPhone), null);
        String tempToken = extractString(staffLogin.body(), "accessToken");
        assertThat(send("POST", "/api/v1/auth/change-password",
                "{\"currentPassword\":\"TempPass123!\",\"newPassword\":\"StaffPass123!\"}", tempToken).statusCode()).isEqualTo(200);
        HttpResponse<String> staffLogin2 = send("POST", "/api/v1/auth/login",
                "{\"identifier\":\"%s\",\"password\":\"StaffPass123!\",\"clientType\":\"MOBILE\"}".formatted(staffPhone), null);
        String staffToken = extractString(staffLogin2.body(), "accessToken");

        UUID ownerId = jdbcTemplate.queryForObject("SELECT owner_id FROM shops WHERE id = ?", UUID.class, shopId);
        return new ShopFixture(shopId, ownerId, ownerToken, staffToken, normalSvcId, bikeSvcId);
    }

    private Instant tomorrowSlotIst(int hour, int minute) {
        return LocalDate.now(IST).plusDays(1).atTime(hour, minute).atZone(IST).toInstant();
    }

    @Test
    void vehiclesCrudAndExpiredFeeRulesWork() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, false);
        String customer = registerAndToken("Cust", "CUSTOMER");

        // Vehicles CRUD
        HttpResponse<String> vCreate = send("POST", "/api/v1/vehicles",
                "{\"vehicleType\":\"HATCHBACK\",\"number\":\" mh12ab1234 \"}", customer);
        assertThat(vCreate.statusCode()).isEqualTo(201);
        assertThat(vCreate.body()).contains("\"MH12AB1234\"");
        String vehicleId = extractString(vCreate.body(), "id");

        assertThat(send("POST", "/api/v1/vehicles",
                "{\"vehicleType\":\"HATCHBACK\",\"number\":\"MH12AB1234\"}", customer).statusCode()).isEqualTo(409);

        assertThat(send("PUT", "/api/v1/vehicles/" + vehicleId,
                "{\"vehicleType\":\"SEDAN\",\"number\":\"MH12AB9999\"}", customer).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/vehicles", null, customer).body()).contains("MH12AB9999");

        // Other customer forbidden
        String otherCustomer = registerAndToken("Other", "CUSTOMER");
        assertThat(send("DELETE", "/api/v1/vehicles/" + vehicleId, null, otherCustomer).statusCode()).isEqualTo(403);
        assertThat(send("DELETE", "/api/v1/vehicles/" + vehicleId, null, customer).statusCode()).isEqualTo(204);

        // No active fee: online paused, walk-ins still allowed, shop stays listed
        assertThat(send("GET", "/api/v1/shops", null, null).body())
                .contains(shop.shopId.toString()).contains("\"onlineBookingEnabled\":false");
        assertThat(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12AA0001","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(10, 0)), customer).statusCode()).isEqualTo(403);

        assertThat(send("POST", "/api/v1/public/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12BK0001","guestPhone":"9876500001"}
                """.formatted(shop.bikeServiceId), null).statusCode()).isEqualTo(201);

        // Owner views empty fees; admin records 0-paise fee -> online enabled
        assertThat(send("GET", "/api/v1/shops/" + shop.shopId + "/fees", null, shop.ownerToken).body())
                .contains("\"onlineBookingEnabled\":false");
        assertThat(send("POST", "/api/v1/admin/shops/" + shop.shopId + "/fees",
                "{\"amountPaise\":0,\"validFrom\":\"%s\",\"validTo\":\"%s\"}"
                        .formatted(Instant.now().minusSeconds(60), Instant.now().plusSeconds(86400)), admin).statusCode()).isEqualTo(201);
        assertThat(send("GET", "/api/v1/shops/" + shop.shopId + "/fees", null, shop.ownerToken).body())
                .contains("\"onlineBookingEnabled\":true");
    }

    @Test
    void slotsOmitPastTimesTodayAndShowTomorrowCapacity() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 1, true);
        String customer = registerAndToken("Cust", "CUSTOMER");

        String today = LocalDate.now(IST).toString();
        HttpResponse<String> todaySlots = send("GET",
                "/api/v1/shops/" + shop.shopId + "/slots?serviceId=" + shop.normalServiceId + "&vehicleType=HATCHBACK&date=" + today,
                null, null);
        assertThat(todaySlots.statusCode()).isEqualTo(200);
        Instant now = Instant.now();
        Matcher m = Pattern.compile("\"start\":\"([^\"]+)\"").matcher(todaySlots.body());
        while (m.find()) {
            assertThat(Instant.parse(m.group(1))).isAfter(now);
        }

        // Book tomorrow 10:00 (30 min) on 1-bay shop -> 10:00 and 10:15 unavailable
        Instant slot = tomorrowSlotIst(10, 0);
        assertThat(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12SL0001","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, slot), customer).statusCode()).isEqualTo(201);

        String tomorrow = LocalDate.now(IST).plusDays(1).toString();
        HttpResponse<String> tomorrowSlots = send("GET",
                "/api/v1/shops/" + shop.shopId + "/slots?serviceId=" + shop.normalServiceId + "&vehicleType=HATCHBACK&date=" + tomorrow,
                null, null);
        assertThat(tomorrowSlots.body()).contains("\"start\":\"" + slot + "\",\"end\":\"" + slot.plusSeconds(1800) + "\",\"available\":false");
    }

    @Test
    void concurrentDoubleBookingPreventsOverbooking() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 1, true);
        String c1 = registerAndToken("C1", "CUSTOMER");
        String c2 = registerAndToken("C2", "CUSTOMER");
        Instant slot = tomorrowSlotIst(11, 0);

        List<Integer> statuses = runConcurrently(List.of(
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12DB0001","slotStart":"%s"}
                        """.formatted(shop.shopId, shop.normalServiceId, slot), c1).statusCode(),
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12DB0002","slotStart":"%s"}
                        """.formatted(shop.shopId, shop.normalServiceId, slot), c2).statusCode()
        ));
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    }

    @Test
    void concurrentAcceptVsExpiryNeverAcceptsExpiredBooking() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, true);
        String customer = registerAndToken("Cust", "CUSTOMER");
        Instant slot = tomorrowSlotIst(12, 0);

        for (int attempt = 0; attempt < 5; attempt++) {
            HttpResponse<String> created = send("POST", "/api/v1/bookings", """
                    {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12EX%04d","slotStart":"%s"}
                    """.formatted(shop.shopId, shop.normalServiceId, attempt, slot), customer);
            assertThat(created.statusCode()).isEqualTo(201);
            UUID bookingId = UUID.fromString(extractString(created.body(), "id"));

            // Force booking to be expired in DB
            jdbcTemplate.update("UPDATE bookings SET request_expires_at = ? WHERE id = ?",
                    java.sql.Timestamp.from(Instant.now().minusSeconds(60)), bookingId);

            runConcurrently(List.of(
                    () -> send("POST", "/api/v1/bookings/" + bookingId + "/accept", null, shop.staffToken).statusCode(),
                    () -> send("GET", "/api/v1/shops/" + shop.shopId + "/queue", null, shop.ownerToken).statusCode()
            ));

            String status = jdbcTemplate.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, bookingId);
            assertThat(status).isEqualTo("REJECTED");
            Integer autoEvents = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM booking_events WHERE booking_id = ? AND event_type = 'AUTO_REJECTED'",
                    Integer.class, bookingId);
            assertThat(autoEvents).isEqualTo(1);
        }
    }

    @Test
    void concurrentQrWalkInSamePhoneAllowsOnePendingAndTracksStartCodeSafely() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, true);

        String qrBody = """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12QR0001","guestName":"Kiran","guestPhone":"9876511111"}
                """.formatted(shop.bikeServiceId);

        List<HttpResponse<String>> responses = runConcurrently(List.of(
                () -> send("POST", "/api/v1/public/shops/" + shop.shopId + "/walk-ins", qrBody, null),
                () -> send("POST", "/api/v1/public/shops/" + shop.shopId + "/walk-ins", qrBody, null)
        ));
        assertThat(responses.stream().map(HttpResponse::statusCode).toList()).containsExactlyInAnyOrder(201, 409);

        HttpResponse<String> ok = responses.stream().filter(r -> r.statusCode() == 201).findFirst().orElseThrow();
        UUID bookingId = UUID.fromString(extractString(ok.body(), "id"));
        String trackingToken = extractString(ok.body(), "trackingToken");

        // Raw tracking token is NEVER stored in DB
        String storedHash = jdbcTemplate.queryForObject("SELECT tracking_token_hash FROM bookings WHERE id = ?", String.class, bookingId);
        assertThat(storedHash).isNotEqualTo(trackingToken).hasSize(64);

        // Accept -> no startCode in staff response, startCode visible on public tracking link
        HttpResponse<String> accepted = send("POST", "/api/v1/bookings/" + bookingId + "/accept", null, shop.staffToken);
        assertThat(accepted.statusCode()).isEqualTo(200);
        assertThat(accepted.body()).doesNotContain("\"startCode\"").contains("W-01");

        HttpResponse<String> track = send("GET", "/api/v1/public/bookings/" + trackingToken, null, null);
        assertThat(track.statusCode()).isEqualTo(200);
        String startCode = extractString(track.body(), "startCode");
        assertThat(startCode).matches("^[0-9]{4}$");

        // Start directly from ACCEPTED -> records arrival + start together, clears start_code_encrypted
        HttpResponse<String> started = send("POST", "/api/v1/bookings/" + bookingId + "/start",
                "{\"startCode\":\"%s\"}".formatted(startCode), shop.staffToken);
        assertThat(started.statusCode()).isEqualTo(200);
        assertThat(started.body()).contains("\"status\":\"WASHING\"");
        String encAfterStart = jdbcTemplate.queryForObject("SELECT start_code_encrypted FROM bookings WHERE id = ?", String.class, bookingId);
        assertThat(encAfterStart).isNull();

        List<String> transitions = jdbcTemplate.queryForList(
                "SELECT from_status || '->' || to_status FROM booking_events WHERE booking_id = ? ORDER BY created_at ASC",
                String.class, bookingId);
        assertThat(transitions).contains("ACCEPTED->WAITING", "WAITING->WASHING");

        // Tracking link no longer shows startCode once WASHING
        assertThat(send("GET", "/api/v1/public/bookings/" + trackingToken, null, null).body())
                .doesNotContain("\"startCode\"");
    }

    @Test
    void fullLifecycleStartCodeLockoutBypassEarningsAndCounterQr() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, true);
        String customer = registerAndToken("Cust", "CUSTOMER");

        // Booking 1: test 5 wrong start code attempts -> 429 START_CODE_LOCKED persisted in DB
        HttpResponse<String> b1 = send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12LC0001","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(10, 0)), customer);
        UUID b1Id = UUID.fromString(extractString(b1.body(), "id"));
        HttpResponse<String> acc1 = send("POST", "/api/v1/bookings/" + b1Id + "/accept", null, shop.ownerToken);
        assertThat(acc1.statusCode()).isEqualTo(200);
        assertThat(acc1.body()).doesNotContain("\"startCode\"").contains("A-01");

        // Staff/owner queue and detail NEVER expose startCode
        assertThat(send("GET", "/api/v1/shops/" + shop.shopId + "/queue", null, shop.staffToken).body()).doesNotContain("\"startCode\"");
        assertThat(send("GET", "/api/v1/bookings/" + b1Id, null, shop.ownerToken).body()).doesNotContain("\"startCode\"");

        // Move booking to today IST so arrive/start are allowed on the booking date
        jdbcTemplate.update("UPDATE bookings SET slot_start = ?, slot_end = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now()),
                java.sql.Timestamp.from(Instant.now().plusSeconds(1800)), b1Id);

        String realCode = extractString(send("GET", "/api/v1/bookings/" + b1Id, null, customer).body(), "startCode");
        String wrongCode = "0000".equals(realCode) ? "0001" : "0000";

        for (int i = 0; i < 4; i++) {
            assertThat(send("POST", "/api/v1/bookings/" + b1Id + "/start",
                    "{\"startCode\":\"%s\"}".formatted(wrongCode), shop.staffToken).statusCode()).isEqualTo(401);
        }
        assertThat(send("POST", "/api/v1/bookings/" + b1Id + "/start",
                "{\"startCode\":\"%s\"}".formatted(wrongCode), shop.staffToken).statusCode()).isEqualTo(429);
        assertThat(jdbcTemplate.queryForObject("SELECT start_code_attempts FROM bookings WHERE id = ?", Integer.class, b1Id))
                .isEqualTo(5);

        // Bypass works and audits START_CODE_BYPASSED
        assertThat(send("POST", "/api/v1/bookings/" + b1Id + "/start",
                "{\"bypassStartCode\":true,\"reason\":\"Phone dead\"}", shop.staffToken).statusCode()).isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM booking_events WHERE booking_id = ? AND event_type = 'START_CODE_BYPASSED'",
                Integer.class, b1Id)).isEqualTo(1);

        // Complete -> Paid (UPI) -> Earnings
        assertThat(send("POST", "/api/v1/bookings/" + b1Id + "/done", null, shop.staffToken).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/v1/bookings/" + b1Id + "/paid", "{\"paidMode\":\"UPI\"}", shop.staffToken).statusCode()).isEqualTo(200);

        HttpResponse<String> earnings = send("GET", "/api/v1/shops/" + shop.shopId + "/earnings", null, shop.ownerToken);
        assertThat(earnings.statusCode()).isEqualTo(200);
        assertThat(earnings.body()).contains("\"totalBookings\":1").contains("\"totalPaise\":25000").contains("\"UPI\":25000");

        // Counter QR
        assertThat(send("GET", "/api/v1/shops/" + shop.shopId + "/qr", null, shop.staffToken).body())
                .contains("/walk-in/" + shop.shopId);
    }

    @Test
    void overrunAndLateGracePeriodRulesAreEnforced() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 1, true);
        String customer = registerAndToken("Cust", "CUSTOMER");

        // 1. WASHING overrun blocks walk-in and second start
        HttpResponse<String> w1 = send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12OV0001"}
                """.formatted(shop.bikeServiceId), shop.staffToken);
        UUID w1Id = UUID.fromString(extractString(w1.body(), "id"));
        assertThat(send("POST", "/api/v1/bookings/" + w1Id + "/start", null, shop.staffToken).statusCode()).isEqualTo(200);
        // Backdate slot_end into the past
        jdbcTemplate.update("UPDATE bookings SET slot_start = ?, slot_end = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1800)),
                java.sql.Timestamp.from(Instant.now().minusSeconds(60)), w1Id);
        assertThat(send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12OV0002"}
                """.formatted(shop.bikeServiceId), shop.staffToken).statusCode()).isEqualTo(409);
        assertThat(send("POST", "/api/v1/bookings/" + w1Id + "/done", null, shop.staffToken).statusCode()).isEqualTo(200);

        // 2. WAITING overrun blocks walk-in
        HttpResponse<String> w2 = send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12OV0003"}
                """.formatted(shop.bikeServiceId), shop.staffToken);
        UUID w2Id = UUID.fromString(extractString(w2.body(), "id"));
        jdbcTemplate.update("UPDATE bookings SET slot_start = ?, slot_end = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1800)),
                java.sql.Timestamp.from(Instant.now().minusSeconds(60)), w2Id);
        assertThat(send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12OV0004"}
                """.formatted(shop.bikeServiceId), shop.staffToken).statusCode()).isEqualTo(409);
        assertThat(send("POST", "/api/v1/bookings/" + w2Id + "/cancel", "{\"reason\":\"Left\"}", shop.staffToken).statusCode()).isEqualTo(200);

        // 3. Late online booking grace period: NO_SHOW blocked before +10m, allowed after +10m, walk-in allowed after +10m
        HttpResponse<String> ob = send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12GR0001","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(13, 0)), customer);
        UUID obId = UUID.fromString(extractString(ob.body(), "id"));
        assertThat(send("POST", "/api/v1/bookings/" + obId + "/accept", null, shop.staffToken).statusCode()).isEqualTo(200);

        // Move slot_start to 5 min ago (inside grace)
        jdbcTemplate.update("UPDATE bookings SET slot_start = ?, slot_end = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(300)),
                java.sql.Timestamp.from(Instant.now().plusSeconds(1500)), obId);
        assertThat(send("POST", "/api/v1/bookings/" + obId + "/no-show", null, shop.staffToken).statusCode()).isEqualTo(409);
        assertThat(send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12GR0002"}
                """.formatted(shop.bikeServiceId), shop.staffToken).statusCode()).isEqualTo(409);

        // Move slot_start to 11 min ago (past grace)
        jdbcTemplate.update("UPDATE bookings SET slot_start = ?, slot_end = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(660)),
                java.sql.Timestamp.from(Instant.now().plusSeconds(1140)), obId);
        // Walk-in now allowed!
        assertThat(send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12GR0003"}
                """.formatted(shop.bikeServiceId), shop.staffToken).statusCode()).isEqualTo(201);
        // NO_SHOW now allowed and clears start_code_encrypted
        assertThat(send("POST", "/api/v1/bookings/" + obId + "/no-show", "{\"note\":\"Late\"}", shop.staffToken).statusCode()).isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject("SELECT start_code_encrypted FROM bookings WHERE id = ?", String.class, obId)).isNull();
    }

    @Test
    void onlineBookingLimitAndVehicleTimeConflictEnforced() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 3, true);
        String customer = registerAndToken("Cust", "CUSTOMER");

        for (int i = 0; i < 3; i++) {
            HttpResponse<String> r = send("POST", "/api/v1/bookings", """
                    {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12LM000%d","slotStart":"%s"}
                    """.formatted(shop.shopId, shop.normalServiceId, i, tomorrowSlotIst(10 + i, 0)), customer);
            assertThat(r.statusCode()).isEqualTo(201);
        }
        // 4th active online booking -> 409 BOOKING_LIMIT_EXCEEDED
        HttpResponse<String> fourth = send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12LM0009","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(15, 0)), customer);
        assertThat(fourth.statusCode()).isEqualTo(409);
        assertThat(fourth.body()).contains("BOOKING_LIMIT_EXCEEDED");

        // Same vehicle overlapping another booking (different customer) -> 409 VEHICLE_TIME_CONFLICT
        String c2 = registerAndToken("C2", "CUSTOMER");
        HttpResponse<String> overlap = send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"mh12lm0000","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(10, 15)), c2);
        assertThat(overlap.statusCode()).isEqualTo(409);
        assertThat(overlap.body()).contains("VEHICLE_TIME_CONFLICT");
    }

    @Test
    void suspendedAndPendingShopsBlockNewAndAcceptWhileAllowingFinishAndCancel() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, true);
        String customer = registerAndToken("Cust", "CUSTOMER");

        // Create two online bookings: accept one, leave one REQUESTED
        UUID acceptedId = UUID.fromString(extractString(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12SU0001","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(10, 0)), customer).body(), "id"));
        UUID pendingId = UUID.fromString(extractString(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12SU0002","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(11, 0)), customer).body(), "id"));
        assertThat(send("POST", "/api/v1/bookings/" + acceptedId + "/accept", null, shop.staffToken).statusCode()).isEqualTo(200);

        // Admin suspends shop
        assertThat(send("POST", "/api/v1/admin/shops/" + shop.shopId + "/decision",
                "{\"decision\":\"SUSPENDED\",\"reason\":\"Safety check\"}", admin).statusCode()).isEqualTo(200);

        // New requests and accept blocked
        assertThat(send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12SU0003"}
                """.formatted(shop.bikeServiceId), shop.staffToken).statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/v1/bookings/" + pendingId + "/accept", null, shop.staffToken).statusCode()).isEqualTo(403);

        // Existing accepted booking can still be cancelled or finished
        assertThat(send("POST", "/api/v1/bookings/" + acceptedId + "/cancel", "{\"reason\":\"Suspended\"}", shop.staffToken).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/v1/bookings/" + pendingId + "/cancel", "{\"reason\":\"Suspended\"}", shop.ownerToken).statusCode()).isEqualTo(200);

        // Reinstate then force back to PENDING via material change -> blocks new walk-ins and accept too
        assertThat(send("POST", "/api/v1/admin/shops/" + shop.shopId + "/decision",
                "{\"decision\":\"REINSTATED\"}", admin).statusCode()).isEqualTo(200);
        UUID pendingId2 = UUID.fromString(extractString(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12SU0004","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(14, 0)), customer).body(), "id"));
        String hoursJson = """
                [{"weekday":1,"opensAt":"08:00","closesAt":"22:00","closed":false}]
                """;
        assertThat(send("PUT", "/api/v1/shops/" + shop.shopId, """
                {"name":"Renamed-Shop","phone":"9876543210","address":"12 MG Road","city":"Pune","pinCode":"411001",
                 "latitude":18.52,"longitude":73.85,"bays":2,"shopType":"BOTH","hours":%s}
                """.formatted(hoursJson), shop.ownerToken).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/v1/shops/" + shop.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12SU0005"}
                """.formatted(shop.bikeServiceId), shop.staffToken).statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/v1/bookings/" + pendingId2 + "/accept", null, shop.staffToken).statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/v1/bookings/" + pendingId2 + "/cancel", "{\"reason\":\"Pending\"}", shop.ownerToken).statusCode()).isEqualTo(200);
    }

    @Test
    void accountDeletionCancelsActiveBookingsAndBlocksWhileWashing() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, true);

        // Case 1: Active REQUESTED booking -> delete succeeds, booking cancelled + start code null
        String c1 = registerAndToken("C1", "CUSTOMER");
        UUID b1 = UUID.fromString(extractString(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12DL0001","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(10, 0)), c1).body(), "id"));
        assertThat(send("DELETE", "/api/v1/users/me", null, c1).statusCode()).isEqualTo(204);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, b1)).isEqualTo("CANCELLED");

        // Case 2: WASHING booking -> delete blocked with 409 CONFLICT
        String c2 = registerAndToken("C2", "CUSTOMER");
        UUID b2 = UUID.fromString(extractString(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12DL0002","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(12, 0)), c2).body(), "id"));
        assertThat(send("POST", "/api/v1/bookings/" + b2 + "/accept", null, shop.staffToken).statusCode()).isEqualTo(200);
        // Move booking to today IST so start is allowed on the booking date
        jdbcTemplate.update("UPDATE bookings SET slot_start = ?, slot_end = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now()),
                java.sql.Timestamp.from(Instant.now().plusSeconds(1800)), b2);
        String code = extractString(send("GET", "/api/v1/bookings/" + b2, null, c2).body(), "startCode");
        assertThat(send("POST", "/api/v1/bookings/" + b2 + "/start", "{\"startCode\":\"%s\"}".formatted(code), shop.staffToken).statusCode()).isEqualTo(200);
        assertThat(send("DELETE", "/api/v1/users/me", null, c2).statusCode()).isEqualTo(409);
    }

    @Test
    void vehicleCorrectionAndCrossShopIsolationWork() throws Exception {
        String admin = createAdminToken();
        ShopFixture shopA = createApprovedShop(admin, 1, true);
        ShopFixture shopB = createApprovedShop(admin, 1, true);
        String customer = registerAndToken("Cust", "CUSTOMER");

        // Pending QR walk-in skips capacity on vehicle correction
        HttpResponse<String> qr = send("POST", "/api/v1/public/shops/" + shopA.shopId + "/walk-ins", """
                {"serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12VC0001","guestPhone":"9876599999"}
                """.formatted(shopA.normalServiceId), null);
        UUID qrId = UUID.fromString(extractString(qr.body(), "id"));
        assertThat(send("PATCH", "/api/v1/bookings/" + qrId + "/vehicle",
                "{\"vehicleType\":\"SUV\",\"customerConfirmed\":false}", shopA.staffToken).statusCode()).isEqualTo(400);
        HttpResponse<String> corrected = send("PATCH", "/api/v1/bookings/" + qrId + "/vehicle",
                "{\"vehicleType\":\"SUV\",\"customerConfirmed\":true,\"note\":\"Actually SUV\"}", shopA.staffToken);
        assertThat(corrected.statusCode()).isEqualTo(200);
        assertThat(corrected.body()).contains("\"pricePaise\":45000").contains("\"durationMin\":45");

        // Online booking colliding with next booking when upgraded from HATCHBACK (30m) to SUV (45m) -> 409 SLOT_FULL
        UUID first = UUID.fromString(extractString(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12VC0002","slotStart":"%s"}
                """.formatted(shopA.shopId, shopA.normalServiceId, tomorrowSlotIst(10, 0)), customer).body(), "id"));
        assertThat(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12VC0003","slotStart":"%s"}
                """.formatted(shopA.shopId, shopA.normalServiceId, tomorrowSlotIst(10, 30)), customer).statusCode()).isEqualTo(201);
        HttpResponse<String> collide = send("PATCH", "/api/v1/bookings/" + first + "/vehicle",
                "{\"vehicleType\":\"SUV\",\"customerConfirmed\":true}", shopA.staffToken);
        assertThat(collide.statusCode()).isEqualTo(409);
        assertThat(collide.body()).contains("SLOT_FULL");

        // Cross-shop isolation
        assertThat(send("GET", "/api/v1/shops/" + shopA.shopId + "/queue", null, shopB.ownerToken).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/api/v1/shops/" + shopA.shopId + "/earnings", null, shopB.ownerToken).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/api/v1/shops/" + shopA.shopId + "/qr", null, shopB.staffToken).statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/v1/bookings/" + first + "/accept", null, shopB.staffToken).statusCode()).isEqualTo(403);
    }

    @Test
    void concurrentLimitsAndSameVehicleAcrossTwoShopsDoNotRaceOrDeadlock() throws Exception {
        String admin = createAdminToken();
        ShopFixture shopA = createApprovedShop(admin, 3, true);
        ShopFixture shopB = createApprovedShop(admin, 3, true);

        // 1. Same customer racing booking #3 and #4 across Shop A and Shop B (max 3 active online)
        String cust = registerAndToken("LimitCust", "CUSTOMER");
        assertThat(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12CL0001","slotStart":"%s"}
                """.formatted(shopA.shopId, shopA.normalServiceId, tomorrowSlotIst(10, 0)), cust).statusCode()).isEqualTo(201);
        assertThat(send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12CL0002","slotStart":"%s"}
                """.formatted(shopB.shopId, shopB.normalServiceId, tomorrowSlotIst(11, 0)), cust).statusCode()).isEqualTo(201);

        List<HttpResponse<String>> limitRace = runConcurrently(List.of(
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12CL0003","slotStart":"%s"}
                        """.formatted(shopA.shopId, shopA.normalServiceId, tomorrowSlotIst(12, 0)), cust),
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12CL0004","slotStart":"%s"}
                        """.formatted(shopB.shopId, shopB.normalServiceId, tomorrowSlotIst(13, 0)), cust)
        ));
        assertThat(limitRace.stream().map(HttpResponse::statusCode).toList()).containsExactlyInAnyOrder(201, 409);
        assertThat(limitRace.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow().body())
                .contains("BOOKING_LIMIT_EXCEEDED");

        // 2. Two DIFFERENT customers racing the SAME vehicle number across Shop A and Shop B
        String owner1 = registerAndToken("VehOwner1", "CUSTOMER");
        String owner2 = registerAndToken("VehOwner2", "CUSTOMER");
        Instant sharedSlot = tomorrowSlotIst(14, 0);
        List<HttpResponse<String>> vehicleRace = runConcurrently(List.of(
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12RACE99","slotStart":"%s"}
                        """.formatted(shopA.shopId, shopA.normalServiceId, sharedSlot), owner1),
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":" mh12race99 ","slotStart":"%s"}
                        """.formatted(shopB.shopId, shopB.normalServiceId, sharedSlot.plusSeconds(900)), owner2)
        ));
        assertThat(vehicleRace.stream().map(HttpResponse::statusCode).toList()).containsExactlyInAnyOrder(201, 409);
        assertThat(vehicleRace.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow().body())
                .contains("VEHICLE_TIME_CONFLICT");

        // 3. Concurrent DELETE /users/me and POST /bookings for the same customer must not deadlock
        String delCust = registerAndToken("DelRace", "CUSTOMER");
        List<Integer> delRace = runConcurrently(List.of(
                () -> send("DELETE", "/api/v1/users/me", null, delCust).statusCode(),
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12DELR01","slotStart":"%s"}
                        """.formatted(shopA.shopId, shopA.normalServiceId, tomorrowSlotIst(16, 0)), delCust).statusCode(),
                () -> send("POST", "/api/v1/bookings", """
                        {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12DELR02","slotStart":"%s"}
                        """.formatted(shopB.shopId, shopB.normalServiceId, tomorrowSlotIst(17, 0)), delCust).statusCode()
        ));
        assertThat(delRace.getFirst()).isEqualTo(204);
        Integer activeLeft = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE vehicle_number IN ('MH12DELR01', 'MH12DELR02') " +
                        "AND status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING')",
                Integer.class);
        assertThat(activeLeft).isZero();
    }

    @Test
    void slotsEndpointIsRateLimitedByClientIp() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 1, true);
        String tomorrow = LocalDate.now(IST).plusDays(1).toString();
        String path = "/api/v1/shops/" + shop.shopId + "/slots?serviceId=" + shop.normalServiceId
                + "&vehicleType=HATCHBACK&date=" + tomorrow;

        for (int i = 0; i < 60; i++) {
            assertThat(send("GET", path, null, null).statusCode()).isEqualTo(200);
        }
        HttpResponse<String> blocked = send("GET", path, null, null);
        assertThat(blocked.statusCode()).isEqualTo(429);
        assertThat(blocked.body()).contains("RATE_LIMITED");
    }

    @Test
    void arriveAndStartRefusedBeforeOnlineBookingDateIst() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, true);
        String customer = registerAndToken("EarlyCust", "CUSTOMER");

        HttpResponse<String> created = send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12DT0001","slotStart":"%s"}
                """.formatted(shop.shopId, shop.normalServiceId, tomorrowSlotIst(10, 0)), customer);
        UUID bookingId = UUID.fromString(extractString(created.body(), "id"));
        assertThat(send("POST", "/api/v1/bookings/" + bookingId + "/accept", null, shop.staffToken).statusCode()).isEqualTo(200);

        String startCode = extractString(send("GET", "/api/v1/bookings/" + bookingId, null, customer).body(), "startCode");
        assertThat(send("POST", "/api/v1/bookings/" + bookingId + "/arrive", null, shop.staffToken).statusCode()).isEqualTo(409);
        assertThat(send("POST", "/api/v1/bookings/" + bookingId + "/start",
                "{\"startCode\":\"%s\"}".formatted(startCode), shop.staffToken).statusCode()).isEqualTo(409);

        // Once on the booking date (IST), both arrive and start succeed
        jdbcTemplate.update("UPDATE bookings SET slot_start = ?, slot_end = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now()),
                java.sql.Timestamp.from(Instant.now().plusSeconds(1800)), bookingId);
        assertThat(send("POST", "/api/v1/bookings/" + bookingId + "/arrive", null, shop.staffToken).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/v1/bookings/" + bookingId + "/start",
                "{\"startCode\":\"%s\"}".formatted(startCode), shop.staffToken).statusCode()).isEqualTo(200);
    }

    @Test
    void shopSearchQueryIsCaseInsensitiveApprovedOnlyEscapesWildcardsAndLimitsLength() throws Exception {
        String admin = createAdminToken();
        ShopFixture shop = createApprovedShop(admin, 2, true);
        ShopFixture hiddenShop = createApprovedShop(admin, 2, true);

        // Give approved shop a literal underscore & distinctive name/address/city
        jdbcTemplate.update("UPDATE shops SET name = 'Aqua_Wash Hub', city = 'Nashik', address = '42 College Road' WHERE id = ?",
                shop.shopId);
        jdbcTemplate.update("UPDATE shops SET name = 'Aqua_Wash Hidden', city = 'Nashik', address = '99 Secret Road', status = 'SUSPENDED' WHERE id = ?",
                hiddenShop.shopId);

        // Case-insensitive match on name, city, and address — approved only
        HttpResponse<String> byName = send("GET", "/api/v1/shops?q=aqua_wash", null, null);
        assertThat(byName.statusCode()).isEqualTo(200);
        assertThat(byName.body()).contains(shop.shopId.toString()).doesNotContain(hiddenShop.shopId.toString());

        HttpResponse<String> byCity = send("GET", "/api/v1/shops?q=NASHIK", null, null);
        assertThat(byCity.statusCode()).isEqualTo(200);
        assertThat(byCity.body()).contains(shop.shopId.toString()).doesNotContain(hiddenShop.shopId.toString());

        HttpResponse<String> byAddress = send("GET", "/api/v1/shops?q=college%20road", null, null);
        assertThat(byAddress.statusCode()).isEqualTo(200);
        assertThat(byAddress.body()).contains(shop.shopId.toString());

        // '%' must be treated as literal text, NOT wildcard matching all shops
        HttpResponse<String> pctSearch = send("GET", "/api/v1/shops?q=%25", null, null);
        assertThat(pctSearch.statusCode()).isEqualTo(200);
        assertThat(pctSearch.body()).contains("\"totalElements\":0");

        // '_' must be treated as literal underscore (matches Aqua_Wash, NOT "AquaXWash")
        HttpResponse<String> wildUnderscore = send("GET", "/api/v1/shops?q=aquaXwash", null, null);
        assertThat(wildUnderscore.statusCode()).isEqualTo(200);
        assertThat(wildUnderscore.body()).contains("\"totalElements\":0");

        HttpResponse<String> literalUnderscore = send("GET", "/api/v1/shops?q=_", null, null);
        assertThat(literalUnderscore.statusCode()).isEqualTo(200);
        assertThat(literalUnderscore.body()).contains(shop.shopId.toString()).doesNotContain(hiddenShop.shopId.toString());

        // Length limit > 100 chars -> 400 VALIDATION_ERROR
        String tooLong = "a".repeat(101);
        HttpResponse<String> overLimit = send("GET", "/api/v1/shops?q=" + tooLong, null, null);
        assertThat(overLimit.statusCode()).isEqualTo(400);
        assertThat(overLimit.body()).contains("VALIDATION_ERROR");
    }

    @Test
    void bookingResponsesIncludeShopAndServiceNames() throws Exception {
        String admin = createAdminToken();
        ShopFixture shopA = createApprovedShop(admin, 2, true);
        ShopFixture shopB = createApprovedShop(admin, 2, true);
        String customer = registerAndToken("NamesCust", "CUSTOMER");

        String shopAName = jdbcTemplate.queryForObject("SELECT name FROM shops WHERE id = ?", String.class, shopA.shopId);
        String shopBName = jdbcTemplate.queryForObject("SELECT name FROM shops WHERE id = ?", String.class, shopB.shopId);

        HttpResponse<String> createdA = send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"HATCHBACK","vehicleNumber":"MH12NM0001","slotStart":"%s"}
                """.formatted(shopA.shopId, shopA.normalServiceId, tomorrowSlotIst(10, 0)), customer);
        assertThat(createdA.statusCode()).isEqualTo(201);
        assertThat(createdA.body())
                .contains("\"shopName\":\"" + shopAName + "\"")
                .contains("\"shopPhone\":\"9876543210\"")
                .contains("\"serviceName\":\"Normal Car\"");
        UUID bookingAId = UUID.fromString(extractString(createdA.body(), "id"));

        HttpResponse<String> createdB = send("POST", "/api/v1/bookings", """
                {"shopId":"%s","serviceId":"%s","vehicleType":"BIKE","vehicleNumber":"MH12NM0002","slotStart":"%s"}
                """.formatted(shopB.shopId, shopB.bikeServiceId, tomorrowSlotIst(11, 0)), customer);
        assertThat(createdB.statusCode()).isEqualTo(201);

        HttpResponse<String> mine = send("GET", "/api/v1/bookings/mine?scope=active", null, customer);
        assertThat(mine.statusCode()).isEqualTo(200);
        assertThat(mine.body())
                .contains("\"shopName\":\"" + shopAName + "\"")
                .contains("\"shopName\":\"" + shopBName + "\"")
                .contains("\"serviceName\":\"Normal Car\"")
                .contains("\"serviceName\":\"Bike Wash\"");

        HttpResponse<String> detail = send("GET", "/api/v1/bookings/" + bookingAId, null, customer);
        assertThat(detail.statusCode()).isEqualTo(200);
        assertThat(detail.body())
                .contains("\"shopName\":\"" + shopAName + "\"")
                .contains("\"shopPhone\":\"9876543210\"")
                .contains("\"serviceName\":\"Normal Car\"");

        HttpResponse<String> queue = send("GET", "/api/v1/shops/" + shopA.shopId + "/queue", null, shopA.staffToken);
        assertThat(queue.statusCode()).isEqualTo(200);
        assertThat(queue.body())
                .contains("\"shopName\":\"" + shopAName + "\"")
                .contains("\"serviceName\":\"Normal Car\"");
    }

    private HttpResponse<String> send(String method, String path, String body, String bearerToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json");
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body);
        builder.method(method, publisher);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static <T> List<T> runConcurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return task.call();
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(15, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private static String extractString(String json, String field) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        assertThat(m.find()).as("Expected field %s in %s", field, json).isTrue();
        return m.group(1);
    }

    @TestConfiguration
    static class FakeMediaConfig {
        @Bean
        @Primary
        FakeMediaStorage fakeMediaStorage() {
            return new FakeMediaStorage();
        }
    }

    static class FakeMediaStorage implements MediaStorage {
        private final Map<String, FileDetails> files = new ConcurrentHashMap<>();

        String putFile(String filePath, String mimeType, long sizeBytes, boolean isPrivate) {
            String fileId = "ik_" + UUID.randomUUID().toString().replace("-", "");
            files.put(fileId, new FileDetails(fileId, filePath,
                    "https://ik.imagekit.io/test" + filePath, mimeType, sizeBytes, isPrivate));
            return fileId;
        }

        void clear() {
            files.clear();
        }

        @Override
        public UploadAuthPayload createUploadAuth(String folder, String fileName, boolean isPrivateFile, String checks) {
            return new UploadAuthPayload("https://upload.imagekit.io/api/v2/files/upload", "fake-jwt",
                    "pub", "https://ik.imagekit.io/test", folder, fileName, isPrivateFile, checks,
                    Instant.now().plusSeconds(600).getEpochSecond());
        }

        @Override
        public Optional<FileDetails> getFileDetails(String fileId) {
            return Optional.ofNullable(files.get(fileId));
        }

        @Override
        public void deleteFile(String fileId) {
            files.remove(fileId);
        }

        @Override
        public SignedUrl createSignedUrl(String filePath, long ttlSeconds) {
            return new SignedUrl("https://ik.imagekit.io/test" + filePath + "?ik-t=1&ik-s=fake", ttlSeconds);
        }
    }
}
