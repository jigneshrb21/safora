-- V4: Append-only security audit log for staff changes and admin MFA lifecycle

CREATE TABLE audit_log (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id       UUID        REFERENCES users(id) ON DELETE SET NULL,
    action         TEXT        NOT NULL,
    target_user_id UUID        REFERENCES users(id) ON DELETE SET NULL,
    shop_id        UUID        REFERENCES shops(id) ON DELETE SET NULL,
    metadata       JSONB,
    ip_address     TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_audit_log_action CHECK (action IN (
        'STAFF_CREATED',
        'STAFF_PASSWORD_RESET',
        'STAFF_DEACTIVATED',
        'STAFF_REACTIVATED',
        'ADMIN_CREATED',
        'ADMIN_MFA_SETUP',
        'ADMIN_MFA_RESET'
    ))
);

CREATE INDEX idx_audit_log_target_user
    ON audit_log (target_user_id, created_at DESC);

CREATE INDEX idx_audit_log_action_created
    ON audit_log (action, created_at DESC);

CREATE INDEX idx_audit_log_actor
    ON audit_log (actor_id, created_at DESC)
    WHERE actor_id IS NOT NULL;
