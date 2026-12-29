package com.safora.shops;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ShopHoursRepository extends JpaRepository<ShopHours, UUID> {
    List<ShopHours> findByShopIdOrderByWeekdayAsc(UUID shopId);
    void deleteByShopId(UUID shopId);
}
