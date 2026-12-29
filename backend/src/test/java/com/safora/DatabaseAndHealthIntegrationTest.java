package com.safora;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestPropertySource(properties = {
        "safora.app-env=test",
        "safora.otp-provider=dummy",
        "safora.allowed-origin=https://app.safora.test",
        "safora.cookie-secure=true"
})
class DatabaseAndHealthIntegrationTest {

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
    private JdbcTemplate jdbcTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void flywayCreatesAllExpectedTablesAndOmitsUpdatedAtOnAppendOnlyTables() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables " +
                        "WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history' " +
                        "ORDER BY table_name",
                String.class
        );

        assertThat(tables).containsExactlyInAnyOrder(
                "approvals",
                "audit_log",
                "booking_events",
                "bookings",
                "device_tokens",
                "otp_challenges",
                "refresh_tokens",
                "service_prices",
                "services",
                "shop_daily_counters",
                "shop_documents",
                "shop_fees",
                "shop_hours",
                "shop_photos",
                "shop_staff",
                "shops",
                "user_mfa",
                "users",
                "vehicles"
        );

        Integer appendOnlyUpdatedAt = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.columns " +
                        "WHERE table_schema = 'public' " +
                        "AND table_name IN ('approvals', 'booking_events', 'audit_log') " +
                        "AND column_name = 'updated_at'",
                Integer.class
        );
        assertThat(appendOnlyUpdatedAt).isZero();

        List<String> indexes = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'",
                String.class
        );
        assertThat(indexes).contains(
                "uq_users_phone_active",
                "uq_users_email_active",
                "uq_shop_staff_user_one_active",
                "uq_shop_photos_front",
                "uq_bookings_token_daily",
                "uq_bookings_tracking_token",
                "uq_bookings_pending_qr_phone",
                "idx_bookings_capacity",
                "idx_audit_log_target_user",
                "idx_audit_log_action_created"
        );
    }

    @Test
    void schemaConstraintsEnforceDomainInvariants() {
        // ADMIN requires email
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO users (name, phone, email, password_hash, role) VALUES (?, ?, NULL, ?, 'ADMIN')",
                "Admin", "9000000001", "hash"
        )).isInstanceOf(DataIntegrityViolationException.class);

        // STAFF email is optional
        UUID staffId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, name, phone, email, password_hash, role) VALUES (?, ?, ?, NULL, ?, 'STAFF')",
                staffId, "Staff", "9000000002", "hash"
        );

        // audit_log allows ADMIN_PASSWORD_RESET and SHOP_REAPPROVAL_REQUIRED, rejects invalid action
        jdbcTemplate.update("INSERT INTO audit_log (action, target_user_id) VALUES ('ADMIN_PASSWORD_RESET', ?)", staffId);
        jdbcTemplate.update("INSERT INTO audit_log (action, target_user_id) VALUES ('SHOP_REAPPROVAL_REQUIRED', ?)", staffId);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO audit_log (action, target_user_id) VALUES ('INVALID_ACTION', ?)",
                staffId
        )).isInstanceOf(DataIntegrityViolationException.class);

        // Seed owner, shop, and service
        UUID ownerId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, name, phone, email, password_hash, role) VALUES (?, ?, ?, ?, ?, 'OWNER')",
                ownerId, "Owner", "9000000003", "owner@example.com", "hash"
        );

        UUID shop1Id = UUID.randomUUID();
        UUID shop2Id = UUID.randomUUID();
        for (UUID shopId : List.of(shop1Id, shop2Id)) {
            jdbcTemplate.update(
                    "INSERT INTO shops (id, owner_id, name, phone, address, city, pin_code, latitude, longitude, bays, shop_type) " +
                            "VALUES (?, ?, 'Test Wash', '9000000004', 'Addr', 'Pune', '411001', 18.5, 73.8, 2, 'BOTH')",
                    shopId, ownerId
            );
        }

        // One active shop per staff user
        jdbcTemplate.update(
                "INSERT INTO shop_staff (shop_id, user_id, active) VALUES (?, ?, true)",
                shop1Id, staffId
        );
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO shop_staff (shop_id, user_id, active) VALUES (?, ?, true)",
                shop2Id, staffId
        )).isInstanceOf(DataIntegrityViolationException.class);

        UUID serviceId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO services (id, shop_id, name, type) VALUES (?, ?, 'Bike Wash', 'BIKE_WASH')",
                serviceId, shop1Id
        );

        // QR_WALK_IN requires guest_phone and tracking_token_hash
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO bookings (shop_id, service_id, vehicle_type, vehicle_number, source, slot_start, slot_end, status, price_paise, duration_min, tracking_token_hash) " +
                        "VALUES (?, ?, 'BIKE', 'MH12AB1234', 'QR_WALK_IN', now(), now() + interval '15 min', 'REQUESTED', 8000, 15, 'hash1')",
                shop1Id, serviceId
        )).isInstanceOf(DataIntegrityViolationException.class);

        // One pending QR request per phone per shop
        jdbcTemplate.update(
                "INSERT INTO bookings (shop_id, guest_phone, service_id, vehicle_type, vehicle_number, source, slot_start, slot_end, status, price_paise, duration_min, tracking_token_hash) " +
                        "VALUES (?, '9111111111', ?, 'BIKE', 'MH12AB1234', 'QR_WALK_IN', now(), now() + interval '15 min', 'REQUESTED', 8000, 15, 'qr-hash-1')",
                shop1Id, serviceId
        );
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO bookings (shop_id, guest_phone, service_id, vehicle_type, vehicle_number, source, slot_start, slot_end, status, price_paise, duration_min, tracking_token_hash) " +
                        "VALUES (?, '9111111111', ?, 'BIKE', 'MH12AB9999', 'QR_WALK_IN', now(), now() + interval '15 min', 'REQUESTED', 8000, 15, 'qr-hash-2')",
                shop1Id, serviceId
        )).isInstanceOf(DataIntegrityViolationException.class);

        // STAFF_WALK_IN cannot have start_code_encrypted
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO bookings (shop_id, service_id, vehicle_type, vehicle_number, source, slot_start, slot_end, status, price_paise, duration_min, start_code_encrypted) " +
                        "VALUES (?, ?, 'BIKE', 'MH12AB5555', 'STAFF_WALK_IN', now(), now() + interval '15 min', 'WAITING', 8000, 15, 'enc-code')",
                shop1Id, serviceId
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void livenessAndHealthEndpointsReturnOkAndOtherRoutesAreDenied() throws Exception {
        HttpResponse<String> live = get("/api/v1/health/live");
        assertThat(live.statusCode()).isEqualTo(200);
        assertThat(live.body()).contains("\"status\":\"UP\"").doesNotContain("\"database\"");

        HttpResponse<String> health = get("/api/v1/health");
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"").contains("\"database\":\"UP\"");

        // Public approved shop list is permitted in Phase 4
        HttpResponse<String> publicShops = get("/api/v1/shops");
        assertThat(publicShops.statusCode()).isEqualTo(200);
        assertThat(publicShops.body()).contains("\"items\"");

        for (String deniedPath : List.of("/api/v1/admin/shops", "/api/v1/bookings")) {
            HttpResponse<String> denied = get(deniedPath);
            assertThat(denied.statusCode()).isIn(401, 403);
            assertThat(denied.body()).contains("\"code\"").contains("\"message\"").contains("\"fields\"");
        }
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
