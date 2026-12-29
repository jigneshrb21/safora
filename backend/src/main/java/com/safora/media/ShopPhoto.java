package com.safora.media;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shop_photos")
public class ShopPhoto {

    @Id
    private UUID id;

    @Column(name = "shop_id", nullable = false)
    private UUID shopId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private PhotoKind kind;

    @Column(name = "imagekit_file_id", nullable = false, unique = true)
    private String imagekitFileId;

    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "url", nullable = false)
    private String url;

    @Column(name = "mime_type")
    private String mimeType;

    @Column(name = "size_bytes")
    private Integer sizeBytes;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ShopPhoto() {
    }

    public ShopPhoto(UUID shopId, PhotoKind kind, String imagekitFileId, String filePath, String url,
                     String mimeType, Integer sizeBytes, int sortOrder, Instant now) {
        this.id = UUID.randomUUID();
        this.shopId = shopId;
        this.kind = kind;
        this.imagekitFileId = imagekitFileId;
        this.filePath = filePath;
        this.url = url;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.sortOrder = sortOrder;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShopId() { return shopId; }
    public PhotoKind getKind() { return kind; }
    public String getImagekitFileId() { return imagekitFileId; }
    public String getFilePath() { return filePath; }
    public String getUrl() { return url; }
    public String getMimeType() { return mimeType; }
    public Integer getSizeBytes() { return sizeBytes; }
    public int getSortOrder() { return sortOrder; }
    public Instant getCreatedAt() { return createdAt; }
}
