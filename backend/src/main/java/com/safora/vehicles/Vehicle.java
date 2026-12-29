package com.safora.vehicles;

import com.safora.services.VehicleType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "vehicles")
public class Vehicle {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "vehicle_type", nullable = false)
    private VehicleType vehicleType;

    @Column(name = "number", nullable = false)
    private String number;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Vehicle() {
    }

    public Vehicle(UUID customerId, VehicleType vehicleType, String number, Instant now) {
        this.id = UUID.randomUUID();
        this.customerId = customerId;
        this.vehicleType = vehicleType;
        this.number = number;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(VehicleType vehicleType, String number, Instant now) {
        this.vehicleType = vehicleType;
        this.number = number;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public VehicleType getVehicleType() { return vehicleType; }
    public String getNumber() { return number; }
}
