package com.safora.shops;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShopStaffRepository extends JpaRepository<ShopStaff, UUID> {
    List<ShopStaff> findByShopIdOrderByCreatedAtAsc(UUID shopId);
    Optional<ShopStaff> findByShopIdAndUserId(UUID shopId, UUID userId);
    Optional<ShopStaff> findByUserIdAndActiveTrue(UUID userId);
}
