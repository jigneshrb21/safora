package com.safora.config;

import com.safora.auth.CryptoUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Resolves the caller's client IP without assuming a fixed X-Forwarded-For hop count.
 * <ol>
 *   <li>If PROXY_SHARED_SECRET is configured AND X-Safora-Proxy-Secret matches in constant time
 *       AND X-Safora-Client-IP is a valid IP literal, trusts X-Safora-Client-IP (set by Cloudflare Pages proxy).</li>
 *   <li>Otherwise, uses the rightmost valid IP in X-Forwarded-For (added by Render itself), or remoteAddr.</li>
 * </ol>
 */
@Component
public class ClientIpResolver {

    public static final String PROXY_SECRET_HEADER = "X-Safora-Proxy-Secret";
    public static final String PROXY_CLIENT_IP_HEADER = "X-Safora-Client-IP";
    private static final String X_FORWARDED_FOR = "X-Forwarded-For";

    // Basic literal validation for IPv4 and IPv6 (avoids DNS lookups).
    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$");
    private static final Pattern IPV6_PATTERN = Pattern.compile("^[0-9a-fA-F:]{2,45}$");

    private final String proxySharedSecret;

    public ClientIpResolver(SaforaProperties properties) {
        this.proxySharedSecret = properties.proxySharedSecret();
    }

    public String resolve(HttpServletRequest request) {
        if (!proxySharedSecret.isEmpty()) {
            String providedSecret = request.getHeader(PROXY_SECRET_HEADER);
            if (CryptoUtils.constantTimeEquals(proxySharedSecret, providedSecret)) {
                String proxyClientIp = trimOrNull(request.getHeader(PROXY_CLIENT_IP_HEADER));
                if (isValidIpLiteral(proxyClientIp)) {
                    return proxyClientIp;
                }
            }
        }

        String xff = trimOrNull(request.getHeader(X_FORWARDED_FOR));
        if (xff != null) {
            String[] parts = xff.split(",");
            for (int i = parts.length - 1; i >= 0; i--) {
                String candidate = trimOrNull(parts[i]);
                if (isValidIpLiteral(candidate)) {
                    return candidate;
                }
            }
        }

        String remoteAddr = trimOrNull(request.getRemoteAddr());
        return remoteAddr != null ? remoteAddr : "unknown";
    }

    static boolean isValidIpLiteral(String value) {
        if (value == null || value.isEmpty() || value.length() > 45) {
            return false;
        }
        return IPV4_PATTERN.matcher(value).matches()
                || (value.contains(":") && IPV6_PATTERN.matcher(value).matches());
    }

    private static String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
