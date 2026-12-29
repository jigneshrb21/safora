package com.safora.admin;

import com.safora.config.AuthUserPrincipal;
import com.safora.media.MediaDtos;
import com.safora.media.MediaService;
import com.safora.shops.ShopStatus;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/shops")
@PreAuthorize("hasRole('ADMIN')")
public class AdminShopController {

    private final AdminShopService adminShopService;
    private final MediaService mediaService;

    public AdminShopController(AdminShopService adminShopService, MediaService mediaService) {
        this.adminShopService = adminShopService;
        this.mediaService = mediaService;
    }

    @GetMapping
    public ResponseEntity<AdminShopDtos.PagedAdminShopsResponse> list(
            @RequestParam(required = false) ShopStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminShopService.listShops(status, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminShopDtos.AdminShopDetailResponse> detail(@PathVariable UUID id) {
        return ResponseEntity.ok(adminShopService.getShopDetail(id));
    }

    @GetMapping("/{id}/documents/{docId}/url")
    public ResponseEntity<MediaDtos.SignedUrlResponse> documentUrl(@PathVariable UUID id, @PathVariable UUID docId) {
        return ResponseEntity.ok(mediaService.createAdminDocumentSignedUrl(id, docId));
    }

    @PostMapping("/{id}/decision")
    public ResponseEntity<AdminShopDtos.DecisionResponse> decide(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody AdminShopDtos.DecisionRequest request) {
        return ResponseEntity.ok(adminShopService.decide(principal.userId(), id, request));
    }
}
