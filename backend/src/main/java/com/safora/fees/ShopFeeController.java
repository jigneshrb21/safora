package com.safora.fees;

import com.safora.common.ApiException;
import com.safora.config.AuthUserPrincipal;
import com.safora.shops.Shop;
import com.safora.shops.ShopRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class ShopFeeController {

    private final ShopFeeRepository feeRepository;
    private final ShopRepository shopRepository;

    public ShopFeeController(ShopFeeRepository feeRepository, ShopRepository shopRepository) {
        this.feeRepository = feeRepository;
        this.shopRepository = shopRepository;
    }

    @PostMapping("/api/v1/admin/shops/{shopId}/fees")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<FeeResponse> recordFee(@AuthenticationPrincipal AuthUserPrincipal principal,
                                                 @PathVariable UUID shopId,
                                                 @Valid @RequestBody CreateFeeRequest request) {
        if (!shopRepository.existsById(shopId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found.");
        }
        if (!request.validTo().isAfter(request.validFrom())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "validTo must be after validFrom.");
        }
        ShopFee saved = feeRepository.save(new ShopFee(
                shopId, principal.userId(), request.amountPaise(), request.validFrom(), request.validTo(),
                trimOrNull(request.reference()), trimOrNull(request.note()), Instant.now()
        ));
        return ResponseEntity.status(HttpStatus.CREATED).body(FeeResponse.from(saved));
    }

    @GetMapping("/api/v1/admin/shops/{shopId}/fees")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PagedFeesResponse> listAdminFees(@PathVariable UUID shopId,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        if (!shopRepository.existsById(shopId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found.");
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Page<ShopFee> result = feeRepository.findByShopIdOrderByValidToDescCreatedAtDesc(
                shopId, PageRequest.of(safePage, safeSize));
        return ResponseEntity.ok(new PagedFeesResponse(
                result.getContent().stream().map(FeeResponse::from).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages()
        ));
    }

    @GetMapping("/api/v1/shops/{shopId}/fees")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<OwnerFeesResponse> listOwnerFees(@AuthenticationPrincipal AuthUserPrincipal principal,
                                                           @PathVariable UUID shopId) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(principal.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        Instant now = Instant.now();
        Instant currentValidTo = feeRepository.currentValidTo(shopId, now).orElse(null);
        List<FeeResponse> items = feeRepository.findByShopIdOrderByValidToDescCreatedAtDesc(shopId).stream()
                .map(FeeResponse::from).toList();
        return ResponseEntity.ok(new OwnerFeesResponse(currentValidTo != null, currentValidTo, items));
    }

    private static String trimOrNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record CreateFeeRequest(
            @Min(0) int amountPaise,
            @NotNull Instant validFrom,
            @NotNull Instant validTo,
            String reference,
            String note
    ) {
    }

    public record FeeResponse(
            UUID id,
            UUID shopId,
            UUID adminId,
            int amountPaise,
            Instant validFrom,
            Instant validTo,
            String reference,
            String note,
            Instant createdAt
    ) {
        static FeeResponse from(ShopFee f) {
            return new FeeResponse(f.getId(), f.getShopId(), f.getAdminId(), f.getAmountPaise(),
                    f.getValidFrom(), f.getValidTo(), f.getReference(), f.getNote(), f.getCreatedAt());
        }
    }

    public record PagedFeesResponse(List<FeeResponse> items, int page, int size, long totalElements, int totalPages) {
    }

    public record OwnerFeesResponse(boolean onlineBookingEnabled, Instant currentValidTo, List<FeeResponse> items) {
    }
}
