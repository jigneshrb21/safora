package com.safora.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserMfaRepository extends JpaRepository<UserMfa, UUID> {
    Optional<UserMfa> findByUserIdAndMethod(UUID userId, String method);
    void deleteByUserId(UUID userId);
}
