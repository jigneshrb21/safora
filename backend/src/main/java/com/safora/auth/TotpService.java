package com.safora.auth;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.OptionalLong;

/**
 * RFC 6238 TOTP helper (HMAC-SHA1, 6 digits, 30-second period, +/- 1 window).
 */
@Service
public class TotpService {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final int PERIOD_SECONDS = 30;
    private static final int DIGITS = 6;
    private static final int MODULUS = 1_000_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    public String generateBase32Secret() {
        byte[] bytes = new byte[20];
        RANDOM.nextBytes(bytes);
        return encodeBase32(bytes);
    }

    public String buildOtpAuthUri(String accountLabel, String base32Secret) {
        String encodedIssuer = URLEncoder.encode("Safora", StandardCharsets.UTF_8);
        String encodedLabel = URLEncoder.encode("Safora:" + accountLabel, StandardCharsets.UTF_8);
        return "otpauth://totp/" + encodedLabel
                + "?secret=" + base32Secret
                + "&issuer=" + encodedIssuer
                + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + PERIOD_SECONDS;
    }

    public boolean verifyCode(String base32Secret, String code, Instant now) {
        return findMatchingStep(base32Secret, code, now).isPresent();
    }

    /**
     * Returns the matching 30-second epoch step within the +/- 1 step window, or empty if invalid.
     */
    public OptionalLong findMatchingStep(String base32Secret, String code, Instant now) {
        if (code == null || !code.matches("^[0-9]{6}$")) {
            return OptionalLong.empty();
        }
        byte[] key = decodeBase32(base32Secret);
        long currentStep = Math.floorDiv(now.getEpochSecond(), PERIOD_SECONDS);
        for (long offset = -1; offset <= 1; offset++) {
            long step = currentStep + offset;
            String candidate = generateCode(key, step);
            if (CryptoUtils.constantTimeEquals(candidate, code)) {
                return OptionalLong.of(step);
            }
        }
        return OptionalLong.empty();
    }

    public String generateCodeAt(String base32Secret, Instant instant) {
        long step = Math.floorDiv(instant.getEpochSecond(), PERIOD_SECONDS);
        return generateCode(decodeBase32(base32Secret), step);
    }

    private String generateCode(byte[] key, long step) {
        try {
            byte[] data = ByteBuffer.allocate(8).putLong(step).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            return String.format("%06d", binary % MODULUS);
        } catch (Exception ex) {
            throw new IllegalStateException("TOTP generation failed.", ex);
        }
    }

    static String encodeBase32(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                out.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            out.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
        }
        return out.toString();
    }

    static byte[] decodeBase32(String input) {
        String clean = input.replace("=", "").replace(" ", "").toUpperCase(Locale.ROOT);
        int outLen = clean.length() * 5 / 8;
        byte[] result = new byte[outLen];
        int buffer = 0;
        int bitsLeft = 0;
        int idx = 0;
        for (char c : clean.toCharArray()) {
            int val = BASE32_ALPHABET.indexOf(c);
            if (val < 0) {
                throw new IllegalArgumentException("Invalid Base32 character.");
            }
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                result[idx++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return result;
    }
}
