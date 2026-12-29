package com.safora.bookings;

import com.safora.auth.CryptoUtils;
import com.safora.config.SaforaProperties;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;

/**
 * Encrypts and decrypts 4-digit booking start codes with dedicated START_CODE_KEY (AES-256-GCM).
 * Fails fast at startup if START_CODE_KEY is missing or invalid.
 */
@Service
public class StartCodeService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] keyBytes;

    public StartCodeService(SaforaProperties properties) {
        this.keyBytes = properties.decodedStartCodeKey();
    }

    public String generateCode() {
        return String.format("%04d", RANDOM.nextInt(10_000));
    }

    public String encrypt(String code) {
        return CryptoUtils.encryptAesGcm(code, keyBytes);
    }

    public String decrypt(String encrypted) {
        if (encrypted == null || encrypted.isBlank()) {
            return null;
        }
        return CryptoUtils.decryptAesGcm(encrypted, keyBytes);
    }

    public boolean matches(String encrypted, String candidate) {
        if (encrypted == null || candidate == null || !candidate.matches("^[0-9]{4}$")) {
            return false;
        }
        return CryptoUtils.constantTimeEquals(decrypt(encrypted), candidate);
    }
}
