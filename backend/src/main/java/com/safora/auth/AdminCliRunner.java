package com.safora.auth;

import com.safora.audit.AuditAction;
import com.safora.audit.AuditLogService;
import com.safora.config.SaforaProperties;
import com.safora.users.User;
import com.safora.users.UserRepository;
import com.safora.users.UserRole;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Server CLI command for admin account creation, TOTP setup, and TOTP reset.
 * Activated only when --safora.admin-cli=&lt;create-admin|setup-totp|reset-totp&gt; is supplied.
 */
@Component
public class AdminCliRunner implements ApplicationRunner {

    private final ConfigurableApplicationContext context;
    private final UserRepository userRepository;
    private final UserMfaRepository userMfaRepository;
    private final PasswordEncoder passwordEncoder;
    private final TotpService totpService;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;
    private final SaforaProperties properties;

    public AdminCliRunner(ConfigurableApplicationContext context,
                          UserRepository userRepository,
                          UserMfaRepository userMfaRepository,
                          PasswordEncoder passwordEncoder,
                          TotpService totpService,
                          RefreshTokenService refreshTokenService,
                          AuditLogService auditLogService,
                          SaforaProperties properties) {
        this.context = context;
        this.userRepository = userRepository;
        this.userMfaRepository = userMfaRepository;
        this.passwordEncoder = passwordEncoder;
        this.totpService = totpService;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> commandValues = args.getOptionValues("safora.admin-cli");
        if (commandValues == null || commandValues.isEmpty()) {
            return;
        }

        String command = commandValues.getFirst().trim().toLowerCase(Locale.ROOT);
        int exitCode = 0;
        try {
            switch (command) {
                case "create-admin" -> {
                    String name = requireEnv("ADMIN_NAME");
                    String phone = requireEnv("ADMIN_PHONE");
                    String email = requireEnv("ADMIN_EMAIL");
                    String password = requireEnv("ADMIN_PASSWORD");
                    String otpAuthUri = createAdmin(name, phone, email, password);
                    System.out.println("Admin created. Add this URI to your authenticator app:");
                    System.out.println(otpAuthUri);
                }
                case "setup-totp" -> {
                    String identifier = resolveIdentifier();
                    String otpAuthUri = setupTotp(identifier);
                    System.out.println("TOTP configured. Add this URI to your authenticator app:");
                    System.out.println(otpAuthUri);
                }
                case "reset-totp" -> {
                    String identifier = resolveIdentifier();
                    String otpAuthUri = resetTotp(identifier);
                    System.out.println("TOTP reset and all sessions revoked. Add this URI to your authenticator app:");
                    System.out.println(otpAuthUri);
                }
                case "reset-password" -> {
                    String identifier = resolveIdentifier();
                    String newPassword = requireEnv("ADMIN_PASSWORD");
                    resetPassword(identifier, newPassword);
                    System.out.println("Admin password updated and all sessions revoked.");
                }
                default -> throw new IllegalArgumentException("Unknown admin CLI command: " + command);
            }
        } catch (Exception ex) {
            System.err.println("Admin CLI failed: " + ex.getMessage());
            exitCode = 1;
        }

        int finalCode = exitCode;
        System.exit(SpringApplication.exit(context, () -> finalCode));
    }

    @Transactional
    public String createAdmin(String name, String phone, String email, String password) {
        String normalizedPhone = phone.trim();
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (!normalizedPhone.matches("^[0-9]{10}$")) {
            throw new IllegalArgumentException("ADMIN_PHONE must be a 10-digit number.");
        }
        if (normalizedEmail.isBlank() || !normalizedEmail.contains("@")) {
            throw new IllegalArgumentException("ADMIN_EMAIL must be a valid email.");
        }
        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException("ADMIN_PASSWORD must be at least 8 characters.");
        }
        if (userRepository.existsActiveByPhone(normalizedPhone)) {
            throw new IllegalStateException("Phone number is already registered.");
        }
        if (userRepository.existsActiveByEmail(normalizedEmail)) {
            throw new IllegalStateException("Email is already registered.");
        }

