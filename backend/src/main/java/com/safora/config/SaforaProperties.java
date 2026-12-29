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
        long imagekitMaxFileBytes,
        String startCodeKey,
        String publicWebBaseUrl
) {
    public SaforaProperties {
        appEnv = (appEnv == null || appEnv.isBlank()) ? "prod" : appEnv.trim().toLowerCase(Locale.ROOT);
        otpProvider = (otpProvider == null || otpProvider.isBlank()) ? "disabled" : otpProvider.trim().toLowerCase(Locale.ROOT);
        allowedOrigin = allowedOrigin == null ? "" : allowedOrigin.trim();
        proxySharedSecret = proxySharedSecret == null ? "" : proxySharedSecret.trim();
        imagekitPublicKey = imagekitPublicKey == null ? "" : imagekitPublicKey.trim();
        imagekitPrivateKey = imagekitPrivateKey == null ? "" : imagekitPrivateKey.trim();
        imagekitUrlEndpoint = imagekitUrlEndpoint == null ? "" : imagekitUrlEndpoint.trim().replaceAll("/+$", "");
        publicWebBaseUrl = (publicWebBaseUrl == null || publicWebBaseUrl.isBlank())
                ? "https://safora.example" : publicWebBaseUrl.trim().replaceAll("/+$", "");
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
        return decodeBase64Key(jwtSecret, "JWT_SECRET", 32, true);
    }

    public byte[] decodedMfaEncryptionKey() {
        return decodeBase64Key(mfaEncryptionKey, "MFA_ENCRYPTION_KEY", 32, false);
    }

    public byte[] decodedStartCodeKey() {
        return decodeBase64Key(startCodeKey, "START_CODE_KEY", 32, false);
    }

    private static byte[] decodeBase64Key(String raw, String name, int requiredBytes, boolean atLeast) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(name + " must be set.");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(name + " must be valid Base64.", ex);
        }
        if (atLeast ? decoded.length < requiredBytes : decoded.length != requiredBytes) {
            throw new IllegalStateException(name + " must decode to "
                    + (atLeast ? "at least " : "exactly ") + requiredBytes + " bytes.");
        }
        return decoded;
    }
}
