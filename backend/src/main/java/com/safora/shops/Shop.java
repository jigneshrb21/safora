package com.safora.shops;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shops")
public class Shop {

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "phone", nullable = false)
    private String phone;

    @Column(name = "address", nullable = false)
    private String address;

    @Column(name = "city", nullable = false)
    private String city;

    @Column(name = "pin_code", nullable = false)
    private String pinCode;

    @Column(name = "latitude", nullable = false)
    private double latitude;

    @Column(name = "longitude", nullable = false)
    private double longitude;

    @Column(name = "bays", nullable = false)
    private int bays;

    @Enumerated(EnumType.STRING)
    @Column(name = "shop_type", nullable = false)
    private ShopType shopType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ShopStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "open_state", nullable = false)
    private ShopOpenState openState;

    @Column(name = "gstin")
    private String gstin;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Shop() {
    }

    public Shop(UUID ownerId, String name, String phone, String address, String city, String pinCode,
                double latitude, double longitude, int bays, ShopType shopType, String gstin, Instant now) {
        this.id = UUID.randomUUID();
        this.ownerId = ownerId;
        this.name = name;
        this.phone = phone;
        this.address = address;
        this.city = city;
        this.pinCode = pinCode;
        this.latitude = latitude;
        this.longitude = longitude;
        this.bays = bays;
        this.shopType = shopType;
        this.status = ShopStatus.PENDING;
        this.openState = ShopOpenState.OPEN;
        this.gstin = gstin;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateDetails(String name, String phone, String address, String city, String pinCode,
                              double latitude, double longitude, int bays, ShopType shopType,
                              ShopOpenState openState, String gstin, Instant now) {
        this.name = name;
        this.phone = phone;
        this.address = address;
        this.city = city;
        this.pinCode = pinCode;
        this.latitude = latitude;
        this.longitude = longitude;
        this.bays = bays;
        this.shopType = shopType;
        if (openState != null) {
            this.openState = openState;
        }
        this.gstin = gstin;
        this.updatedAt = now;
    }

    public void updateStatus(ShopStatus status, Instant now) {
        this.status = status;
        this.updatedAt = now;
    }

    public void updateOpenState(ShopOpenState openState, Instant now) {
        this.openState = openState;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public String getName() { return name; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public String getCity() { return city; }
    public String getPinCode() { return pinCode; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public int getBays() { return bays; }
    public ShopType getShopType() { return shopType; }
    public ShopStatus getStatus() { return status; }
    public ShopOpenState getOpenState() { return openState; }
    public String getGstin() { return gstin; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
