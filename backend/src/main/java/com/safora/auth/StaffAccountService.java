package com.safora.auth;

import com.safora.audit.AuditAction;
import com.safora.audit.AuditLogService;
import com.safora.common.ApiException;
import com.safora.users.User;
import com.safora.users.UserRepository;
import com.safora.users.UserRole;
import com.safora.users.UserStatus;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Reusable staff account lifecycle service. Phase 4's ShopStaffController will call this
 * alongside inserting the shop_staff membership row in the same transaction.
 */
@Service
public class StaffAccountService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;

    public StaffAccountService(UserRepository userRepository,
                               PasswordEncoder passwordEncoder,
                               RefreshTokenService refreshTokenService,
                               AuditLogService auditLogService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public User createStaffAccount(UUID actorId, UUID shopId, String name, String phone, String email,
                                   String temporaryPassword, String ipAddress) {
        String normalizedPhone = phone == null ? "" : phone.trim();
        if (!normalizedPhone.matches("^[0-9]{10}$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Phone must be a 10-digit number.",
                    Map.of("phone", "Must be a 10-digit number."));
        }
        String normalizedEmail = (email == null || email.isBlank()) ? null : email.trim().toLowerCase(Locale.ROOT);

        if (temporaryPassword == null || temporaryPassword.length() < 8) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Temporary password must be at least 8 characters.",
                    Map.of("temporaryPassword", "Must be at least 8 characters."));
        }
        if (userRepository.existsActiveByPhone(normalizedPhone)) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_PHONE", "Phone number is already registered.");
        }
        if (normalizedEmail != null && userRepository.existsActiveByEmail(normalizedEmail)) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_EMAIL", "Email is already registered.");
        }

        User staff = new User(
                name.trim(),
                normalizedPhone,
                normalizedEmail,
                passwordEncoder.encode(temporaryPassword),
                UserRole.STAFF,
                true,
                null
        );
        userRepository.save(staff);
        auditLogService.record(actorId, AuditAction.STAFF_CREATED, staff.getId(), shopId,
                Map.of("hasEmail", normalizedEmail != null), ipAddress);
        return staff;
    }

    @Transactional
    public void resetTemporaryPassword(UUID actorId, UUID staffUserId, UUID shopId,
                                       String temporaryPassword, String ipAddress) {
        if (temporaryPassword == null || temporaryPassword.length() < 8) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Temporary password must be at least 8 characters.");
        }
        User staff = requireStaff(staffUserId);
        Instant now = Instant.now();
        staff.changePassword(passwordEncoder.encode(temporaryPassword), true, now);
        userRepository.save(staff);
        refreshTokenService.revokeAllForUser(staffUserId, now);
        auditLogService.record(actorId, AuditAction.STAFF_PASSWORD_RESET, staffUserId, shopId,
                Map.of("mustChangePassword", true), ipAddress);
    }

    @Transactional
    public void deactivateStaff(UUID actorId, UUID staffUserId, UUID shopId, String ipAddress) {
        User staff = requireStaff(staffUserId);
        Instant now = Instant.now();
        staff.updateStatus(UserStatus.SUSPENDED, now);
        userRepository.save(staff);
        refreshTokenService.revokeAllForUser(staffUserId, now);
        auditLogService.record(actorId, AuditAction.STAFF_DEACTIVATED, staffUserId, shopId,
                Map.of("status", "SUSPENDED"), ipAddress);
    }

    @Transactional
    public void reactivateStaff(UUID actorId, UUID staffUserId, UUID shopId, String ipAddress) {
        User staff = requireStaff(staffUserId);
        Instant now = Instant.now();
        staff.updateStatus(UserStatus.ACTIVE, now);
        userRepository.save(staff);
        auditLogService.record(actorId, AuditAction.STAFF_REACTIVATED, staffUserId, shopId,
                Map.of("status", "ACTIVE"), ipAddress);
    }

    private User requireStaff(UUID staffUserId) {
        User user = userRepository.findById(staffUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Staff user not found."));
        if (user.getRole() != UserRole.STAFF || user.getStatus() == UserStatus.DELETED) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Staff user not found.");
        }
        return user;
    }
}
