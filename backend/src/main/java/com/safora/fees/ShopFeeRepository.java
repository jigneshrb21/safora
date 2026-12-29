package com.safora.fees;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface ShopFeeRepository extends JpaRepository<ShopFee, UUID> {

    List<ShopFee> findByShopIdOrderByValidToDescCreatedAtDesc(UUID shopId);

    Page<ShopFee> findByShopIdOrderByValidToDescCreatedAtDesc(UUID shopId, Pageable pageable);

    @Query("SELECT DISTINCT f.shopId FROM ShopFee f " +
            "WHERE f.shopId IN :shopIds AND f.validFrom <= :now AND f.validTo > :now")
    Set<UUID> findShopIdsWithActiveFee(@Param("shopIds") Collection<UUID> shopIds, @Param("now") Instant now);

    @Query("SELECT f FROM ShopFee f WHERE f.shopId = :shopId AND f.validFrom <= :now AND f.validTo > :now " +
            "ORDER BY f.validTo DESC")
    List<ShopFee> findActiveFees(@Param("shopId") UUID shopId, @Param("now") Instant now);

    default boolean hasActiveFee(UUID shopId, Instant now) {
        return !findActiveFees(shopId, now).isEmpty();
    }

    default Optional<Instant> currentValidTo(UUID shopId, Instant now) {
        return findActiveFees(shopId, now).stream().map(ShopFee::getValidTo).findFirst();
    }
}
