package com.safora.config;

import com.safora.auth.JwtService;
import com.safora.common.ErrorResponseWriter;
import com.safora.users.UserRepository;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(SaforaProperties.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            JwtService jwtService,
                                            UserRepository userRepository,
                                            SaforaProperties properties) throws Exception {
        var originCsrfFilter = new WebOriginCsrfFilter(properties);
        var jwtFilter = new JwtAuthenticationFilter(jwtService, userRepository);
        var mustChangeFilter = new MustChangePasswordFilter();

        return http
                // Cookie CSRF + Origin enforcement is handled by WebOriginCsrfFilter (exempts Bearer mobile tokens).
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource(properties)))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/v1/health", "/api/v1/health/live", "/api/v1/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/auth/register",
                                "/api/v1/auth/login",
                                "/api/v1/auth/admin/verify-totp",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/logout",
                                "/api/v1/auth/otp/request",
                                "/api/v1/auth/otp/verify",
                                "/api/v1/public/shops/*/walk-ins",
                                "/api/v1/public/bookings/*/cancel"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/public/bookings/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/shops/mine").hasAnyRole("OWNER", "STAFF")
                        .requestMatchers(HttpMethod.GET, "/api/v1/shops", "/api/v1/shops/*", "/api/v1/shops/*/slots").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/shops/*/queue", "/api/v1/shops/*/qr").hasAnyRole("OWNER", "STAFF")
                        .requestMatchers(HttpMethod.POST, "/api/v1/shops/*/walk-ins").hasAnyRole("OWNER", "STAFF")
                        .requestMatchers(HttpMethod.GET, "/api/v1/shops/*/earnings", "/api/v1/shops/*/fees").hasRole("OWNER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/shops").hasRole("OWNER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/shops/*/manage").hasRole("OWNER")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/shops/*/open-state").hasAnyRole("OWNER", "STAFF")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/shops/*").hasRole("OWNER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/shops/*/resubmit").hasRole("OWNER")
                        .requestMatchers("/api/v1/shops/*/media/**",
                                "/api/v1/shops/*/photos", "/api/v1/shops/*/photos/**",
                                "/api/v1/shops/*/documents", "/api/v1/shops/*/documents/**",
                                "/api/v1/shops/*/services", "/api/v1/shops/*/services/**",
                                "/api/v1/shops/*/staff", "/api/v1/shops/*/staff/**").hasRole("OWNER")
                        .requestMatchers("/api/v1/vehicles", "/api/v1/vehicles/*").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/bookings").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/bookings/mine").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/bookings/*").hasAnyRole("CUSTOMER", "OWNER", "STAFF")
                        .requestMatchers(HttpMethod.POST, "/api/v1/bookings/*/cancel").hasAnyRole("CUSTOMER", "OWNER", "STAFF")
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/bookings/*/accept",
                                "/api/v1/bookings/*/reject",
                                "/api/v1/bookings/*/arrive",
                                "/api/v1/bookings/*/start",
                                "/api/v1/bookings/*/done",
                                "/api/v1/bookings/*/paid",
                                "/api/v1/bookings/*/no-show").hasAnyRole("OWNER", "STAFF")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/bookings/*/vehicle").hasAnyRole("OWNER", "STAFF")
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/change-password").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/users/me").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/users/me").authenticated()
                        .anyRequest().denyAll()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                ErrorResponseWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED,
                                        "UNAUTHENTICATED", "Authentication is required."))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                ErrorResponseWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                                        "FORBIDDEN", "Access is denied."))
                )
                .addFilterBefore(originCsrfFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(jwtFilter, WebOriginCsrfFilter.class)
                .addFilterAfter(mustChangeFilter, JwtAuthenticationFilter.class)
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Use JWT authentication endpoints.");
        };
    }

    private CorsConfigurationSource corsConfigurationSource(SaforaProperties properties) {
        CorsConfiguration config = new CorsConfiguration();
        if (!properties.allowedOrigin().isEmpty()) {
            config.setAllowedOrigins(List.of(properties.allowedOrigin()));
            config.setAllowCredentials(true);
            config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-XSRF-TOKEN"));
        }
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/**", config);
        return source;
    }
}
