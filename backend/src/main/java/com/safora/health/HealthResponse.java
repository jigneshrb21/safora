package com.safora.health;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthResponse(String status, String database, Instant timestamp) {
}
