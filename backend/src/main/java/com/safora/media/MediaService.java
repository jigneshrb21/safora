package com.safora.media;

import com.safora.audit.AuditAction;
import com.safora.audit.AuditLogService;
import com.safora.common.ApiException;
import com.safora.config.InMemoryRateLimiter;
import com.safora.config.SaforaProperties;
import com.safora.shops.Shop;
import com.safora.shops.ShopRepository;
import com.safora.shops.ShopStatus;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class MediaService {

    public static final int MAX_PHOTOS_PER_SHOP = 10;
    public static final int MAX_DOCUMENTS_PER_SHOP = 10;

    private static final Set<String> ALLOWED_PHOTO_MIMES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> ALLOWED_DOCUMENT_MIMES = Set.of("application/pdf", "image/jpeg", "image/png");
    private static final Map<String, String> MIME_TO_EXT = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp",
            "application/pdf", "pdf"
    );

    private final ShopRepository shopRepository;
    private final ShopPhotoRepository photoRepository;
    private final ShopDocumentRepository documentRepository;
    private final MediaStorage mediaStorage;
    private final AuditLogService auditLogService;
    private final InMemoryRateLimiter rateLimiter;
    private final SaforaProperties properties;

    public MediaService(ShopRepository shopRepository,
                        ShopPhotoRepository photoRepository,
                        ShopDocumentRepository documentRepository,
                        MediaStorage mediaStorage,
                        AuditLogService auditLogService,
                        InMemoryRateLimiter rateLimiter,
                        SaforaProperties properties) {
        this.shopRepository = shopRepository;
        this.photoRepository = photoRepository;
        this.documentRepository = documentRepository;
        this.mediaStorage = mediaStorage;
        this.auditLogService = auditLogService;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
    }

    public MediaStorage.UploadAuthPayload createUploadSignature(UUID ownerId, UUID shopId,
                                                                MediaDtos.MediaSignatureRequest request) {
        requireOwnedShop(shopId, ownerId);

        InMemoryRateLimiter.Result limit = rateLimiter.tryAcquire(
                "media-sig:" + ownerId, 20, Duration.ofMinutes(10));
        if (!limit.allowed()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many upload requests. Please try again later.");
        }

        String mime = request.mimeType().trim().toLowerCase(Locale.ROOT);
        long maxBytes = properties.imagekitMaxFileBytes();
        if (request.sizeBytes() > maxBytes) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE",
                    "File size exceeds the maximum allowed limit of " + maxBytes + " bytes.");
        }

        boolean isDocument = request.target() == MediaDtos.UploadTarget.DOCUMENT;
        Set<String> allowedMimes = isDocument ? ALLOWED_DOCUMENT_MIMES : ALLOWED_PHOTO_MIMES;
        if (!allowedMimes.contains(mime)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE", "Unsupported file MIME type.");
        }

        if (isDocument) {
            DocumentKind docKind = parseDocumentKind(request.kind());
            boolean replacingRequired = docKind == DocumentKind.ADDRESS_PROOF
                    && documentRepository.existsByShopIdAndKind(shopId, DocumentKind.ADDRESS_PROOF);
            if (!replacingRequired && documentRepository.countByShopId(shopId) >= MAX_DOCUMENTS_PER_SHOP) {
                throw new ApiException(HttpStatus.CONFLICT, "MEDIA_LIMIT_EXCEEDED",
                        "Maximum number of documents per shop reached.");
            }
        } else {
            PhotoKind photoKind = parsePhotoKind(request.kind());
            boolean replacingFront = photoKind == PhotoKind.FRONT
                    && photoRepository.existsByShopIdAndKind(shopId, PhotoKind.FRONT);
            if (!replacingFront && photoRepository.countByShopId(shopId) >= MAX_PHOTOS_PER_SHOP) {
                throw new ApiException(HttpStatus.CONFLICT, "MEDIA_LIMIT_EXCEEDED",
                        "Maximum number of photos per shop reached.");
            }
        }

        String folder = isDocument ? documentFolder(shopId) : photoFolder(shopId);
        String ext = MIME_TO_EXT.getOrDefault(mime, "bin");
        String fileName = UUID.randomUUID() + "." + ext;
        String mimeList = isDocument
                ? "[\"application/pdf\",\"image/jpeg\",\"image/png\"]"
                : "[\"image/jpeg\",\"image/png\",\"image/webp\"]";
        String checks = "\"file.mime\" IN " + mimeList + " AND \"file.size\" <= " + maxBytes;

        return mediaStorage.createUploadAuth(folder, fileName, isDocument, checks);
    }

    @Transactional
    public MediaDtos.PhotoResponse registerPhoto(UUID ownerId, UUID shopId, MediaDtos.RegisterPhotoRequest request) {
        requireOwnedShopForUpdate(shopId, ownerId);
        assertFileNotAlreadyAttached(request.imagekitFileId());

        String expectedPrefix = photoFolder(shopId) + "/";
        MediaStorage.FileDetails details = verifyOrReject(
                request.imagekitFileId(), expectedPrefix, ALLOWED_PHOTO_MIMES, false);

        OptionalHolder<ShopPhoto> existingFront = new OptionalHolder<>();
        if (request.kind() == PhotoKind.FRONT) {
            photoRepository.findByShopIdAndKind(shopId, PhotoKind.FRONT).ifPresent(existingFront::set);
        } else if (photoRepository.countByShopId(shopId) >= MAX_PHOTOS_PER_SHOP) {
            mediaStorage.deleteFile(details.fileId());
            throw new ApiException(HttpStatus.CONFLICT, "MEDIA_LIMIT_EXCEEDED",
                    "Maximum number of photos per shop reached.");
        }

        Instant now = Instant.now();
        String oldFileId = null;
        if (existingFront.value != null) {
            oldFileId = existingFront.value.getImagekitFileId();
            photoRepository.delete(existingFront.value);
            photoRepository.flush();
        }

        int sortOrder = request.sortOrder() == null ? (request.kind() == PhotoKind.FRONT ? 0 : 1) : request.sortOrder();
        ShopPhoto photo = new ShopPhoto(
                shopId, request.kind(), details.fileId(), details.filePath(), details.url(),
                details.mime(), (int) details.size(), sortOrder, now
        );
        photoRepository.save(photo);

        if (oldFileId != null && !oldFileId.equals(details.fileId())) {
            safeDeleteRemote(oldFileId);
        }
        return MediaDtos.PhotoResponse.from(photo);
    }

    @Transactional
    public void deletePhoto(UUID ownerId, UUID shopId, UUID photoId) {
        Shop shop = requireOwnedShop(shopId, ownerId);
        ShopPhoto photo = photoRepository.findByIdAndShopId(photoId, shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Photo not found."));

        if (shop.getStatus() == ShopStatus.APPROVED && photo.getKind() == PhotoKind.FRONT) {
            throw new ApiException(HttpStatus.CONFLICT, "REQUIRED_MEDIA_CANNOT_DELETE",
                    "Cannot delete the FRONT photo of an approved shop; upload a replacement instead.");
        }

        photoRepository.delete(photo);
        safeDeleteRemote(photo.getImagekitFileId());
    }

    @Transactional(readOnly = true)
    public MediaDtos.DocumentListResponse listDocumentsForOwner(UUID ownerId, UUID shopId) {
        requireOwnedShop(shopId, ownerId);
        List<MediaDtos.DocumentMetadataResponse> items = documentRepository.findByShopIdOrderByCreatedAtAsc(shopId)
                .stream()
                .map(MediaDtos.DocumentMetadataResponse::from)
                .toList();
        return new MediaDtos.DocumentListResponse(items);
    }

    @Transactional
    public MediaDtos.DocumentMetadataResponse registerDocument(UUID ownerId, UUID shopId,
                                                               MediaDtos.RegisterDocumentRequest request,
                                                               String ipAddress) {
        Shop shop = requireOwnedShopForUpdate(shopId, ownerId);
        assertFileNotAlreadyAttached(request.imagekitFileId());

        String expectedPrefix = documentFolder(shopId) + "/";
        MediaStorage.FileDetails details = verifyOrReject(
                request.imagekitFileId(), expectedPrefix, ALLOWED_DOCUMENT_MIMES, true);

        List<ShopDocument> existingAddressProofs = request.kind() == DocumentKind.ADDRESS_PROOF
                ? documentRepository.findByShopIdAndKind(shopId, DocumentKind.ADDRESS_PROOF)
                : List.of();

        if (existingAddressProofs.isEmpty() && documentRepository.countByShopId(shopId) >= MAX_DOCUMENTS_PER_SHOP) {
            mediaStorage.deleteFile(details.fileId());
            throw new ApiException(HttpStatus.CONFLICT, "MEDIA_LIMIT_EXCEEDED",
                    "Maximum number of documents per shop reached.");
        }

        Instant now = Instant.now();
        if (!existingAddressProofs.isEmpty()) {
            for (ShopDocument old : existingAddressProofs) {
                documentRepository.delete(old);
            }
            documentRepository.flush();
        }

        ShopDocument document = new ShopDocument(
                shopId, request.kind(), details.fileId(), details.filePath(),
                details.mime(), (int) details.size(), now
        );
        documentRepository.save(document);

        if (request.kind() == DocumentKind.ADDRESS_PROOF && shop.getStatus() == ShopStatus.APPROVED) {
            shop.updateStatus(ShopStatus.PENDING, now);
            shopRepository.save(shop);
            auditLogService.record(ownerId, AuditAction.SHOP_REAPPROVAL_REQUIRED, null, shopId,
                    Map.of("changedFields", List.of("addressProof")), ipAddress);
        }

        for (ShopDocument old : existingAddressProofs) {
            if (!old.getImagekitFileId().equals(details.fileId())) {
                safeDeleteRemote(old.getImagekitFileId());
            }
        }

        return MediaDtos.DocumentMetadataResponse.from(document);
    }

    @Transactional(readOnly = true)
    public MediaDtos.SignedUrlResponse createOwnerDocumentSignedUrl(UUID ownerId, UUID shopId, UUID docId) {
        requireOwnedShop(shopId, ownerId);
        return signDocumentUrl(shopId, docId);
    }

    @Transactional(readOnly = true)
    public MediaDtos.SignedUrlResponse createAdminDocumentSignedUrl(UUID shopId, UUID docId) {
        return signDocumentUrl(shopId, docId);
    }

    @Transactional
    public void deleteDocument(UUID ownerId, UUID shopId, UUID docId) {
        Shop shop = requireOwnedShop(shopId, ownerId);
        ShopDocument document = documentRepository.findByIdAndShopId(docId, shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Document not found."));

        if (shop.getStatus() == ShopStatus.APPROVED
                && document.getKind() == DocumentKind.ADDRESS_PROOF
                && documentRepository.countByShopIdAndKind(shopId, DocumentKind.ADDRESS_PROOF) <= 1) {
            throw new ApiException(HttpStatus.CONFLICT, "REQUIRED_MEDIA_CANNOT_DELETE",
                    "Cannot delete the ADDRESS_PROOF document of an approved shop; upload a replacement instead.");
        }

        documentRepository.delete(document);
        safeDeleteRemote(document.getImagekitFileId());
    }

    private MediaDtos.SignedUrlResponse signDocumentUrl(UUID shopId, UUID docId) {
        ShopDocument document = documentRepository.findByIdAndShopId(docId, shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Document not found."));
        MediaStorage.SignedUrl signed = mediaStorage.createSignedUrl(
                document.getFilePath(), properties.imagekitSignedUrlTtlSeconds());
        return new MediaDtos.SignedUrlResponse(signed.url(), signed.expiresInSeconds());
    }

    private void assertFileNotAlreadyAttached(String imagekitFileId) {
        if (photoRepository.existsByImagekitFileId(imagekitFileId)
                || documentRepository.existsByImagekitFileId(imagekitFileId)) {
            throw new ApiException(HttpStatus.CONFLICT, "MEDIA_ALREADY_ATTACHED",
                    "This ImageKit file is already attached.");
        }
    }

    private MediaStorage.FileDetails verifyOrReject(String fileId, String expectedPrefix,
                                                    Set<String> allowedMimes, boolean requirePrivate) {
        MediaStorage.FileDetails details = mediaStorage.getFileDetails(fileId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE",
                        "Uploaded file could not be found in storage."));

        String path = details.filePath() == null ? "" : details.filePath();
        // NEVER delete or attach a file outside this shop's own folder.
        if (!isStrictlyInsideFolder(path, expectedPrefix)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "File is not inside this shop's upload folder.");
        }

        String mime = details.mime() == null ? "" : details.mime().trim().toLowerCase(Locale.ROOT);
        long maxBytes = properties.imagekitMaxFileBytes();
        boolean validMime = allowedMimes.contains(mime);
        boolean validSize = details.size() > 0 && details.size() <= maxBytes;
        boolean validVisibility = details.isPrivateFile() == requirePrivate;

        if (!validMime || !validSize || !validVisibility) {
            // Safe to delete because we just verified filePath is strictly inside the caller's own shop folder.
            safeDeleteRemote(details.fileId());
            if (!validMime) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE", "Unsupported file MIME type.");
            }
            if (!validSize) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE", "File size exceeds maximum limit.");
            }
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE",
                    requirePrivate ? "Document must be uploaded as a private file." : "Shop photo must be public.");
        }

        return details;
    }

    static boolean isStrictlyInsideFolder(String filePath, String expectedPrefix) {
        if (filePath == null || filePath.isBlank()) {
            return false;
        }
        if (filePath.contains("..") || filePath.contains("\\") || filePath.contains("//")) {
            return false;
        }
        return filePath.startsWith(expectedPrefix) && filePath.length() > expectedPrefix.length();
    }

    private void safeDeleteRemote(String fileId) {
        try {
            mediaStorage.deleteFile(fileId);
        } catch (Exception ignored) {
            // Best-effort remote cleanup after DB/validation handling.
        }
    }

    private Shop requireOwnedShop(UUID shopId, UUID ownerId) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        return shop;
    }

    private Shop requireOwnedShopForUpdate(UUID shopId, UUID ownerId) {
        Shop shop = shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        return shop;
    }

    private static PhotoKind parsePhotoKind(String raw) {
        try {
            return PhotoKind.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid photo kind.");
        }
    }

    private static DocumentKind parseDocumentKind(String raw) {
        try {
            return DocumentKind.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid document kind.");
        }
    }

    public static String photoFolder(UUID shopId) {
        return "/shops/" + shopId + "/photos";
    }

    public static String documentFolder(UUID shopId) {
        return "/shops/" + shopId + "/documents";
    }

    private static final class OptionalHolder<T> {
        T value;
        void set(T value) { this.value = value; }
    }
}
