package com.safora.auth;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TotpAndCryptoTest {

    @Test
    void aesGcmRoundTripAndTamperDetection() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        String plaintext = new TotpService().generateBase32Secret();

        String encrypted1 = CryptoUtils.encryptAesGcm(plaintext, key);
        String encrypted2 = CryptoUtils.encryptAesGcm(plaintext, key);

        assertThat(encrypted1).isNotEqualTo(encrypted2);
        assertThat(CryptoUtils.decryptAesGcm(encrypted1, key)).isEqualTo(plaintext);

        String tampered = encrypted1.substring(0, encrypted1.length() - 2)
                + (encrypted1.endsWith("A=") ? "B=" : "A=");
        assertThatThrownBy(() -> CryptoUtils.decryptAesGcm(tampered, key))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void totpVerifiesCurrentAndAdjacentWindowAndRejectsBadCodes() {
        TotpService totp = new TotpService();
        String secret = totp.generateBase32Secret();
        Instant now = Instant.parse("2026-12-29T10:00:00Z");

        String current = totp.generateCodeAt(secret, now);
        String prev = totp.generateCodeAt(secret, now.minusSeconds(30));
        String next = totp.generateCodeAt(secret, now.plusSeconds(30));
        String old = totp.generateCodeAt(secret, now.minusSeconds(120));

        assertThat(totp.verifyCode(secret, current, now)).isTrue();
        assertThat(totp.verifyCode(secret, prev, now)).isTrue();
        assertThat(totp.verifyCode(secret, next, now)).isTrue();
        assertThat(totp.verifyCode(secret, old, now)).isFalse();
        assertThat(totp.verifyCode(secret, "abcdef", now)).isFalse();
        assertThat(totp.buildOtpAuthUri("admin@safora.in", secret))
                .startsWith("otpauth://totp/")
                .contains("secret=" + secret);
    }
}
