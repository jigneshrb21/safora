package com.safora.config;

import com.safora.common.ErrorResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Blocks users with must_change_password=true from protected endpoints until they update their password.
 */
public class MustChangePasswordFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED_PATHS = Set.of(
            "POST /api/v1/auth/change-password",
            "POST /api/v1/auth/logout",
            "POST /api/v1/auth/refresh",
            "GET /api/v1/users/me",
            "GET /api/v1/auth/csrf",
            "GET /api/v1/health",
            "GET /api/v1/health/live"
    );

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUserPrincipal principal
                && principal.mustChangePassword()) {
            String key = request.getMethod() + " " + request.getRequestURI();
            if (!ALLOWED_PATHS.contains(key)) {
                ErrorResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                        "PASSWORD_CHANGE_REQUIRED", "You must change your temporary password before continuing.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
