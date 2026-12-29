package com.safora.shops;

import com.safora.config.AuthUserPrincipal;
import com.safora.config.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops/{shopId}/staff")
@PreAuthorize("hasRole('OWNER')")
public class ShopStaffController {

    private final ShopStaffService shopStaffService;
    private final ClientIpResolver clientIpResolver;

    public ShopStaffController(ShopStaffService shopStaffService, ClientIpResolver clientIpResolver) {
        this.shopStaffService = shopStaffService;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping
    public ResponseEntity<ShopDtos.StaffListResponse> list(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId) {
        return ResponseEntity.ok(shopStaffService.listStaff(principal.userId(), shopId));
    }

    @PostMapping
    public ResponseEntity<ShopDtos.StaffMemberResponse> add(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @Valid @RequestBody ShopDtos.CreateStaffRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(shopStaffService.addStaff(principal.userId(), shopId, request,
                        clientIpResolver.resolve(httpRequest)));
    }

    @PatchMapping("/{userId}")
    public ResponseEntity<ShopDtos.StaffMemberResponse> update(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @PathVariable UUID userId,
            @Valid @RequestBody ShopDtos.UpdateStaffRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(shopStaffService.updateStaff(principal.userId(), shopId, userId, request,
                clientIpResolver.resolve(httpRequest)));
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> remove(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @PathVariable UUID userId,
            HttpServletRequest httpRequest) {
        shopStaffService.removeStaff(principal.userId(), shopId, userId, clientIpResolver.resolve(httpRequest));
        return ResponseEntity.noContent().build();
    }
}
