package com.safora.config;

import com.safora.auth.AuthCookies;
import com.safora.auth.CryptoUtils;
import com.safora.common.ErrorResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Enforces Origin verification and double-submit CSRF tokens for cookie-based web requests
 * on state-changing HTTP methods. Requests authenticated via Authorization: Bearer skip CSRF.
 */
public class WebOriginCsrfFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private final String allowedOrigin;

    public WebOriginCsrfFilter(SaforaProperties properties) {
        this.allowedOrigin = properties.allowedOrigin();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (SAFE_METHODS.contains(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        boolean hasBearer = authHeader != null && authHeader.startsWith("Bearer ");
        if (hasBearer) {
            filterChain.doFilter(request, response);
            return;
        }

        boolean hasAuthCookie = AuthCookies.readCookie(request, AuthCookies.ACCESS_COOKIE).isPresent()
                || AuthCookies.readCookie(request, AuthCookies.REFRESH_COOKIE).isPresent();
        String origin = request.getHeader(HttpHeaders.ORIGIN);

        if (origin != null && !origin.isBlank() && !allowedOrigin.isEmpty()) {
            if (!allowedOrigin.equalsIgnoreCase(origin.trim())) {
                ErrorResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                        "FORBIDDEN", "Cross-origin request rejected.");
                return;
            }
        }

        if (hasAuthCookie) {
            if (!allowedOrigin.isEmpty() && (origin == null || !allowedOrigin.equalsIgnoreCase(origin.trim()))) {
                ErrorResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                        "FORBIDDEN", "Missing or invalid Origin header.");
                return;
            }
            String cookieToken = AuthCookies.readCookie(request, AuthCookies.CSRF_COOKIE).orElse(null);
            String headerToken = request.getHeader(AuthCookies.CSRF_HEADER);
            if (cookieToken == null || headerToken == null
                    || !CryptoUtils.constantTimeEquals(cookieToken, headerToken.trim())) {
                ErrorResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                        "FORBIDDEN", "Invalid or missing CSRF token.");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}
