package com.safora.services;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ServiceRepository extends JpaRepository<ServiceEntity, UUID> {
    List<ServiceEntity> findByShopIdOrderByCreatedAtAsc(UUID shopId);
    List<ServiceEntity> findByShopIdAndActiveTrueOrderByCreatedAtAsc(UUID shopId);
    Optional<ServiceEntity> findByIdAndShopId(UUID id, UUID shopId);
    boolean existsByShopIdAndTypeAndActiveTrue(UUID shopId, ServiceType type);
}
