-- V3: Customer vehicles, daily token counters, bookings, and append-only booking events

CREATE TABLE vehicles (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id  UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    vehicle_type TEXT        NOT NULL,
    number       TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_vehicles_customer_number UNIQUE (customer_id, number),
    CONSTRAINT chk_vehicles_type CHECK (vehicle_type IN ('BIKE', 'HATCHBACK', 'SEDAN', 'SUV')),
    CONSTRAINT chk_vehicles_number_normalized CHECK (number = upper(btrim(number)) AND length(number) > 0)
);

CREATE INDEX idx_vehicles_customer
    ON vehicles (customer_id);


CREATE TABLE shop_daily_counters (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id          UUID        NOT NULL REFERENCES shops(id) ON DELETE CASCADE,
    service_date_ist DATE        NOT NULL,
    online_seq       INTEGER     NOT NULL DEFAULT 0,
    walkin_seq       INTEGER     NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_shop_daily_counters UNIQUE (shop_id, service_date_ist),
    CONSTRAINT chk_shop_daily_counters_seq CHECK (online_seq >= 0 AND walkin_seq >= 0)
);


CREATE TABLE bookings (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id              UUID        NOT NULL REFERENCES shops(id) ON DELETE RESTRICT,
    customer_id          UUID        REFERENCES users(id) ON DELETE SET NULL,
    guest_name           TEXT,
    guest_phone          TEXT,
    service_id           UUID        NOT NULL REFERENCES services(id) ON DELETE RESTRICT,
    vehicle_type         TEXT        NOT NULL,
    vehicle_number       TEXT        NOT NULL,
    source               TEXT        NOT NULL,
    token                TEXT,
    token_date_ist       DATE,
    slot_start           TIMESTAMPTZ NOT NULL,
    slot_end             TIMESTAMPTZ NOT NULL,
    status               TEXT        NOT NULL,
    price_paise          INTEGER     NOT NULL,
    duration_min         INTEGER     NOT NULL,
    start_code_encrypted TEXT,
    start_code_attempts  INTEGER     NOT NULL DEFAULT 0,
    start_code_bypassed  BOOLEAN     NOT NULL DEFAULT false,
    tracking_token_hash  TEXT,
    request_expires_at   TIMESTAMPTZ,
    accepted_at          TIMESTAMPTZ,
    arrived_at           TIMESTAMPTZ,
    started_at           TIMESTAMPTZ,
    finished_at          TIMESTAMPTZ,
    paid_at              TIMESTAMPTZ,
    paid_mode            TEXT,
    cancelled_by_id      UUID        REFERENCES users(id) ON DELETE SET NULL,
    cancel_reason        TEXT,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_bookings_vehicle_type CHECK (vehicle_type IN ('BIKE', 'HATCHBACK', 'SEDAN', 'SUV')),
    CONSTRAINT chk_bookings_vehicle_number CHECK (vehicle_number = upper(btrim(vehicle_number)) AND length(vehicle_number) > 0),
    CONSTRAINT chk_bookings_source CHECK (source IN ('ONLINE', 'QR_WALK_IN', 'STAFF_WALK_IN')),
    CONSTRAINT chk_bookings_status CHECK (status IN (
        'REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING', 'DONE', 'PAID', 'REJECTED', 'CANCELLED', 'NO_SHOW'
    )),
    CONSTRAINT chk_bookings_paid_mode CHECK (paid_mode IS NULL OR paid_mode IN ('CASH', 'UPI', 'CARD', 'OTHER')),
    CONSTRAINT chk_bookings_paid_fields CHECK (status <> 'PAID' OR (paid_mode IS NOT NULL AND paid_at IS NOT NULL)),
    CONSTRAINT chk_bookings_price_duration CHECK (price_paise >= 0 AND duration_min > 0),
    CONSTRAINT chk_bookings_slot_order CHECK (slot_end > slot_start),
    CONSTRAINT chk_bookings_start_code_attempts CHECK (start_code_attempts BETWEEN 0 AND 5),
    CONSTRAINT chk_bookings_online_customer CHECK (source <> 'ONLINE' OR customer_id IS NOT NULL),
    CONSTRAINT chk_bookings_qr_fields CHECK (
        source <> 'QR_WALK_IN' OR (guest_phone IS NOT NULL AND tracking_token_hash IS NOT NULL)
    ),
    CONSTRAINT chk_bookings_staff_no_start_code CHECK (source <> 'STAFF_WALK_IN' OR start_code_encrypted IS NULL),
    CONSTRAINT chk_bookings_start_code_cleared CHECK (
        status NOT IN ('WASHING', 'DONE', 'PAID', 'REJECTED', 'CANCELLED', 'NO_SHOW')
        OR start_code_encrypted IS NULL
    )
);

CREATE UNIQUE INDEX uq_bookings_token_daily
    ON bookings (shop_id, token_date_ist, token)
    WHERE token IS NOT NULL;

CREATE UNIQUE INDEX uq_bookings_tracking_token
    ON bookings (tracking_token_hash)
    WHERE tracking_token_hash IS NOT NULL;

CREATE UNIQUE INDEX uq_bookings_pending_qr_phone
    ON bookings (shop_id, guest_phone)
    WHERE source = 'QR_WALK_IN' AND status = 'REQUESTED';

CREATE INDEX idx_bookings_capacity
    ON bookings (shop_id, slot_start, slot_end)
    WHERE status IN ('ACCEPTED', 'WAITING', 'WASHING')
       OR (status = 'REQUESTED' AND source = 'ONLINE');

CREATE INDEX idx_bookings_shop_queue
    ON bookings (shop_id, status, slot_start, accepted_at);

CREATE INDEX idx_bookings_customer_created
    ON bookings (customer_id, created_at DESC)
    WHERE customer_id IS NOT NULL;

CREATE INDEX idx_bookings_requested_expiry
    ON bookings (request_expires_at)
    WHERE status = 'REQUESTED';

CREATE INDEX idx_bookings_shop_paid_at
    ON bookings (shop_id, paid_at)
    WHERE status = 'PAID';


-- Append-only: no updated_at column
CREATE TABLE booking_events (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id  UUID        NOT NULL REFERENCES bookings(id) ON DELETE RESTRICT,
    from_status TEXT,
    to_status   TEXT        NOT NULL,
    event_type  TEXT        NOT NULL DEFAULT 'STATUS_CHANGE',
    actor_id    UUID        REFERENCES users(id) ON DELETE SET NULL,
    note        TEXT,
    metadata    JSONB,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_booking_events_type CHECK (
        event_type IN ('CREATED', 'STATUS_CHANGE', 'AUTO_REJECTED', 'START_CODE_BYPASSED', 'VEHICLE_CORRECTED')
    )
);

CREATE INDEX idx_booking_events_booking
    ON booking_events (booking_id, created_at);
