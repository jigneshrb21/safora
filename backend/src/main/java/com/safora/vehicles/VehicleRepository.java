package com.safora.vehicles;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface VehicleRepository extends JpaRepository<Vehicle, UUID> {
    List<Vehicle> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);
    boolean existsByCustomerIdAndNumber(UUID customerId, String number);
    boolean existsByCustomerIdAndNumberAndIdNot(UUID customerId, String number, UUID id);
}
