package com.safora.shops;

import com.safora.auth.StaffAccountService;
import com.safora.common.ApiException;
import com.safora.users.User;
import com.safora.users.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ShopStaffService {

    private final ShopRepository shopRepository;
    private final ShopStaffRepository shopStaffRepository;
    private final UserRepository userRepository;
    private final StaffAccountService staffAccountService;

    public ShopStaffService(ShopRepository shopRepository,
                            ShopStaffRepository shopStaffRepository,
                            UserRepository userRepository,
                            StaffAccountService staffAccountService) {
        this.shopRepository = shopRepository;
        this.shopStaffRepository = shopStaffRepository;
        this.userRepository = userRepository;
        this.staffAccountService = staffAccountService;
    }

    @Transactional(readOnly = true)
    public ShopDtos.StaffListResponse listStaff(UUID ownerId, UUID shopId) {
        requireOwnedShop(shopId, ownerId);
        List<ShopDtos.StaffMemberResponse> items = shopStaffRepository.findByShopIdOrderByCreatedAtAsc(shopId).stream()
                .map(link -> {
                    User u = userRepository.findById(link.getUserId()).orElse(null);
                    if (u == null) {
                        return null;
                    }
                    return toResponse(u, link.isActive());
                })
                .filter(java.util.Objects::nonNull)
                .toList();
        return new ShopDtos.StaffListResponse(items);
    }

    @Transactional
    public ShopDtos.StaffMemberResponse addStaff(UUID ownerId, UUID shopId, ShopDtos.CreateStaffRequest request,
                                                 String ipAddress) {
        requireOwnedShop(shopId, ownerId);
        User staff = staffAccountService.createStaffAccount(
                ownerId, shopId, request.name(), request.phone(), request.email(),
                request.temporaryPassword(), ipAddress
        );
        shopStaffRepository.save(new ShopStaff(shopId, staff.getId(), Instant.now()));
        return toResponse(staff, true);
    }

    @Transactional
    public ShopDtos.StaffMemberResponse updateStaff(UUID ownerId, UUID shopId, UUID staffUserId,
                                                    ShopDtos.UpdateStaffRequest request, String ipAddress) {
        requireOwnedShop(shopId, ownerId);
        ShopStaff link = shopStaffRepository.findByShopIdAndUserId(shopId, staffUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Staff member not found."));

        Instant now = Instant.now();
        if (request.active() != null) {
            if (request.active()) {
                shopStaffRepository.findByUserIdAndActiveTrue(staffUserId)
                        .filter(existing -> !existing.getShopId().equals(shopId))
                        .ifPresent(existing -> {
                            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT",
                                    "Staff user is already active at another shop.");
                        });
                link.setActive(true, now);
                staffAccountService.reactivateStaff(ownerId, staffUserId, shopId, ipAddress);
            } else {
                link.setActive(false, now);
                staffAccountService.deactivateStaff(ownerId, staffUserId, shopId, ipAddress);
            }
            shopStaffRepository.save(link);
        }

        if (request.temporaryPassword() != null && !request.temporaryPassword().isBlank()) {
            staffAccountService.resetTemporaryPassword(ownerId, staffUserId, shopId,
                    request.temporaryPassword(), ipAddress);
        }

        User updated = userRepository.findById(staffUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Staff member not found."));
        return toResponse(updated, link.isActive());
    }

    @Transactional
    public void removeStaff(UUID ownerId, UUID shopId, UUID staffUserId, String ipAddress) {
        requireOwnedShop(shopId, ownerId);
        ShopStaff link = shopStaffRepository.findByShopIdAndUserId(shopId, staffUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Staff member not found."));
        link.setActive(false, Instant.now());
        shopStaffRepository.save(link);
        staffAccountService.deactivateStaff(ownerId, staffUserId, shopId, ipAddress);
    }

    private Shop requireOwnedShop(UUID shopId, UUID ownerId) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        return shop;
    }

    private static ShopDtos.StaffMemberResponse toResponse(User u, boolean active) {
        return new ShopDtos.StaffMemberResponse(
                u.getId(), u.getName(), u.getPhone(), u.getEmail(),
                active, u.isMustChangePassword(), u.getCreatedAt()
        );
    }
}
