package com.safora.services;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ServicePriceRepository extends JpaRepository<ServicePrice, UUID> {
    List<ServicePrice> findByServiceId(UUID serviceId);
    List<ServicePrice> findByServiceIdIn(Collection<UUID> serviceIds);
    void deleteByServiceId(UUID serviceId);
}
