package com.safora.media;

import com.safora.config.AuthUserPrincipal;
import com.safora.config.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops/{shopId}")
@PreAuthorize("hasRole('OWNER')")
public class MediaController {

    private final MediaService mediaService;
    private final ClientIpResolver clientIpResolver;

    public MediaController(MediaService mediaService, ClientIpResolver clientIpResolver) {
        this.mediaService = mediaService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/media/signature")
    public ResponseEntity<MediaStorage.UploadAuthPayload> createSignature(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @Valid @RequestBody MediaDtos.MediaSignatureRequest request) {
        return ResponseEntity.ok(mediaService.createUploadSignature(principal.userId(), shopId, request));
    }

    @PostMapping("/photos")
    public ResponseEntity<MediaDtos.PhotoResponse> registerPhoto(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @Valid @RequestBody MediaDtos.RegisterPhotoRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaService.registerPhoto(principal.userId(), shopId, request));
    }

    @DeleteMapping("/photos/{photoId}")
    public ResponseEntity<Void> deletePhoto(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @PathVariable UUID photoId) {
        mediaService.deletePhoto(principal.userId(), shopId, photoId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/documents")
    public ResponseEntity<MediaDtos.DocumentListResponse> listDocuments(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId) {
        return ResponseEntity.ok(mediaService.listDocumentsForOwner(principal.userId(), shopId));
    }

    @PostMapping("/documents")
    public ResponseEntity<MediaDtos.DocumentMetadataResponse> registerDocument(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @Valid @RequestBody MediaDtos.RegisterDocumentRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaService.registerDocument(principal.userId(), shopId, request,
                        clientIpResolver.resolve(httpRequest)));
    }

    @GetMapping("/documents/{docId}/url")
    public ResponseEntity<MediaDtos.SignedUrlResponse> getDocumentUrl(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @PathVariable UUID docId) {
        return ResponseEntity.ok(mediaService.createOwnerDocumentSignedUrl(principal.userId(), shopId, docId));
    }

    @DeleteMapping("/documents/{docId}")
    public ResponseEntity<Void> deleteDocument(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @PathVariable UUID shopId,
            @PathVariable UUID docId) {
        mediaService.deleteDocument(principal.userId(), shopId, docId);
        return ResponseEntity.noContent().build();
    }
}
