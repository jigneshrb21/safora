package com.safora.services;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public final class ServiceDtos {

    private ServiceDtos() {
    }

    public record PriceInput(
            @NotNull VehicleType vehicleType,
            @Min(0) int pricePaise,
            @Min(1) int durationMin
    ) {
    }

    public record CreateServiceRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull ServiceType type,
            @Size(max = 500) String description,
            @NotEmpty @Valid List<PriceInput> prices
    ) {
    }

    public record UpdateServiceRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            Boolean active,
            @NotEmpty @Valid List<PriceInput> prices
    ) {
    }

    public record PriceResponse(UUID id, VehicleType vehicleType, int pricePaise, int durationMin) {
        public static PriceResponse from(ServicePrice price) {
            return new PriceResponse(price.getId(), price.getVehicleType(), price.getPricePaise(), price.getDurationMin());
        }
    }

    public record ServiceResponse(
            UUID id,
            String name,
            ServiceType type,
            String description,
            boolean active,
            List<PriceResponse> prices
    ) {
    }
}
