package com.safora.config;

import com.safora.auth.AuthCookies;
import com.safora.auth.JwtService;
import com.safora.common.ErrorResponseWriter;
import com.safora.users.UserAuthState;
import com.safora.users.UserRepository;
import com.safora.users.UserStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Authenticates Bearer or HttpOnly cookie access JWTs and verifies the user's current
 * status and must_change_password flag against PostgreSQL on every authenticated request.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Optional<String> tokenOpt = extractAccessToken(request);
        if (tokenOpt.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        Optional<JwtService.ParsedAccessToken> parsedOpt = jwtService.parseAccessToken(tokenOpt.get());
        if (parsedOpt.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        Optional<UserAuthState> stateOpt = userRepository.findAuthStateById(parsedOpt.get().userId());
        if (stateOpt.isEmpty() || stateOpt.get().status() == UserStatus.DELETED) {
            ErrorResponseWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "UNAUTHENTICATED", "Authentication is required.");
            return;
        }

        UserAuthState state = stateOpt.get();
        if (state.status() == UserStatus.SUSPENDED) {
            ErrorResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                    "ACCOUNT_SUSPENDED", "Account is suspended.");
            return;
        }

        AuthUserPrincipal principal = new AuthUserPrincipal(state.id(), state.role(), state.mustChangePassword());
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + state.role().name()));
        var authentication = new UsernamePasswordAuthenticationToken(principal, null, authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);

        filterChain.doFilter(request, response);
    }

    private Optional<String> extractAccessToken(HttpServletRequest request) {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
            String token = authHeader.substring(BEARER_PREFIX.length()).trim();
            if (!token.isEmpty()) {
                return Optional.of(token);
            }
        }
        return AuthCookies.readCookie(request, AuthCookies.ACCESS_COOKIE);
    }
}
