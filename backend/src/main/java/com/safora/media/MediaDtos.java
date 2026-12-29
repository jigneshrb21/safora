package com.safora.media;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class MediaDtos {

    private MediaDtos() {
    }

    public enum UploadTarget {
        PHOTO,
        DOCUMENT
    }

    public record MediaSignatureRequest(
            @NotNull UploadTarget target,
            @NotBlank String kind,
            @NotBlank String mimeType,
            @Positive long sizeBytes
    ) {
    }

    public record RegisterPhotoRequest(
            @NotNull PhotoKind kind,
            @NotBlank String imagekitFileId,
            Integer sortOrder
    ) {
    }

    public record PhotoResponse(
            UUID id,
            PhotoKind kind,
            String imagekitFileId,
            String filePath,
            String url,
            String mimeType,
            Integer sizeBytes,
            int sortOrder,
            Instant createdAt
    ) {
        public static PhotoResponse from(ShopPhoto photo) {
            return new PhotoResponse(
                    photo.getId(), photo.getKind(), photo.getImagekitFileId(), photo.getFilePath(),
                    photo.getUrl(), photo.getMimeType(), photo.getSizeBytes(), photo.getSortOrder(),
                    photo.getCreatedAt()
            );
        }
    }

    public record RegisterDocumentRequest(
            @NotNull DocumentKind kind,
            @NotBlank String imagekitFileId
    ) {
    }

    public record DocumentMetadataResponse(
            UUID id,
            DocumentKind kind,
            String mimeType,
            Integer sizeBytes,
            Instant createdAt
    ) {
        public static DocumentMetadataResponse from(ShopDocument doc) {
            return new DocumentMetadataResponse(
                    doc.getId(), doc.getKind(), doc.getMimeType(), doc.getSizeBytes(), doc.getCreatedAt()
            );
        }
    }

    public record DocumentListResponse(List<DocumentMetadataResponse> items) {
    }

    public record SignedUrlResponse(String url, long expiresInSeconds) {
    }
}
