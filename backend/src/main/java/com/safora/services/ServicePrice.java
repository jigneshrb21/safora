package com.safora.services;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "service_prices")
public class ServicePrice {

    @Id
    private UUID id;

    @Column(name = "service_id", nullable = false)
    private UUID serviceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "vehicle_type", nullable = false)
    private VehicleType vehicleType;

    @Column(name = "price_paise", nullable = false)
    private int pricePaise;

    @Column(name = "duration_min", nullable = false)
    private int durationMin;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ServicePrice() {
    }

    public ServicePrice(UUID serviceId, VehicleType vehicleType, int pricePaise, int durationMin, Instant now) {
        this.id = UUID.randomUUID();
        this.serviceId = serviceId;
        this.vehicleType = vehicleType;
        this.pricePaise = pricePaise;
        this.durationMin = durationMin;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getServiceId() { return serviceId; }
    public VehicleType getVehicleType() { return vehicleType; }
    public int getPricePaise() { return pricePaise; }
    public int getDurationMin() { return durationMin; }
}
