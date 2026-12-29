package com.safora.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("UPDATE RefreshToken r SET r.revokedAt = :now, r.updatedAt = :now " +
            "WHERE r.userId = :userId AND r.revokedAt IS NULL")
    int revokeAllActiveByUserId(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE RefreshToken r SET r.revokedAt = :now, r.updatedAt = :now " +
            "WHERE r.userId = :userId AND r.revokedAt IS NULL AND r.id <> :keepTokenId")
    int revokeOtherActiveByUserId(@Param("userId") UUID userId, @Param("keepTokenId") UUID keepTokenId,
                                  @Param("now") Instant now);
}
