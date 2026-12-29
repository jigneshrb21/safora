-- V1: Auth, users, tokens, OTP, MFA, and device tokens

CREATE TABLE users (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name                  TEXT        NOT NULL,
    phone                 TEXT,
    email                 TEXT,
    password_hash         TEXT        NOT NULL,
    role                  TEXT        NOT NULL,
    status                TEXT        NOT NULL DEFAULT 'ACTIVE',
    must_change_password  BOOLEAN     NOT NULL DEFAULT false,
    failed_login_attempts INTEGER     NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ,
    privacy_accepted_at   TIMESTAMPTZ,
    deleted_at            TIMESTAMPTZ,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_users_role CHECK (role IN ('CUSTOMER', 'STAFF', 'OWNER', 'ADMIN')),
    CONSTRAINT chk_users_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELETED')),
    CONSTRAINT chk_users_failed_login_attempts CHECK (failed_login_attempts >= 0),
    CONSTRAINT chk_users_phone_required CHECK (status = 'DELETED' OR phone IS NOT NULL),
    CONSTRAINT chk_users_email_required CHECK (status = 'DELETED' OR role = 'STAFF' OR email IS NOT NULL),
    CONSTRAINT chk_users_email_lowercase CHECK (email IS NULL OR email = lower(email))
);

CREATE UNIQUE INDEX uq_users_phone_active
    ON users (phone)
    WHERE status <> 'DELETED' AND phone IS NOT NULL;

CREATE UNIQUE INDEX uq_users_email_active
    ON users (email)
    WHERE status <> 'DELETED' AND email IS NOT NULL;

CREATE INDEX idx_users_role_status
    ON users (role, status);


CREATE TABLE refresh_tokens (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash     TEXT        NOT NULL,
    client_type    TEXT        NOT NULL,
    expires_at     TIMESTAMPTZ NOT NULL,
    revoked_at     TIMESTAMPTZ,
    replaced_by_id UUID        REFERENCES refresh_tokens(id) ON DELETE SET NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash),
    CONSTRAINT chk_refresh_tokens_client_type CHECK (client_type IN ('WEB', 'MOBILE'))
);

CREATE INDEX idx_refresh_tokens_user_active
    ON refresh_tokens (user_id, expires_at)
    WHERE revoked_at IS NULL;

CREATE INDEX idx_refresh_tokens_expires_at
    ON refresh_tokens (expires_at);


CREATE TABLE otp_challenges (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    phone        TEXT        NOT NULL,
    purpose      TEXT        NOT NULL,
    code_hash    TEXT        NOT NULL,
    attempts     INTEGER     NOT NULL DEFAULT 0,
    max_attempts INTEGER     NOT NULL DEFAULT 5,
    expires_at   TIMESTAMPTZ NOT NULL,
    consumed_at  TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_otp_challenges_purpose CHECK (purpose IN ('PHONE_VERIFY', 'LOGIN', 'PASSWORD_RESET')),
    CONSTRAINT chk_otp_challenges_attempts CHECK (attempts >= 0 AND max_attempts > 0)
);

CREATE INDEX idx_otp_challenges_phone_purpose
    ON otp_challenges (phone, purpose, created_at DESC);

CREATE INDEX idx_otp_challenges_expires_at
    ON otp_challenges (expires_at);


CREATE TABLE user_mfa (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    method           TEXT        NOT NULL DEFAULT 'TOTP',
    secret_encrypted TEXT        NOT NULL,
    enabled          BOOLEAN     NOT NULL DEFAULT false,
    verified_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_user_mfa_user_method UNIQUE (user_id, method),
    CONSTRAINT chk_user_mfa_method CHECK (method IN ('TOTP'))
);


CREATE TABLE device_tokens (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    push_token TEXT        NOT NULL,
    platform   TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_device_tokens_push_token UNIQUE (push_token),
    CONSTRAINT chk_device_tokens_platform CHECK (platform IN ('ANDROID', 'IOS', 'WEB'))
);

CREATE INDEX idx_device_tokens_user
    ON device_tokens (user_id);
