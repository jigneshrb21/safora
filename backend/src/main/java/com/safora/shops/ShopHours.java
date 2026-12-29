package com.safora.shops;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "shop_hours")
public class ShopHours {

    @Id
    private UUID id;

    @Column(name = "shop_id", nullable = false)
    private UUID shopId;

    @Column(name = "weekday", nullable = false)
    private short weekday;

    @Column(name = "opens_at")
    private LocalTime opensAt;

    @Column(name = "closes_at")
    private LocalTime closesAt;

    @Column(name = "closed", nullable = false)
    private boolean closed;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ShopHours() {
    }

    public ShopHours(UUID shopId, short weekday, LocalTime opensAt, LocalTime closesAt, boolean closed, Instant now) {
        this.id = UUID.randomUUID();
        this.shopId = shopId;
        this.weekday = weekday;
        this.opensAt = opensAt;
        this.closesAt = closesAt;
        this.closed = closed;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShopId() { return shopId; }
    public short getWeekday() { return weekday; }
    public LocalTime getOpensAt() { return opensAt; }
    public LocalTime getClosesAt() { return closesAt; }
    public boolean isClosed() { return closed; }
}
