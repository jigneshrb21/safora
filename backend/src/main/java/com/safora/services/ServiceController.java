package com.safora.services;

import com.safora.config.AuthUserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops/{shopId}/services")
@PreAuthorize("hasRole('OWNER')")
public class ServiceController {

    private final CatalogService catalogService;

    public ServiceController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @PostMapping
    public ResponseEntity<ServiceDtos.ServiceResponse> create(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @Valid @RequestBody ServiceDtos.CreateServiceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(catalogService.createService(principal.userId(), shopId, request));
    }

    @PutMapping("/{serviceId}")
    public ResponseEntity<ServiceDtos.ServiceResponse> update(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @PathVariable UUID serviceId,
            @Valid @RequestBody ServiceDtos.UpdateServiceRequest request) {
        return ResponseEntity.ok(catalogService.updateService(principal.userId(), shopId, serviceId, request));
    }

    @DeleteMapping("/{serviceId}")
    public ResponseEntity<Void> deactivate(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @PathVariable UUID serviceId) {
        catalogService.deactivateService(principal.userId(), shopId, serviceId);
        return ResponseEntity.noContent().build();
    }
}
