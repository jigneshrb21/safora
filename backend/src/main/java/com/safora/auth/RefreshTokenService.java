package com.safora.auth;

import com.safora.common.ApiException;
import com.safora.config.SaforaProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final Duration refreshTtl;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository, SaforaProperties properties) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTtl = Duration.ofDays(properties.refreshTokenTtlDays());
    }

    @Transactional
    public IssuedRefreshToken issue(UUID userId, ClientType clientType, Instant now) {
        String raw = CryptoUtils.generateOpaqueToken();
        String hash = CryptoUtils.sha256Hex(raw);
        RefreshToken entity = new RefreshToken(userId, hash, clientType, now.plus(refreshTtl), now);
        refreshTokenRepository.save(entity);
        return new IssuedRefreshToken(entity.getId(), raw, entity.getExpiresAt());
    }

    @Transactional(noRollbackFor = ApiException.class)
    public RotatedRefreshToken rotate(String rawToken, Instant now) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Refresh token is required.");
        }
        String hash = CryptoUtils.sha256Hex(rawToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHashForUpdate(hash)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Invalid refresh token."));

        if (existing.isRevoked()) {
            // Reuse detection: compromise suspected, revoke every active session for this user.
            refreshTokenRepository.revokeAllActiveByUserId(existing.getUserId(), now);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Refresh token has been revoked.");
        }
        if (existing.isExpired(now)) {
            existing.revoke(null, now);
            refreshTokenRepository.save(existing);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Refresh token has expired.");
        }

        IssuedRefreshToken replacement = issue(existing.getUserId(), existing.getClientType(), now);
        existing.revoke(replacement.tokenId(), now);
        refreshTokenRepository.save(existing);
        return new RotatedRefreshToken(existing.getUserId(), existing.getClientType(), replacement);
    }

    @Transactional
    public void revokeByRawToken(String rawToken, Instant now) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        Optional<RefreshToken> existing = refreshTokenRepository.findByTokenHash(CryptoUtils.sha256Hex(rawToken));
        existing.filter(token -> !token.isRevoked()).ifPresent(token -> {
            token.revoke(null, now);
            refreshTokenRepository.save(token);
        });
    }

    @Transactional
    public void revokeAllForUser(UUID userId, Instant now) {
        refreshTokenRepository.revokeAllActiveByUserId(userId, now);
    }

    @Transactional
    public void revokeOthersForUser(UUID userId, String keepRawToken, Instant now) {
        if (keepRawToken == null || keepRawToken.isBlank()) {
            refreshTokenRepository.revokeAllActiveByUserId(userId, now);
            return;
        }
        Optional<RefreshToken> keep = refreshTokenRepository.findByTokenHash(CryptoUtils.sha256Hex(keepRawToken));
        if (keep.isPresent() && keep.get().getUserId().equals(userId) && !keep.get().isRevoked()) {
            refreshTokenRepository.revokeOtherActiveByUserId(userId, keep.get().getId(), now);
        } else {
            refreshTokenRepository.revokeAllActiveByUserId(userId, now);
        }
    }

    public long getRefreshTtlSeconds() {
        return refreshTtl.toSeconds();
    }

    public record IssuedRefreshToken(UUID tokenId, String rawToken, Instant expiresAt) {
    }

    public record RotatedRefreshToken(UUID userId, ClientType clientType, IssuedRefreshToken issued) {
    }
}
