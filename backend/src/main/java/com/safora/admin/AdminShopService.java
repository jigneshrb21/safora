package com.safora.admin;

import com.safora.common.ApiException;
import com.safora.fees.ShopFeeRepository;
import com.safora.media.MediaDtos;
import com.safora.media.ShopDocumentRepository;
import com.safora.media.ShopPhotoRepository;
import com.safora.services.CatalogService;
import com.safora.shops.Shop;
import com.safora.shops.ShopDtos;
import com.safora.shops.ShopHoursRepository;
import com.safora.shops.ShopRepository;
import com.safora.shops.ShopService;
import com.safora.shops.ShopStatus;
import com.safora.users.User;
import com.safora.users.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class AdminShopService {

    private final ShopRepository shopRepository;
    private final ShopHoursRepository shopHoursRepository;
    private final ShopPhotoRepository shopPhotoRepository;
    private final ShopDocumentRepository shopDocumentRepository;
    private final ApprovalRepository approvalRepository;
    private final ShopFeeRepository shopFeeRepository;
    private final UserRepository userRepository;
    private final CatalogService catalogService;
    private final ShopService shopService;

    public AdminShopService(ShopRepository shopRepository,
                            ShopHoursRepository shopHoursRepository,
                            ShopPhotoRepository shopPhotoRepository,
                            ShopDocumentRepository shopDocumentRepository,
                            ApprovalRepository approvalRepository,
                            ShopFeeRepository shopFeeRepository,
                            UserRepository userRepository,
                            CatalogService catalogService,
                            ShopService shopService) {
        this.shopRepository = shopRepository;
        this.shopHoursRepository = shopHoursRepository;
        this.shopPhotoRepository = shopPhotoRepository;
        this.shopDocumentRepository = shopDocumentRepository;
        this.approvalRepository = approvalRepository;
        this.shopFeeRepository = shopFeeRepository;
        this.userRepository = userRepository;
        this.catalogService = catalogService;
        this.shopService = shopService;
    }

    @Transactional(readOnly = true)
    public AdminShopDtos.PagedAdminShopsResponse listShops(ShopStatus status, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        PageRequest pageable = PageRequest.of(safePage, safeSize);

        Page<Shop> result = (status != null)
                ? shopRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
                : shopRepository.findAll(pageable);

        Instant now = Instant.now();
        List<UUID> ids = result.getContent().stream().map(Shop::getId).toList();
        Set<UUID> activeFees = ids.isEmpty() ? Set.of() : shopFeeRepository.findShopIdsWithActiveFee(ids, now);

        List<AdminShopDtos.AdminShopSummaryResponse> items = result.getContent().stream()
                .map(s -> new AdminShopDtos.AdminShopSummaryResponse(
                        s.getId(), s.getName(), s.getPhone(), s.getCity(), s.getPinCode(),
                        s.getShopType(), s.getStatus(), s.getOpenState(),
                        activeFees.contains(s.getId()), s.getCreatedAt()
                ))
                .toList();

        return new AdminShopDtos.PagedAdminShopsResponse(
                items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public AdminShopDtos.AdminShopDetailResponse getShopDetail(UUID shopId) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        User owner = userRepository.findById(shop.getOwnerId()).orElse(null);
        AdminShopDtos.OwnerContact ownerContact = owner == null ? null
                : new AdminShopDtos.OwnerContact(owner.getId(), owner.getName(), owner.getPhone(), owner.getEmail());

        Instant now = Instant.now();
        Instant validTo = shopFeeRepository.currentValidTo(shopId, now).orElse(null);

        return new AdminShopDtos.AdminShopDetailResponse(
                shop.getId(), shop.getName(), shop.getPhone(), shop.getAddress(), shop.getCity(),
                shop.getPinCode(), shop.getLatitude(), shop.getLongitude(), shop.getBays(),
                shop.getShopType(), shop.getStatus(), shop.getOpenState(), shop.getGstin(),
                ownerContact, validTo != null, validTo,
                shopHoursRepository.findByShopIdOrderByWeekdayAsc(shopId).stream()
                        .map(ShopDtos.ShopHourResponse::from).toList(),
                shopPhotoRepository.findByShopIdOrderBySortOrderAscCreatedAtAsc(shopId).stream()
                        .map(MediaDtos.PhotoResponse::from).toList(),
                shopDocumentRepository.findByShopIdOrderByCreatedAtAsc(shopId).stream()
                        .map(MediaDtos.DocumentMetadataResponse::from).toList(),
                catalogService.listActiveServicesForShop(shopId),
                approvalRepository.findByShopIdOrderByCreatedAtDesc(shopId).stream()
                        .map(AdminShopDtos.ApprovalResponse::from).toList()
        );
    }

    @Transactional
    public AdminShopDtos.DecisionResponse decide(UUID adminId, UUID shopId, AdminShopDtos.DecisionRequest request) {
        Shop shop = shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));

        ApprovalDecision decision = request.decision();
        String reason = request.reason() == null ? null : request.reason().trim();
        if ((decision == ApprovalDecision.REJECTED || decision == ApprovalDecision.SUSPENDED)
                && (reason == null || reason.isEmpty())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Reason is required when rejecting or suspending a shop.");
        }

        ShopStatus targetStatus = switch (decision) {
            case APPROVED -> {
                if (shop.getStatus() != ShopStatus.PENDING) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                            "Only PENDING shops can be approved.");
                }
                shopService.assertSubmissionComplete(shop);
                yield ShopStatus.APPROVED;
            }
            case REJECTED -> {
                if (shop.getStatus() != ShopStatus.PENDING) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                            "Only PENDING shops can be rejected.");
                }
                yield ShopStatus.REJECTED;
            }
            case SUSPENDED -> {
                if (shop.getStatus() != ShopStatus.APPROVED) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                            "Only APPROVED shops can be suspended.");
                }
                yield ShopStatus.SUSPENDED;
            }
            case REINSTATED -> {
                if (shop.getStatus() != ShopStatus.SUSPENDED) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION",
                            "Only SUSPENDED shops can be reinstated.");
                }
                shopService.assertSubmissionComplete(shop);
                yield ShopStatus.APPROVED;
            }
        };

        Instant now = Instant.now();
        shop.updateStatus(targetStatus, now);
        shopRepository.save(shop);

        Approval approval = new Approval(shopId, adminId, decision, reason == null || reason.isEmpty() ? null : reason, now);
        approvalRepository.save(approval);

        return new AdminShopDtos.DecisionResponse(shopId, targetStatus, AdminShopDtos.ApprovalResponse.from(approval));
    }
}
