package com.safora.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_mfa")
public class UserMfa {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "method", nullable = false)
    private String method;

    @Column(name = "secret_encrypted", nullable = false)
    private String secretEncrypted;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "last_used_step")
    private Long lastUsedStep;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserMfa() {
    }

    public UserMfa(UUID userId, String secretEncrypted, boolean enabled, Instant now) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.method = "TOTP";
        this.secretEncrypted = secretEncrypted;
        this.enabled = enabled;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void rotateSecret(String newSecretEncrypted, Instant now) {
        this.secretEncrypted = newSecretEncrypted;
        this.enabled = true;
        this.verifiedAt = null;
        this.lastUsedStep = null;
        this.updatedAt = now;
    }

    public void markStepUsed(long step, Instant now) {
        this.enabled = true;
        this.verifiedAt = now;
        this.lastUsedStep = step;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getMethod() { return method; }
    public String getSecretEncrypted() { return secretEncrypted; }
    public boolean isEnabled() { return enabled; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public Long getLastUsedStep() { return lastUsedStep; }
}