        Instant now = Instant.now();
        User admin = new User(name.trim(), normalizedPhone, normalizedEmail,
                passwordEncoder.encode(password), UserRole.ADMIN, false, now);
        userRepository.save(admin);

        String secret = totpService.generateBase32Secret();
        String encrypted = CryptoUtils.encryptAesGcm(secret, properties.decodedMfaEncryptionKey());
        userMfaRepository.save(new UserMfa(admin.getId(), encrypted, true, now));

        auditLogService.record(null, AuditAction.ADMIN_CREATED, admin.getId(), null,
                Map.of("via", "server_cli"), null);
        auditLogService.record(null, AuditAction.ADMIN_MFA_SETUP, admin.getId(), null,
                Map.of("method", "TOTP", "via", "server_cli"), null);

        return totpService.buildOtpAuthUri(normalizedEmail, secret);
    }

    @Transactional
    public String setupTotp(String identifier) {
        User admin = findAdmin(identifier);
        Instant now = Instant.now();
        String secret = totpService.generateBase32Secret();
        String encrypted = CryptoUtils.encryptAesGcm(secret, properties.decodedMfaEncryptionKey());

        UserMfa mfa = userMfaRepository.findByUserIdAndMethod(admin.getId(), "TOTP")
                .orElseGet(() -> new UserMfa(admin.getId(), encrypted, true, now));
        mfa.rotateSecret(encrypted, now);
        userMfaRepository.save(mfa);

        auditLogService.record(null, AuditAction.ADMIN_MFA_SETUP, admin.getId(), null,
                Map.of("method", "TOTP", "via", "server_cli"), null);
        return totpService.buildOtpAuthUri(admin.getEmail(), secret);
    }

    @Transactional
    public String resetTotp(String identifier) {
        User admin = findAdmin(identifier);
        Instant now = Instant.now();
        String secret = totpService.generateBase32Secret();
        String encrypted = CryptoUtils.encryptAesGcm(secret, properties.decodedMfaEncryptionKey());

        UserMfa mfa = userMfaRepository.findByUserIdAndMethod(admin.getId(), "TOTP")
                .orElseGet(() -> new UserMfa(admin.getId(), encrypted, true, now));
        mfa.rotateSecret(encrypted, now);
        userMfaRepository.save(mfa);

        refreshTokenService.revokeAllForUser(admin.getId(), now);
        auditLogService.record(null, AuditAction.ADMIN_MFA_RESET, admin.getId(), null,
                Map.of("method", "TOTP", "sessionsRevoked", true, "via", "server_cli"), null);
        return totpService.buildOtpAuthUri(admin.getEmail(), secret);
    }

    @Transactional
    public void resetPassword(String identifier, String newPassword) {
        if (newPassword == null || newPassword.length() < 8) {
            throw new IllegalArgumentException("ADMIN_PASSWORD must be at least 8 characters.");
        }
        User admin = findAdmin(identifier);
        Instant now = Instant.now();
        admin.changePassword(passwordEncoder.encode(newPassword), false, now);
        userRepository.save(admin);
        refreshTokenService.revokeAllForUser(admin.getId(), now);
        auditLogService.record(null, AuditAction.ADMIN_PASSWORD_RESET, admin.getId(), null,
                Map.of("sessionsRevoked", true, "via", "server_cli"), null);
    }

    private User findAdmin(String identifier) {
        String clean = identifier.trim();
        User user = (clean.contains("@")
                ? userRepository.findActiveByEmail(clean.toLowerCase(Locale.ROOT))
                : userRepository.findActiveByPhone(clean))
                .orElseThrow(() -> new IllegalStateException("Admin user not found."));
        if (user.getRole() != UserRole.ADMIN) {
            throw new IllegalStateException("Target user is not an ADMIN.");
        }
        return user;
    }

    private String resolveIdentifier() {
        String email = System.getenv("ADMIN_EMAIL");
        if (email != null && !email.isBlank()) {
            return email;
        }
        return requireEnv("ADMIN_PHONE");
    }

    private String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing environment variable: " + name);
        }
        return value;
    }
}
