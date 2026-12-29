package com.safora.media;

import com.safora.common.ApiException;
import com.safora.config.SaforaProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * ImageKit implementation using standard Java crypto and HttpClient (no heavy SDK dependency).
 * Uses Upload API V2 one-time HS256 JWT (kid = publicKey) to lock folder, isPrivateFile, fileName, and checks.
 * IMAGEKIT_PRIVATE_KEY never leaves the server.
 */
@Component
public class HttpImageKitMediaStorage implements MediaStorage {

    private static final String UPLOAD_V2_URL = "https://upload.imagekit.io/api/v2/files/upload";
    private static final String API_BASE = "https://api.imagekit.io/v1/files/";

    private final SaforaProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpImageKitMediaStorage(SaforaProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @Override
    public UploadAuthPayload createUploadAuth(String folder, String fileName, boolean isPrivateFile, String checks) {
        requireConfigured();
        long now = Instant.now().getEpochSecond();
        long expiresAt = now + properties.imagekitUploadTtlSeconds();

        Map<String, Object> header = Map.of(
                "alg", "HS256",
                "typ", "JWT",
                "kid", properties.imagekitPublicKey()
        );
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fileName", fileName);
        payload.put("folder", folder);
        payload.put("isPrivateFile", String.valueOf(isPrivateFile));
        payload.put("checks", checks);
        payload.put("iat", now);
        payload.put("exp", expiresAt);

        String token = signHs256Jwt(header, payload, properties.imagekitPrivateKey());
        return new UploadAuthPayload(
                UPLOAD_V2_URL,
                token,
                properties.imagekitPublicKey(),
                properties.imagekitUrlEndpoint(),
                folder,
                fileName,
                isPrivateFile,
                checks,
                expiresAt
        );
    }

    @Override
    public Optional<FileDetails> getFileDetails(String fileId) {
        requireConfigured();
        String encodedId = URLEncoder.encode(fileId, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_BASE + encodedId + "/details"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", basicAuthHeader())
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                return Optional.empty();
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "MEDIA_ERROR", "Failed to verify uploaded file.");
            }
            JsonNode root = objectMapper.readTree(response.body());
            return Optional.of(new FileDetails(
                    root.path("fileId").asText(""),
                    root.path("filePath").asText(""),
                    root.path("url").asText(""),
                    root.path("mime").asText(""),
                    root.path("size").asLong(0),
                    root.path("isPrivateFile").asBoolean(false)
            ));
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MEDIA_ERROR", "Failed to verify uploaded file.");
        }
    }

    @Override
    public SignedUrl createSignedUrl(String filePath, long expiresInSeconds) {
        return createSignedUrlAtExpiry(filePath, expiresInSeconds, Instant.now().getEpochSecond() + expiresInSeconds);
    }

    SignedUrl createSignedUrlAtExpiry(String filePath, long expiresInSeconds, long expiryEpoch) {
        requireConfigured();
        String endpoint = properties.imagekitUrlEndpoint().replaceAll("/+$", "");
        String relativePath = filePath == null ? "" : filePath.replaceFirst("^/+", "");
        String stringToSign = relativePath + expiryEpoch;
        String signature = hmacHex("HmacSHA1", stringToSign, properties.imagekitPrivateKey());
        String url = endpoint + "/" + relativePath + "?ik-t=" + expiryEpoch + "&ik-s=" + signature;
        return new SignedUrl(url, expiresInSeconds);
    }

    @Override
    public void deleteFile(String fileId) {
        requireConfigured();
        String encodedId = URLEncoder.encode(fileId, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_BASE + encodedId))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", basicAuthHeader())
                .DELETE()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                return;
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "MEDIA_ERROR", "Failed to delete file from storage.");
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MEDIA_ERROR", "Failed to delete file from storage.");
        }
    }

    private void requireConfigured() {
        if (!properties.isImageKitConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_NOT_CONFIGURED",
                    "ImageKit media storage is not configured.");
        }
    }

    private String basicAuthHeader() {
        String raw = properties.imagekitPrivateKey() + ":";
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private String signHs256Jwt(Map<String, Object> header, Map<String, Object> payload, String secret) {
        try {
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            String encodedHeader = encoder.encodeToString(objectMapper.writeValueAsBytes(header));
            String encodedPayload = encoder.encodeToString(objectMapper.writeValueAsBytes(payload));
            String signingInput = encodedHeader + "." + encodedPayload;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String sig = encoder.encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
            return signingInput + "." + sig;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign ImageKit upload token.", ex);
        }
    }

    private String hmacHex(String algorithm, String data, String secret) {
        try {
            Mac mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), algorithm));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute ImageKit signature.", ex);
        }
    }
}
