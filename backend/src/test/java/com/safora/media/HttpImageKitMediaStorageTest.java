package com.safora.media;

import com.safora.common.ApiException;
import com.safora.config.SaforaProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpImageKitMediaStorageTest {

    @Test
    void returns503WhenImageKitIsNotConfigured() {
        SaforaProperties props = new SaforaProperties("prod", "x", 900, 30, "y", "", true, "",
                "disabled", 300, 5, 15, "", "", "", 600, 300, 5_242_880L, "", "https://safora.example");
        HttpImageKitMediaStorage storage = new HttpImageKitMediaStorage(props, new ObjectMapper());

        assertThatThrownBy(() -> storage.createUploadAuth("/shops/1/photos", "a.jpg", false, ""))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void uploadV2JwtLocksParametersAndNeverLeaksPrivateKey() {
        String privateKey = "ik-priv-" + UUID.randomUUID();
        String publicKey = "ik-pub-" + UUID.randomUUID();
        SaforaProperties props = new SaforaProperties("test", "x", 900, 30, "y", "", true, "",
                "disabled", 300, 5, 15, publicKey, privateKey, "https://ik.imagekit.io/test",
                600, 300, 5_242_880L, "", "https://safora.example");
        HttpImageKitMediaStorage storage = new HttpImageKitMediaStorage(props, new ObjectMapper());

        MediaStorage.UploadAuthPayload auth = storage.createUploadAuth(
                "/shops/abc/documents", "doc.pdf", true, "\"file.size\" <= 5242880");

        assertThat(auth.token()).doesNotContain(privateKey);
        assertThat(auth.publicKey()).isEqualTo(publicKey);
        assertThat(auth.isPrivateFile()).isTrue();
        assertThat(auth.folder()).isEqualTo("/shops/abc/documents");

        String[] parts = auth.token().split("\\.");
        assertThat(parts).hasSize(3);
        String header = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertThat(header).contains("\"alg\":\"HS256\"").contains("\"kid\":\"" + publicKey + "\"");
        assertThat(payload)
                .contains("\"folder\":\"/shops/abc/documents\"")
                .contains("\"isPrivateFile\":\"true\"")
                .contains("\"fileName\":\"doc.pdf\"")
                .contains("5242880");

        MediaStorage.UploadAuthPayload publicAuth = storage.createUploadAuth(
                "/shops/abc/photos", "front.jpg", false, "\"file.size\" <= 5242880");
        assertThat(publicAuth.isPrivateFile()).isFalse();
        String publicPayload = new String(
                Base64.getUrlDecoder().decode(publicAuth.token().split("\\.")[1]), StandardCharsets.UTF_8);
        assertThat(publicPayload).contains("\"isPrivateFile\":\"false\"");

        MediaStorage.SignedUrl signed = storage.createSignedUrl("/shops/abc/documents/doc.pdf", 300);
        assertThat(signed.url()).contains("ik-t=").contains("ik-s=").doesNotContain(privateKey);
        assertThat(signed.expiresInSeconds()).isEqualTo(300);
    }

    @Test
    void signedUrlSignsPathWithoutLeadingSlashFollowedByExpiryForAnyEndpointSlash() throws Exception {
        String privateKey = "fixed_test_key_" + "value";
        String path = "/shops/abc/documents/doc.pdf";
        long expiryEpoch = 1767000000L;

        String expectedInput = "shops/abc/documents/doc.pdf1767000000";
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(privateKey.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        String expectedSig = HexFormat.of().formatHex(mac.doFinal(expectedInput.getBytes(StandardCharsets.UTF_8)));
        String expectedUrl = "https://ik.imagekit.io/demo/shops/abc/documents/doc.pdf?ik-t=1767000000&ik-s=" + expectedSig;

        SaforaProperties withoutSlash = new SaforaProperties("test", "x", 900, 30, "y", "", true, "",
                "disabled", 300, 5, 15, "pub", privateKey, "https://ik.imagekit.io/demo",
                600, 300, 5_242_880L, "", "https://safora.example");
        SaforaProperties withSlash = new SaforaProperties("test", "x", 900, 30, "y", "", true, "",
                "disabled", 300, 5, 15, "pub", privateKey, "https://ik.imagekit.io/demo/",
                600, 300, 5_242_880L, "", "https://safora.example");

        assertThat(new HttpImageKitMediaStorage(withoutSlash, new ObjectMapper())
                .createSignedUrlAtExpiry(path, 300, expiryEpoch).url()).isEqualTo(expectedUrl);
        assertThat(new HttpImageKitMediaStorage(withSlash, new ObjectMapper())
                .createSignedUrlAtExpiry(path, 300, expiryEpoch).url()).isEqualTo(expectedUrl);
    }
}
