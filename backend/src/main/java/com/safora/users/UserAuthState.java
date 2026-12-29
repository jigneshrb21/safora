package com.safora.users;

import java.util.UUID;

public record UserAuthState(UUID id, UserRole role, UserStatus status, boolean mustChangePassword) {
}
