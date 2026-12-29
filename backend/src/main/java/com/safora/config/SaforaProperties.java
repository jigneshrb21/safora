package com.safora.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Base64;
import java.util.Locale;

@ConfigurationProperties(prefix = "safora")
public record SaforaProperties(
        String appEnv,
        String jwtSecret,
        long jwtAccessTtlSeconds,
        long refreshTokenTtlDays,
        String mfaEncryptionKey,
        String allowedOrigin,
        boolean cookieSecure,
        String proxySharedSecret,
        String otpProvider,
        long otpTtlSeconds,
        int loginMaxAttempts,
        int loginLockoutMinutes,
        String imagekitPublicKey,
        String imagekitPrivateKey,
        String imagekitUrlEndpoint,
        long imagekitUploadTtlSeconds,
        long imagekitSignedUrlTtlSeconds,
        long imagekitMaxFileBytes
) {
    public SaforaProperties {
        appEnv = (appEnv == null || appEnv.isBlank()) ? "prod" : appEnv.trim().toLowerCase(Locale.ROOT);
        otpProvider = (otpProvider == null || otpProvider.isBlank()) ? "disabled" : otpProvider.trim().toLowerCase(Locale.ROOT);
        allowedOrigin = allowedOrigin == null ? "" : allowedOrigin.trim();
        proxySharedSecret = proxySharedSecret == null ? "" : proxySharedSecret.trim();
        imagekitPublicKey = imagekitPublicKey == null ? "" : imagekitPublicKey.trim();
        imagekitPrivateKey = imagekitPrivateKey == null ? "" : imagekitPrivateKey.trim();
        imagekitUrlEndpoint = imagekitUrlEndpoint == null ? "" : imagekitUrlEndpoint.trim().replaceAll("/+$", "");
        if (jwtAccessTtlSeconds <= 0) {
            jwtAccessTtlSeconds = 900;
        }
        if (refreshTokenTtlDays <= 0) {
            refreshTokenTtlDays = 30;
        }
        if (otpTtlSeconds <= 0) {
            otpTtlSeconds = 300;
        }
        if (loginMaxAttempts <= 0) {
            loginMaxAttempts = 5;
        }
        if (loginLockoutMinutes <= 0) {
            loginLockoutMinutes = 15;
        }
        if (imagekitUploadTtlSeconds <= 0) {
            imagekitUploadTtlSeconds = 600;
        }
        if (imagekitSignedUrlTtlSeconds <= 0) {
            imagekitSignedUrlTtlSeconds = 300;
        }
        if (imagekitMaxFileBytes <= 0) {
            imagekitMaxFileBytes = 5_242_880L;
        }
    }

    public boolean isProductionEnv() {
        return "prod".equals(appEnv) || "production".equals(appEnv);
    }

    public boolean isImageKitConfigured() {
        return !imagekitPublicKey.isEmpty() && !imagekitPrivateKey.isEmpty() && !imagekitUrlEndpoint.isEmpty();
    }

    public byte[] decodedJwtSecret() {
        if (jwtSecret == null || jwtSecret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET must be set.");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(jwtSecret.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("JWT_SECRET must be valid Base64.", ex);
        }
        if (decoded.length < 32) {
            throw new IllegalStateException("JWT_SECRET must decode to at least 32 bytes.");
        }
        return decoded;
    }

    public byte[] decodedMfaEncryptionKey() {
        if (mfaEncryptionKey == null || mfaEncryptionKey.isBlank()) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must be set.");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(mfaEncryptionKey.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must be valid Base64.", ex);
        }
        if (decoded.length != 32) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must decode to exactly 32 bytes (AES-256).");
        }
        return decoded;
    }
}
