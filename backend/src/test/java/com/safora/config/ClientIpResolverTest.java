package com.safora.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private static SaforaProperties propsWithSecret(String secret) {
        return new SaforaProperties("test", "x", 900, 30, "y", "", true, secret,
                "disabled", 300, 5, 15, "", "", "", 600, 300, 5_242_880L, "", "https://safora.example");
    }

    @Test
    void ignoresSpoofedLeftmostXffAndUsesRightmostEntryWhenNoSecret() {
        ClientIpResolver resolver = new ClientIpResolver(propsWithSecret(""));
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.1");
        req.addHeader("X-Forwarded-For", "1.2.3.4, 198.51.100.42");
        req.addHeader(ClientIpResolver.PROXY_CLIENT_IP_HEADER, "203.0.113.9");

        assertThat(resolver.resolve(req)).isEqualTo("198.51.100.42");
    }

    @Test
    void trustsCloudflareProxyIpOnlyWhenSharedSecretMatches() {
        ClientIpResolver resolver = new ClientIpResolver(propsWithSecret("super-shared-secret"));
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.1");
        req.addHeader("X-Forwarded-For", "1.2.3.4, 198.51.100.42");
        req.addHeader(ClientIpResolver.PROXY_SECRET_HEADER, "super-shared-secret");
        req.addHeader(ClientIpResolver.PROXY_CLIENT_IP_HEADER, "203.0.113.9");

        assertThat(resolver.resolve(req)).isEqualTo("203.0.113.9");
    }

    @Test
    void rejectsWrongProxySecretAndFallsBackToRightmostXff() {
        ClientIpResolver resolver = new ClientIpResolver(propsWithSecret("super-shared-secret"));
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.1");
        req.addHeader("X-Forwarded-For", "1.2.3.4, 198.51.100.42");
        req.addHeader(ClientIpResolver.PROXY_SECRET_HEADER, "wrong-secret");
        req.addHeader(ClientIpResolver.PROXY_CLIENT_IP_HEADER, "203.0.113.9");

        assertThat(resolver.resolve(req)).isEqualTo("198.51.100.42");
    }

    @Test
    void fallsBackToRemoteAddrWhenHeadersAreInvalidOrMissing() {
        ClientIpResolver resolver = new ClientIpResolver(propsWithSecret("super-shared-secret"));
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.99");
        req.addHeader(ClientIpResolver.PROXY_SECRET_HEADER, "super-shared-secret");
        req.addHeader(ClientIpResolver.PROXY_CLIENT_IP_HEADER, "not-an-ip");
        req.addHeader("X-Forwarded-For", "also-not-an-ip");

        assertThat(resolver.resolve(req)).isEqualTo("10.0.0.99");
    }
}
