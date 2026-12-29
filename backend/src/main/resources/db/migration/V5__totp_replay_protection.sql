-- V5: Track last accepted TOTP time step to prevent code replay within the validity window

ALTER TABLE user_mfa
    ADD COLUMN last_used_step BIGINT;
