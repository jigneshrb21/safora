package com.safora.health;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private static final int DB_QUERY_TIMEOUT_SECONDS = 2;

    private final DataSource dataSource;

    public HealthController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @GetMapping("/live")
    public ResponseEntity<HealthResponse> live() {
        return ResponseEntity.ok(new HealthResponse("UP", null, Instant.now()));
    }

    @GetMapping
    public ResponseEntity<HealthResponse> health() {
        if (isDatabaseUp()) {
            return ResponseEntity.ok(new HealthResponse("UP", "UP", Instant.now()));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new HealthResponse("DOWN", "DOWN", Instant.now()));
    }

    private boolean isDatabaseUp() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(DB_QUERY_TIMEOUT_SECONDS);
            return statement.execute("SELECT 1");
        } catch (Exception ex) {
            return false;
        }
    }
}
