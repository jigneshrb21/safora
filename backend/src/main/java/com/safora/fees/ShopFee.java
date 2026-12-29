package com.safora.fees;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shop_fees")
public class ShopFee {

    @Id
    private UUID id;

    @Column(name = "shop_id", nullable = false)
    private UUID shopId;

    @Column(name = "admin_id", nullable = false)
    private UUID adminId;

    @Column(name = "amount_paise", nullable = false)
    private int amountPaise;

    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;

    @Column(name = "valid_to", nullable = false)
    private Instant validTo;

    @Column(name = "reference")
    private String reference;

    @Column(name = "note")
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ShopFee() {
    }

    public ShopFee(UUID shopId, UUID adminId, int amountPaise, Instant validFrom, Instant validTo,
                   String reference, String note, Instant now) {
        this.id = UUID.randomUUID();
        this.shopId = shopId;
        this.adminId = adminId;
        this.amountPaise = amountPaise;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.reference = reference;
        this.note = note;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShopId() { return shopId; }
    public UUID getAdminId() { return adminId; }
    public int getAmountPaise() { return amountPaise; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidTo() { return validTo; }
    public String getReference() { return reference; }
    public String getNote() { return note; }
    public Instant getCreatedAt() { return createdAt; }
}
