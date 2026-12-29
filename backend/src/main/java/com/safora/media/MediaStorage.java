package com.safora.media;

import java.util.Optional;

/**
 * Abstraction over ImageKit media storage so tests can substitute a fake without external HTTP calls.
 */
public interface MediaStorage {

    UploadAuthPayload createUploadAuth(String folder, String fileName, boolean isPrivateFile, String checks);

    Optional<FileDetails> getFileDetails(String fileId);

    SignedUrl createSignedUrl(String filePath, long expiresInSeconds);

    void deleteFile(String fileId);

    record UploadAuthPayload(
            String uploadUrl,
            String token,
            String publicKey,
            String urlEndpoint,
            String folder,
            String fileName,
            boolean isPrivateFile,
            String checks,
            long expiresAt
    ) {
    }

    record FileDetails(
            String fileId,
            String filePath,
            String url,
            String mime,
            long size,
            boolean isPrivateFile
    ) {
    }

    record SignedUrl(String url, long expiresInSeconds) {
    }
}
