package com.safora.shops;

import com.safora.config.AuthUserPrincipal;
import com.safora.config.ClientIpResolver;
import com.safora.services.VehicleType;
import com.safora.users.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops")
public class ShopController {

    private final ShopService shopService;
    private final ClientIpResolver clientIpResolver;

    public ShopController(ShopService shopService, ClientIpResolver clientIpResolver) {
        this.shopService = shopService;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping
    public ResponseEntity<ShopDtos.PagedShopsResponse> listApproved(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) String pinCode,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) VehicleType vehicle,
            @RequestParam(defaultValue = "nearest") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(shopService.listApprovedShops(lat, lng, pinCode, q, vehicle, sort, page, size));
    }

    @GetMapping("/mine")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<ShopDtos.OwnerShopListResponse> mine(@AuthenticationPrincipal AuthUserPrincipal principal) {
        return ResponseEntity.ok(shopService.listMyShops(principal.userId(), principal.role() == UserRole.OWNER));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ShopDtos.ShopDetailResponse> getApproved(@PathVariable UUID id) {
        return ResponseEntity.ok(shopService.getApprovedShopDetail(id));
    }

    @GetMapping("/{id}/manage")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ShopDtos.ShopManageResponse> getManage(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(shopService.getOwnerShopManage(principal.userId(), id));
    }

    @PatchMapping("/{id}/open-state")
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ResponseEntity<ShopDtos.ShopOpenStateResponse> updateOpenState(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody ShopDtos.UpdateOpenStateRequest request) {
        return ResponseEntity.ok(shopService.updateOpenState(
                principal.userId(), principal.role(), id, request.openState()));
    }

    @PostMapping
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ShopDtos.OwnerShopSummaryResponse> create(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody ShopDtos.CreateShopRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(shopService.createShop(principal.userId(), request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ShopDtos.OwnerShopSummaryResponse> update(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody ShopDtos.UpdateShopRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(shopService.updateShop(principal.userId(), id, request,
                clientIpResolver.resolve(httpRequest)));
    }

    @PostMapping("/{id}/resubmit")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ShopDtos.ShopStatusResponse> resubmit(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(shopService.resubmitShop(principal.userId(), id));
    }
}
