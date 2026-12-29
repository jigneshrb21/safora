-- V2: Shops, staff, hours, photos, documents, services, prices, approvals, and fees

CREATE TABLE shops (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   UUID             NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    name       TEXT             NOT NULL,
    phone      TEXT             NOT NULL,
    address    TEXT             NOT NULL,
    city       TEXT             NOT NULL,
    pin_code   TEXT             NOT NULL,
    latitude   DOUBLE PRECISION NOT NULL,
    longitude  DOUBLE PRECISION NOT NULL,
    bays       INTEGER          NOT NULL,
    shop_type  TEXT             NOT NULL,
    status     TEXT             NOT NULL DEFAULT 'PENDING',
    open_state TEXT             NOT NULL DEFAULT 'OPEN',
    gstin      TEXT,
    created_at TIMESTAMPTZ      NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ      NOT NULL DEFAULT now(),

    CONSTRAINT chk_shops_bays CHECK (bays >= 1),
    CONSTRAINT chk_shops_latitude CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT chk_shops_longitude CHECK (longitude BETWEEN -180 AND 180),
    CONSTRAINT chk_shops_type CHECK (shop_type IN ('BIKE', 'CAR', 'BOTH')),
    CONSTRAINT chk_shops_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED')),
    CONSTRAINT chk_shops_open_state CHECK (open_state IN ('OPEN', 'BUSY', 'CLOSED')),
    CONSTRAINT chk_shops_pin_code CHECK (pin_code ~ '^[0-9]{6}$')
);

CREATE INDEX idx_shops_owner
    ON shops (owner_id);

CREATE INDEX idx_shops_status
    ON shops (status);

CREATE INDEX idx_shops_approved_pin
    ON shops (pin_code)
    WHERE status = 'APPROVED';

CREATE INDEX idx_shops_approved_geo
    ON shops (latitude, longitude)
    WHERE status = 'APPROVED';


CREATE TABLE shop_staff (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id    UUID        NOT NULL REFERENCES shops(id) ON DELETE CASCADE,
    user_id    UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    active     BOOLEAN     NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_shop_staff_shop_user UNIQUE (shop_id, user_id)
);

CREATE UNIQUE INDEX uq_shop_staff_user_one_active
    ON shop_staff (user_id)
    WHERE active = true;


CREATE TABLE shop_hours (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id    UUID        NOT NULL REFERENCES shops(id) ON DELETE CASCADE,
    weekday    SMALLINT    NOT NULL,
    opens_at   TIME,
    closes_at  TIME,
    closed     BOOLEAN     NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_shop_hours_shop_weekday UNIQUE (shop_id, weekday),
    CONSTRAINT chk_shop_hours_weekday CHECK (weekday BETWEEN 1 AND 7),
    CONSTRAINT chk_shop_hours_times CHECK (
        closed = true OR (opens_at IS NOT NULL AND closes_at IS NOT NULL AND closes_at > opens_at)
    )
);


CREATE TABLE shop_photos (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id              UUID        NOT NULL REFERENCES shops(id) ON DELETE CASCADE,
    kind                 TEXT        NOT NULL,
    cloudinary_public_id TEXT        NOT NULL,
    url                  TEXT        NOT NULL,
    mime_type            TEXT,
    size_bytes           INTEGER,
    sort_order           INTEGER     NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_shop_photos_public_id UNIQUE (cloudinary_public_id),
    CONSTRAINT chk_shop_photos_kind CHECK (kind IN ('FRONT', 'GALLERY')),
    CONSTRAINT chk_shop_photos_size CHECK (size_bytes IS NULL OR size_bytes > 0)
);

CREATE UNIQUE INDEX uq_shop_photos_front
    ON shop_photos (shop_id)
    WHERE kind = 'FRONT';

CREATE INDEX idx_shop_photos_shop_order
    ON shop_photos (shop_id, sort_order);


-- Private verification documents; never store Aadhaar numbers or public URLs
CREATE TABLE shop_documents (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id              UUID        NOT NULL REFERENCES shops(id) ON DELETE CASCADE,
    kind                 TEXT        NOT NULL,
    cloudinary_public_id TEXT        NOT NULL,
    mime_type            TEXT,
    size_bytes           INTEGER,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_shop_documents_public_id UNIQUE (cloudinary_public_id),
    CONSTRAINT chk_shop_documents_kind CHECK (kind IN ('ADDRESS_PROOF', 'OWNER_ID', 'GST_PROOF')),
    CONSTRAINT chk_shop_documents_size CHECK (size_bytes IS NULL OR size_bytes > 0)
);

CREATE INDEX idx_shop_documents_shop_kind
    ON shop_documents (shop_id, kind);


CREATE TABLE services (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id     UUID        NOT NULL REFERENCES shops(id) ON DELETE CASCADE,
    name        TEXT        NOT NULL,
    type        TEXT        NOT NULL,
    description TEXT,
    active      BOOLEAN     NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_services_type CHECK (type IN ('BIKE_WASH', 'CAR_NORMAL', 'CAR_PREMIUM', 'CUSTOM'))
);

CREATE INDEX idx_services_shop_active
    ON services (shop_id)
    WHERE active = true;

CREATE UNIQUE INDEX uq_services_standard_per_shop
    ON services (shop_id, type)
    WHERE type IN ('BIKE_WASH', 'CAR_NORMAL', 'CAR_PREMIUM') AND active = true;


CREATE TABLE service_prices (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    service_id   UUID        NOT NULL REFERENCES services(id) ON DELETE CASCADE,
    vehicle_type TEXT        NOT NULL,
    price_paise  INTEGER     NOT NULL,
    duration_min INTEGER     NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_service_prices_service_vehicle UNIQUE (service_id, vehicle_type),
    CONSTRAINT chk_service_prices_vehicle CHECK (vehicle_type IN ('BIKE', 'HATCHBACK', 'SEDAN', 'SUV')),
    CONSTRAINT chk_service_prices_price CHECK (price_paise >= 0),
    CONSTRAINT chk_service_prices_duration CHECK (duration_min > 0)
);


-- Append-only: no updated_at column
CREATE TABLE approvals (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id    UUID        NOT NULL REFERENCES shops(id) ON DELETE RESTRICT,
    admin_id   UUID        NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    decision   TEXT        NOT NULL,
    reason     TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_approvals_decision CHECK (decision IN ('APPROVED', 'REJECTED', 'SUSPENDED', 'REINSTATED')),
    CONSTRAINT chk_approvals_reason CHECK (
        decision NOT IN ('REJECTED', 'SUSPENDED') OR (reason IS NOT NULL AND length(btrim(reason)) > 0)
    )
);

CREATE INDEX idx_approvals_shop
    ON approvals (shop_id, created_at DESC);


CREATE TABLE shop_fees (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shop_id      UUID        NOT NULL REFERENCES shops(id) ON DELETE RESTRICT,
    admin_id     UUID        NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    amount_paise INTEGER     NOT NULL,
    valid_from   TIMESTAMPTZ NOT NULL,
    valid_to     TIMESTAMPTZ NOT NULL,
    reference    TEXT,
    note         TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_shop_fees_amount CHECK (amount_paise >= 0),
    CONSTRAINT chk_shop_fees_window CHECK (valid_to > valid_from)
);

CREATE INDEX idx_shop_fees_active_lookup
    ON shop_fees (shop_id, valid_from, valid_to);
