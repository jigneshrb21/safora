package com.safora.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.safora.users.UserProfileResponse;
import com.safora.users.UserRole;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "Must be a 10-digit number.") String phone,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 128) String password,
            @NotNull UserRole role,
            @AssertTrue(message = "Privacy notice must be accepted.") boolean privacyAccepted,
            ClientType clientType
    ) {
        public ClientType effectiveClientType() {
            return clientType == null ? ClientType.WEB : clientType;
        }
    }

    public record LoginRequest(
            @NotBlank String identifier,
            @NotBlank String password,
            ClientType clientType
    ) {
        public ClientType effectiveClientType() {
            return clientType == null ? ClientType.WEB : clientType;
        }
    }

    public record VerifyTotpRequest(
            @NotBlank String mfaChallengeToken,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "Must be a 6-digit code.") String code,
            ClientType clientType
    ) {
        public ClientType effectiveClientType() {
            return clientType == null ? ClientType.WEB : clientType;
        }
    }

    public record RefreshRequest(String refreshToken) {
    }

    public record LogoutRequest(String refreshToken) {
    }

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = 8, max = 128) String newPassword,
            String refreshToken
    ) {
    }

    public record OtpRequest(
            @NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "Must be a 10-digit number.") String phone,
            @NotNull OtpPurpose purpose
    ) {
    }

    public record OtpRequestResponse(UUID challengeId, long expiresInSeconds) {
    }

    public record OtpVerifyRequest(
            @NotNull UUID challengeId,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "Must be a 6-digit code.") String code
    ) {
    }

    public record OtpVerifyResponse(boolean verified, String verificationToken) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AuthResponse(
            UserProfileResponse user,
            String accessToken,
            String refreshToken,
            long expiresInSeconds
    ) {
    }

    public record MfaChallengeResponse(boolean mfaRequired, String mfaChallengeToken) {
    }

    public record MessageResponse(String message) {
    }

    public record CsrfResponse(String csrfToken) {
    }
}
