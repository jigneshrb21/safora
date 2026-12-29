package com.safora.health;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import javax.sql.DataSource;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HealthControllerTest {

    @Test
    void liveEndpointDoesNotQueryDatabase() {
        DataSource dataSource = mock(DataSource.class);
        HealthController controller = new HealthController(dataSource);

        ResponseEntity<HealthResponse> response = controller.live();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo("UP");
        assertThat(response.getBody().database()).isNull();
        assertThat(response.getBody().timestamp()).isNotNull();
        verifyNoInteractions(dataSource);
    }

    @Test
    void healthEndpointReturns503WhenDatabaseFails() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("Connection refused"));
        HealthController controller = new HealthController(dataSource);

        ResponseEntity<HealthResponse> response = controller.health();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo("DOWN");
        assertThat(response.getBody().database()).isEqualTo("DOWN");
        assertThat(response.getBody().timestamp()).isNotNull();
    }
}
