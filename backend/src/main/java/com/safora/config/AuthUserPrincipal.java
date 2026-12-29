package com.safora.config;

import com.safora.users.UserRole;

import java.util.UUID;

public record AuthUserPrincipal(UUID userId, UserRole role, boolean mustChangePassword) {
}
