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
@Table(name = "shop_documents")
public class ShopDocument {

    @Id
    private UUID id;

    @Column(name = "shop_id", nullable = false)
    private UUID shopId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private DocumentKind kind;

    @Column(name = "imagekit_file_id", nullable = false, unique = true)
    private String imagekitFileId;

    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "mime_type")
    private String mimeType;

    @Column(name = "size_bytes")
    private Integer sizeBytes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ShopDocument() {
    }

    public ShopDocument(UUID shopId, DocumentKind kind, String imagekitFileId, String filePath,
                        String mimeType, Integer sizeBytes, Instant now) {
        this.id = UUID.randomUUID();
        this.shopId = shopId;
        this.kind = kind;
        this.imagekitFileId = imagekitFileId;
        this.filePath = filePath;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShopId() { return shopId; }
    public DocumentKind getKind() { return kind; }
    public String getImagekitFileId() { return imagekitFileId; }
    public String getFilePath() { return filePath; }
    public String getMimeType() { return mimeType; }
    public Integer getSizeBytes() { return sizeBytes; }
    public Instant getCreatedAt() { return createdAt; }
}
