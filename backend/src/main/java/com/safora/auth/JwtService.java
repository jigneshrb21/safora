package com.safora.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.safora.config.SaforaProperties;
import com.safora.users.User;
import com.safora.users.UserRole;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class JwtService {

    private static final String TYPE_ACCESS = "access";
    private static final String TYPE_MFA_CHALLENGE = "mfa_challenge";
    private static final long MFA_CHALLENGE_TTL_SECONDS = 300;

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final long accessTtlSeconds;

    public JwtService(SaforaProperties properties) {
        byte[] secretBytes = properties.decodedJwtSecret();
        SecretKey key = new SecretKeySpec(secretBytes, "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        this.accessTtlSeconds = properties.jwtAccessTtlSeconds();
    }

    public String generateAccessToken(User user, Instant now) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(accessTtlSeconds))
                .claim("type", TYPE_ACCESS)
                .claim("role", user.getRole().name())
                .claim("mustChangePassword", user.isMustChangePassword())
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    public String generateMfaChallengeToken(User user, Instant now) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(MFA_CHALLENGE_TTL_SECONDS))
                .claim("type", TYPE_MFA_CHALLENGE)
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    public Optional<ParsedAccessToken> parseAccessToken(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (!TYPE_ACCESS.equals(jwt.getClaimAsString("type"))) {
                return Optional.empty();
            }
            UUID userId = UUID.fromString(jwt.getSubject());
            UserRole role = UserRole.valueOf(jwt.getClaimAsString("role"));
            boolean mustChangePassword = Boolean.TRUE.equals(jwt.getClaimAsBoolean("mustChangePassword"));
            return Optional.of(new ParsedAccessToken(userId, role, mustChangePassword));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public Optional<UUID> parseMfaChallengeToken(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (!TYPE_MFA_CHALLENGE.equals(jwt.getClaimAsString("type"))) {
                return Optional.empty();
            }
            return Optional.of(UUID.fromString(jwt.getSubject()));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public long getAccessTtlSeconds() {
        return accessTtlSeconds;
    }

    public record ParsedAccessToken(UUID userId, UserRole role, boolean mustChangePassword) {
    }
}
