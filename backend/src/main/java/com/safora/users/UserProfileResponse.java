package com.safora.users;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String name,
        String phone,
        String email,
        UserRole role,
        UserStatus status,
        boolean mustChangePassword,
        Instant privacyAcceptedAt,
        UUID shopId
) {
    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getName(),
                user.getPhone(),
                user.getEmail(),
                user.getRole(),
                user.getStatus(),
                user.isMustChangePassword(),
                user.getPrivacyAcceptedAt(),
                null
        );
    }
}
