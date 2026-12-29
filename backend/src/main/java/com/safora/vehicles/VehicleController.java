package com.safora.vehicles;

import com.safora.common.ApiException;
import com.safora.services.VehicleType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.safora.config.AuthUserPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/vehicles")
@PreAuthorize("hasRole('CUSTOMER')")
public class VehicleController {

    private final VehicleRepository vehicleRepository;

    public VehicleController(VehicleRepository vehicleRepository) {
        this.vehicleRepository = vehicleRepository;
    }

    @GetMapping
    public ResponseEntity<VehicleListResponse> list(@AuthenticationPrincipal AuthUserPrincipal principal) {
        List<VehicleResponse> items = vehicleRepository.findByCustomerIdOrderByCreatedAtDesc(principal.userId())
                .stream().map(VehicleResponse::from).toList();
        return ResponseEntity.ok(new VehicleListResponse(items));
    }

    @PostMapping
    public ResponseEntity<VehicleResponse> create(@AuthenticationPrincipal AuthUserPrincipal principal,
                                                  @Valid @RequestBody VehicleRequest request) {
        String normalized = normalizeNumber(request.number());
        if (vehicleRepository.existsByCustomerIdAndNumber(principal.userId(), normalized)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "Vehicle number is already saved.");
        }
        Vehicle saved = vehicleRepository.save(
                new Vehicle(principal.userId(), request.vehicleType(), normalized, Instant.now()));
        return ResponseEntity.status(HttpStatus.CREATED).body(VehicleResponse.from(saved));
    }

    @PutMapping("/{id}")
    public ResponseEntity<VehicleResponse> update(@AuthenticationPrincipal AuthUserPrincipal principal,
                                                  @PathVariable UUID id,
                                                  @Valid @RequestBody VehicleRequest request) {
        Vehicle vehicle = vehicleRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Vehicle not found."));
        if (!vehicle.getCustomerId().equals(principal.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this vehicle.");
        }
        String normalized = normalizeNumber(request.number());
        if (vehicleRepository.existsByCustomerIdAndNumberAndIdNot(principal.userId(), normalized, id)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "Vehicle number is already saved.");
        }
        vehicle.update(request.vehicleType(), normalized, Instant.now());
        return ResponseEntity.ok(VehicleResponse.from(vehicleRepository.save(vehicle)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUserPrincipal principal, @PathVariable UUID id) {
        Vehicle vehicle = vehicleRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Vehicle not found."));
        if (!vehicle.getCustomerId().equals(principal.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this vehicle.");
        }
        vehicleRepository.delete(vehicle);
        return ResponseEntity.noContent().build();
    }

    private static String normalizeNumber(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Vehicle number is required.");
        }
        return normalized;
    }

    public record VehicleRequest(
            @NotNull VehicleType vehicleType,
            @NotBlank @Size(max = 20) String number
    ) {
    }

    public record VehicleResponse(UUID id, VehicleType vehicleType, String number) {
        static VehicleResponse from(Vehicle v) {
            return new VehicleResponse(v.getId(), v.getVehicleType(), v.getNumber());
        }
    }

    public record VehicleListResponse(List<VehicleResponse> items) {
    }
}
