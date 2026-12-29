# Safora Database Schema

PostgreSQL (Neon) schema managed with Flyway migrations. Aligned with [blueprint.md](file:///c:/dev/safora/docs/blueprint.md) (v2).

## Global Conventions
- **Primary keys:** `UUID` (`gen_random_uuid()` via `pgcrypto` or application-generated UUIDv7/v4).
- **Timestamps:** `TIMESTAMPTZ` stored in UTC; converted to IST (`Asia/Kolkata`) at presentation and for daily token counters.
- **Mutable vs. append-only:** All mutable tables have `created_at` and `updated_at`. Append-only tables (`booking_events`, `approvals`, `audit_log`) have `created_at` only and no `updated_at`.
- **Money:** `BIGINT` or `INTEGER` stored in **paise** (INR × 100). All prices are **GST-inclusive** in v1.
- **Enums:** Enforced via `TEXT` + `CHECK` constraints (easier to evolve with Flyway than PostgreSQL `ENUM` types).
- **Account deletion:** Users are soft-deleted (`status = 'DELETED'`) and PII is anonymized; `bookings` history is retained.
- **Sensitive data:** **Never store Aadhaar numbers.** Store encrypted TOTP secrets (`MFA_ENCRYPTION_KEY`), encrypted 4-digit start codes (`START_CODE_KEY`, so customers can view them until washing starts while owners/staff never see them), hashed passwords, hashed refresh tokens, hashed OTPs, and hashed QR tracking tokens.

## Enum Values
| Field | Allowed values |
|---|---|
| `users.role` | `CUSTOMER`, `STAFF`, `OWNER`, `ADMIN` |
| `users.status` | `ACTIVE`, `SUSPENDED`, `DELETED` |
| `otp_challenges.purpose` | `PHONE_VERIFY`, `LOGIN`, `PASSWORD_RESET` |
| `user_mfa.method` | `TOTP` |
| `shops.shop_type` | `BIKE`, `CAR`, `BOTH` |
| `shops.status` | `PENDING`, `APPROVED`, `REJECTED`, `SUSPENDED` |
| `shops.open_state` | `OPEN`, `BUSY`, `CLOSED` |
| `shop_photos.kind` | `FRONT`, `GALLERY` |
| `shop_documents.kind` | `ADDRESS_PROOF`, `OWNER_ID`, `GST_PROOF` |
| `services.type` | `BIKE_WASH`, `CAR_NORMAL`, `CAR_PREMIUM`, `CUSTOM` |
| `vehicle_type` (shared) | `BIKE`, `HATCHBACK`, `SEDAN`, `SUV` |
| `bookings.source` | `ONLINE`, `QR_WALK_IN`, `STAFF_WALK_IN` |
| `bookings.status` | `REQUESTED`, `ACCEPTED`, `WAITING`, `WASHING`, `DONE`, `PAID`, `REJECTED`, `CANCELLED`, `NO_SHOW` |
| `bookings.paid_mode` | `CASH`, `UPI`, `CARD`, `OTHER` |
| `booking_events.event_type` | `CREATED`, `STATUS_CHANGE`, `AUTO_REJECTED`, `START_CODE_BYPASSED`, `VEHICLE_CORRECTED` |
| `approvals.decision` | `APPROVED`, `REJECTED`, `SUSPENDED`, `REINSTATED` |
| `device_tokens.platform` | `ANDROID`, `IOS`, `WEB` |
| `audit_log.action` | `STAFF_CREATED`, `STAFF_PASSWORD_RESET`, `STAFF_DEACTIVATED`, `STAFF_REACTIVATED`, `ADMIN_CREATED`, `ADMIN_MFA_SETUP`, `ADMIN_MFA_RESET`, `ADMIN_PASSWORD_RESET`, `SHOP_REAPPROVAL_REQUIRED` |

---

## ER Diagram

```mermaid
erDiagram
    users ||--o{ refresh_tokens : has
    users ||--o| user_mfa : configures
    users ||--o{ shops : owns
    users ||--o{ shop_staff : assigned_to
    users ||--o{ vehicles : saves
    users ||--o{ bookings : books
    users ||--o{ booking_events : acts_in
    users ||--o{ approvals : decides
    users ||--o{ shop_fees : records
    users ||--o{ device_tokens : registers
    users ||--o{ audit_log : acts_in
    users ||--o{ audit_log : targeted_by

    shops ||--o{ audit_log : scoped_to

    shops ||--o{ shop_staff : employs
    shops ||--o{ shop_hours : schedules
    shops ||--o{ shop_photos : displays
    shops ||--o{ shop_documents : submits
    shops ||--o{ services : offers
    shops ||--o{ shop_daily_counters : tracks
    shops ||--o{ bookings : receives
    shops ||--o{ approvals : reviewed_by
    shops ||--o{ shop_fees : billed_with

    services ||--o{ service_prices : priced_by
    services ||--o{ bookings : selected_in

    bookings ||--o{ booking_events : logs

    refresh_tokens }o--o| refresh_tokens : rotates_to
```

---

## Tables

### 1. `users`
Accounts for customers, shop staff, shop owners, and admins.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `name` | `TEXT` | NO | — | Anonymized to `'Deleted User'` on account deletion |
| `phone` | `TEXT` | YES | — | 10-digit Indian mobile; required for everyone except deleted accounts (`NULL` when anonymized) |
| `email` | `TEXT` | YES | — | Lowercased email; required for `CUSTOMER`, `OWNER`, and `ADMIN`; optional for `STAFF`; `NULL` when anonymized |
| `password_hash` | `TEXT` | NO | — | BCrypt hash (randomized/invalidated on deletion) |
| `role` | `TEXT` | NO | — | `CUSTOMER`, `STAFF`, `OWNER`, `ADMIN` |
| `status` | `TEXT` | NO | `'ACTIVE'` | `ACTIVE`, `SUSPENDED`, `DELETED` |
| `must_change_password` | `BOOLEAN` | NO | `false` | `true` for newly created staff accounts |
| `failed_login_attempts` | `INTEGER` | NO | `0` | Reset to `0` on successful login |
| `locked_until` | `TIMESTAMPTZ` | YES | — | Persisted login lockout expiry |
| `privacy_accepted_at` | `TIMESTAMPTZ` | YES | — | Timestamp of privacy notice acceptance |
| `deleted_at` | `TIMESTAMPTZ` | YES | — | Set when anonymized (`status = 'DELETED'`) |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `CHECK (role IN ('CUSTOMER', 'STAFF', 'OWNER', 'ADMIN'))`
  - `CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELETED'))`
  - `CHECK (failed_login_attempts >= 0)`
  - `CHECK (status = 'DELETED' OR phone IS NOT NULL)` (phone required for all active/suspended users)
  - `CHECK (status = 'DELETED' OR role = 'STAFF' OR email IS NOT NULL)` (email required for `CUSTOMER`, `OWNER`, and `ADMIN`; optional for `STAFF`)
  - `CHECK (email IS NULL OR email = lower(email))`
- **Indexes:**
  - `uq_users_phone_active`: `UNIQUE (phone) WHERE status <> 'DELETED' AND phone IS NOT NULL`
  - `uq_users_email_active`: `UNIQUE (email) WHERE status <> 'DELETED' AND email IS NOT NULL`
  - `idx_users_role_status`: `(role, status)`

---

### 2. `refresh_tokens`
Revocable hashed refresh tokens (supports web `HttpOnly` cookie and mobile Expo SecureStore rotation).

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `user_id` | `UUID` | NO | — | FK → `users(id)` |
| `token_hash` | `TEXT` | NO | — | SHA-256 hash of opaque refresh token |
| `client_type` | `TEXT` | NO | — | `WEB`, `MOBILE` |
| `expires_at` | `TIMESTAMPTZ` | NO | — | Expiry timestamp |
| `revoked_at` | `TIMESTAMPTZ` | YES | — | Set on logout, rotation, password change, or deletion |
| `replaced_by_id` | `UUID` | YES | — | FK → `refresh_tokens(id)` for rotation chain |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (user_id) REFERENCES users(id) ON DELETE CASCADE`
  - `FK (replaced_by_id) REFERENCES refresh_tokens(id) ON DELETE SET NULL`
  - `UNIQUE (token_hash)`
  - `CHECK (client_type IN ('WEB', 'MOBILE'))`
- **Indexes:**
  - `idx_refresh_tokens_user_active`: `(user_id, expires_at) WHERE revoked_at IS NULL`
  - `idx_refresh_tokens_expires_at`: `(expires_at)` (for cleanup job)

---

### 3. `otp_challenges`
Persisted OTP verification challenges (delivery behind provider interface; dummy OTP disabled in production).

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `phone` | `TEXT` | NO | — | 10-digit target mobile |
| `purpose` | `TEXT` | NO | — | `PHONE_VERIFY`, `LOGIN`, `PASSWORD_RESET` |
| `code_hash` | `TEXT` | NO | — | Hashed OTP code |
| `attempts` | `INTEGER` | NO | `0` | Failed verification tries |
| `max_attempts` | `INTEGER` | NO | `5` | Max allowed tries |
| `expires_at` | `TIMESTAMPTZ` | NO | — | Challenge expiry |
| `consumed_at` | `TIMESTAMPTZ` | YES | — | Set once verified |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `CHECK (purpose IN ('PHONE_VERIFY', 'LOGIN', 'PASSWORD_RESET'))`
  - `CHECK (attempts >= 0 AND max_attempts > 0)`
- **Indexes:**
  - `idx_otp_challenges_phone_purpose`: `(phone, purpose, created_at DESC)`
  - `idx_otp_challenges_expires_at`: `(expires_at)` (for cleanup job)

---

### 4. `user_mfa`
TOTP two-step login settings (required for `ADMIN` accounts). Initial setup and lost-device resets are performed via the server command.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `user_id` | `UUID` | NO | — | FK → `users(id)` |
| `method` | `TEXT` | NO | `'TOTP'` | `TOTP` |
| `secret_encrypted` | `TEXT` | NO | — | Encrypted using `MFA_ENCRYPTION_KEY` env var |
| `enabled` | `BOOLEAN` | NO | `false` | `true` once first TOTP code is verified |
| `verified_at` | `TIMESTAMPTZ` | YES | — | Timestamp of TOTP verification |
| `last_used_step` | `BIGINT` | YES | — | Last accepted 30-second TOTP time step (prevents replay; cleared on reset) |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `UNIQUE (user_id, method)`
  - `FK (user_id) REFERENCES users(id) ON DELETE CASCADE`
  - `CHECK (method IN ('TOTP'))`

---

### 5. `shops`
Registered wash shops.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `owner_id` | `UUID` | NO | — | FK → `users(id)` |
| `name` | `TEXT` | NO | — | Display name |
| `phone` | `TEXT` | NO | — | Shop contact phone shown on Shop details ("call") |
| `address` | `TEXT` | NO | — | Full street address |
| `city` | `TEXT` | NO | — | City name |
| `pin_code` | `TEXT` | NO | — | 6-digit Indian PIN code |
| `latitude` | `DOUBLE PRECISION` | NO | — | Map pin latitude (-90 to 90) |
| `longitude` | `DOUBLE PRECISION` | NO | — | Map pin longitude (-180 to 180) |
| `bays` | `INTEGER` | NO | — | Number of concurrent washing bays (`>= 1`) |
| `shop_type` | `TEXT` | NO | — | `BIKE`, `CAR`, `BOTH` (drives mandatory rate validation) |
| `status` | `TEXT` | NO | `'PENDING'` | `PENDING`, `APPROVED`, `REJECTED`, `SUSPENDED` |
| `open_state` | `TEXT` | NO | `'OPEN'` | `OPEN`, `BUSY` (blocks new online bookings; allows QR and staff walk-ins), `CLOSED` (blocks new requests only; staff may accept/reject existing requests and finish queue) |
| `gstin` | `TEXT` | YES | — | Optional GSTIN (uppercase 15-char) |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (owner_id) REFERENCES users(id) ON DELETE RESTRICT`
  - `CHECK (bays >= 1)`
  - `CHECK (latitude BETWEEN -90 AND 90)`
  - `CHECK (longitude BETWEEN -180 AND 180)`
  - `CHECK (shop_type IN ('BIKE', 'CAR', 'BOTH'))`
  - `CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED'))`
  - `CHECK (open_state IN ('OPEN', 'BUSY', 'CLOSED'))`
  - `CHECK (pin_code ~ '^[0-9]{6}$')`
- **Indexes:**
  - `idx_shops_owner`: `(owner_id)`
  - `idx_shops_status`: `(status)`
  - `idx_shops_approved_pin`: `(pin_code) WHERE status = 'APPROVED'`
  - `idx_shops_approved_geo`: `(latitude, longitude) WHERE status = 'APPROVED'`

---

### 6. `shop_staff`
Links staff user accounts to a shop. Each staff user can have at most **one active shop**.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `user_id` | `UUID` | NO | — | FK → `users(id)` |
| `active` | `BOOLEAN` | NO | `true` | `false` deactivates staff access |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE CASCADE`
  - `FK (user_id) REFERENCES users(id) ON DELETE CASCADE`
  - `UNIQUE (shop_id, user_id)`
- **Indexes:**
  - `uq_shop_staff_user_one_active`: `UNIQUE (user_id) WHERE active = true` (at most one active shop per staff user)

---

### 7. `shop_hours`
Weekly opening schedule per shop (IST local wall-clock times).

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `weekday` | `SMALLINT` | NO | — | ISO weekday: `1` = Monday ... `7` = Sunday |
| `opens_at` | `TIME` | YES | — | Local IST opening time (`NULL` if `closed = true`) |
| `closes_at` | `TIME` | YES | — | Local IST closing time (`NULL` if `closed = true`) |
| `closed` | `BOOLEAN` | NO | `false` | Shop closed all day |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE CASCADE`
  - `UNIQUE (shop_id, weekday)`
  - `CHECK (weekday BETWEEN 1 AND 7)`
  - `CHECK (closed = true OR (opens_at IS NOT NULL AND closes_at IS NOT NULL AND closes_at > opens_at))`

---

### 8. `shop_photos`
Public shop images uploaded via ImageKit V2 JWT-signed uploads.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `kind` | `TEXT` | NO | — | `FRONT` (required for submission; replaceable, not deletable when `APPROVED`), `GALLERY` |
| `imagekit_file_id` | `TEXT` | NO | — | ImageKit file ID used for server-side verification and deletion |
| `file_path` | `TEXT` | NO | — | Relative ImageKit path strictly under `/shops/{shop_id}/photos/` |
| `url` | `TEXT` | NO | — | Public HTTPS ImageKit delivery URL |
| `mime_type` | `TEXT` | YES | — | `image/jpeg`, `image/png`, `image/webp` |
| `size_bytes` | `INTEGER` | YES | — | File size validated server-side (`<= 5 MB`) |
| `sort_order` | `INTEGER` | NO | `0` | Display ordering |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE CASCADE`
  - `UNIQUE (imagekit_file_id)`
  - `CHECK (kind IN ('FRONT', 'GALLERY'))`
  - `CHECK (size_bytes IS NULL OR size_bytes > 0)`
- **Indexes:**
  - `uq_shop_photos_front`: `UNIQUE (shop_id) WHERE kind = 'FRONT'` (at most one front photo per shop)
  - `idx_shop_photos_shop_order`: `(shop_id, sort_order)`

---

### 9. `shop_documents`
Private verification documents stored as private ImageKit files (`isPrivateFile = true`). Visible **only to admins and the owning shop** via short-lived signed links. **Never store Aadhaar numbers.**

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `kind` | `TEXT` | NO | — | `ADDRESS_PROOF` (required; replaceable, not deletable when `APPROVED`; replacing sets `APPROVED` → `PENDING`), `OWNER_ID` (optional), `GST_PROOF` (optional) |
| `imagekit_file_id` | `TEXT` | NO | — | Private ImageKit file ID used for server-side verification and deletion |
| `file_path` | `TEXT` | NO | — | Relative ImageKit path strictly under `/shops/{shop_id}/documents/` |
| `mime_type` | `TEXT` | YES | — | `application/pdf`, `image/jpeg`, `image/png` |
| `size_bytes` | `INTEGER` | YES | — | File size validated server-side (`<= 5 MB`) |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE CASCADE`
  - `UNIQUE (imagekit_file_id)`
  - `CHECK (kind IN ('ADDRESS_PROOF', 'OWNER_ID', 'GST_PROOF'))`
  - `CHECK (size_bytes IS NULL OR size_bytes > 0)`
- **Indexes:**
  - `idx_shop_documents_shop_kind`: `(shop_id, kind)`

*(Note: no public `url` column is stored here so private assets are never accidentally exposed in API payloads; signed URLs are generated on demand for admins only.)*

---

### 10. `services`
Wash services offered by a shop.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `name` | `TEXT` | NO | — | Display name (e.g., `"Normal Wash"`, `"Foam Polish"`) |
| `type` | `TEXT` | NO | — | `BIKE_WASH`, `CAR_NORMAL`, `CAR_PREMIUM`, `CUSTOM` |
| `description` | `TEXT` | YES | — | Optional service details |
| `active` | `BOOLEAN` | NO | `true` | `false` hides from new bookings while preserving history |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE CASCADE`
  - `CHECK (type IN ('BIKE_WASH', 'CAR_NORMAL', 'CAR_PREMIUM', 'CUSTOM'))`
- **Indexes:**
  - `idx_services_shop_active`: `(shop_id) WHERE active = true`
  - `uq_services_standard_per_shop`: `UNIQUE (shop_id, type) WHERE type IN ('BIKE_WASH', 'CAR_NORMAL', 'CAR_PREMIUM') AND active = true`

---

### 11. `service_prices`
Price (GST-inclusive paise) and duration (minutes) per service and vehicle type.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `service_id` | `UUID` | NO | — | FK → `services(id)` |
| `vehicle_type` | `TEXT` | NO | — | `BIKE`, `HATCHBACK`, `SEDAN`, `SUV` |
| `price_paise` | `INTEGER` | NO | — | GST-inclusive price in paise (`>= 0`) |
| `duration_min` | `INTEGER` | NO | — | Bay duration in minutes (`> 0`) |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (service_id) REFERENCES services(id) ON DELETE CASCADE`
  - `UNIQUE (service_id, vehicle_type)`
  - `CHECK (vehicle_type IN ('BIKE', 'HATCHBACK', 'SEDAN', 'SUV'))`
  - `CHECK (price_paise >= 0)`
  - `CHECK (duration_min > 0)`
- **Application-enforced rules:**
  - `services.type = 'BIKE_WASH'` → only `vehicle_type = 'BIKE'`.
  - `services.type IN ('CAR_NORMAL', 'CAR_PREMIUM')` → only `vehicle_type IN ('HATCHBACK', 'SEDAN', 'SUV')`.
  - `services.type = 'CUSTOM'` → any `vehicle_type` the shop serves (`BIKE` for `BIKE`; `HATCHBACK`/`SEDAN`/`SUV` for `CAR`; any for `BOTH`).
  - Mandatory rates before shop submission/approval:
    - `shop_type = 'BIKE'`: `BIKE_WASH` (`BIKE`).
    - `shop_type = 'CAR'`: `CAR_NORMAL` & `CAR_PREMIUM` for `HATCHBACK`, `SEDAN`, `SUV` (6 rows).
    - `shop_type = 'BOTH'`: both sets (7 rows).

---

### 12. `vehicles`
Saved vehicles for customer accounts.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `customer_id` | `UUID` | NO | — | FK → `users(id)` |
| `vehicle_type` | `TEXT` | NO | — | `BIKE`, `HATCHBACK`, `SEDAN`, `SUV` |
| `number` | `TEXT` | NO | — | Registration number, stored uppercase & trimmed |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (customer_id) REFERENCES users(id) ON DELETE CASCADE`
  - `UNIQUE (customer_id, number)`
  - `CHECK (vehicle_type IN ('BIKE', 'HATCHBACK', 'SEDAN', 'SUV'))`
  - `CHECK (number = upper(btrim(number)) AND length(number) > 0)`
- **Indexes:**
  - `idx_vehicles_customer`: `(customer_id)`

---

### 13. `shop_daily_counters`
Atomic per-shop daily sequence counters (reset per calendar day in IST) for generating `A-NN` and `W-NN` tokens.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `service_date_ist` | `DATE` | NO | — | Calendar date in `Asia/Kolkata` |
| `online_seq` | `INTEGER` | NO | `0` | Last assigned `A-NN` sequence |
| `walkin_seq` | `INTEGER` | NO | `0` | Last assigned `W-NN` sequence |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE CASCADE`
  - `UNIQUE (shop_id, service_date_ist)`
  - `CHECK (online_seq >= 0 AND walkin_seq >= 0)`

---

### 14. `bookings`
Online bookings, counter-QR walk-ins, and staff-added walk-ins.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `customer_id` | `UUID` | YES | — | FK → `users(id)`; `NULL` for guest walk-ins |
| `guest_name` | `TEXT` | YES | — | Optional walk-in customer name |
| `guest_phone` | `TEXT` | YES | — | 10-digit phone; **required** for `QR_WALK_IN`, optional for `STAFF_WALK_IN` |
| `service_id` | `UUID` | NO | — | FK → `services(id)` |
| `vehicle_type` | `TEXT` | NO | — | `BIKE`, `HATCHBACK`, `SEDAN`, `SUV` |
| `vehicle_number` | `TEXT` | NO | — | Stored uppercase |
| `source` | `TEXT` | NO | — | `ONLINE`, `QR_WALK_IN`, `STAFF_WALK_IN` |
| `token` | `TEXT` | YES | — | `A-NN` (`ONLINE`) / `W-NN` (`QR_WALK_IN`, `STAFF_WALK_IN`); assigned on acceptance (or creation for `STAFF_WALK_IN`) |
| `token_date_ist` | `DATE` | YES | — | IST date paired with `token` for daily uniqueness |
| `slot_start` | `TIMESTAMPTZ` | NO | — | Start time (15-min grid for `ONLINE`; set at request time and recalculated on accept for `QR_WALK_IN`) |
| `slot_end` | `TIMESTAMPTZ` | NO | — | `slot_start + duration_min` (recalculated on accept for `QR_WALK_IN`) |
| `status` | `TEXT` | NO | — | `REQUESTED`, `ACCEPTED`, `WAITING`, `WASHING`, `DONE`, `PAID`, `REJECTED`, `CANCELLED`, `NO_SHOW` |
| `price_paise` | `INTEGER` | NO | — | Snapshot of GST-inclusive price at booking (updated only on confirmed vehicle correction) |
| `duration_min` | `INTEGER` | NO | — | Snapshot of service duration in minutes |
| `start_code_encrypted` | `TEXT` | YES | — | 4-digit single-use start code encrypted with `START_CODE_KEY` (AES-256-GCM). Set for `ONLINE` and `QR_WALK_IN` on acceptance; `NULL` for `STAFF_WALK_IN`; **set to `NULL`** when `WASHING` starts or booking reaches a final state (`REJECTED`, `CANCELLED`, `NO_SHOW`). Never exposed to owner/staff |
| `start_code_attempts` | `INTEGER` | NO | `0` | Failed start-code tries (max 5, persisted in DB) |
| `start_code_bypassed` | `BOOLEAN` | NO | `false` | `true` if staff started wash without start code |
| `tracking_token_hash` | `TEXT` | YES | — | SHA-256 hash of secret link token (required for `QR_WALK_IN`) |
| `request_expires_at` | `TIMESTAMPTZ` | YES | — | `ONLINE`: 10 min of shop opening time after creation (≤ `slot_start`). `QR_WALK_IN`: `created_at + 10 min` |
| `accepted_at` | `TIMESTAMPTZ` | YES | — | Used for walk-in acceptance-order FIFO |
| `arrived_at` | `TIMESTAMPTZ` | YES | — | Set when moving to `WAITING` (or combined on `/start` from `ACCEPTED`) |
| `started_at` | `TIMESTAMPTZ` | YES | — | Set when moving to `WASHING` |
| `finished_at` | `TIMESTAMPTZ` | YES | — | Set when moving to `DONE` |
| `paid_at` | `TIMESTAMPTZ` | YES | — | Set when moving to `PAID` |
| `paid_mode` | `TEXT` | YES | — | `CASH`, `UPI`, `CARD`, `OTHER` |
| `cancelled_by_id` | `UUID` | YES | — | FK → `users(id)` (`NULL` if cancelled via QR tracking link) |
| `cancel_reason` | `TEXT` | YES | — | Required when staff/owner cancels |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE RESTRICT`
  - `FK (customer_id) REFERENCES users(id) ON DELETE SET NULL`
  - `FK (service_id) REFERENCES services(id) ON DELETE RESTRICT`
  - `FK (cancelled_by_id) REFERENCES users(id) ON DELETE SET NULL`
  - `CHECK (vehicle_type IN ('BIKE', 'HATCHBACK', 'SEDAN', 'SUV'))`
  - `CHECK (vehicle_number = upper(btrim(vehicle_number)) AND length(vehicle_number) > 0)`
  - `CHECK (source IN ('ONLINE', 'QR_WALK_IN', 'STAFF_WALK_IN'))`
  - `CHECK (status IN ('REQUESTED', 'ACCEPTED', 'WAITING', 'WASHING', 'DONE', 'PAID', 'REJECTED', 'CANCELLED', 'NO_SHOW'))`
  - `CHECK (paid_mode IS NULL OR paid_mode IN ('CASH', 'UPI', 'CARD', 'OTHER'))`
  - `CHECK (status <> 'PAID' OR (paid_mode IS NOT NULL AND paid_at IS NOT NULL))`
  - `CHECK (price_paise >= 0 AND duration_min > 0)`
  - `CHECK (slot_end > slot_start)`
  - `CHECK (start_code_attempts BETWEEN 0 AND 5)`
  - `CHECK (source <> 'ONLINE' OR customer_id IS NOT NULL)`
  - `CHECK (source <> 'QR_WALK_IN' OR (guest_phone IS NOT NULL AND tracking_token_hash IS NOT NULL))`
  - `CHECK (source <> 'STAFF_WALK_IN' OR start_code_encrypted IS NULL)`
  - `CHECK (status NOT IN ('WASHING', 'DONE', 'PAID', 'REJECTED', 'CANCELLED', 'NO_SHOW') OR start_code_encrypted IS NULL)`
- **Indexes:**
  - `uq_bookings_token_daily`: `UNIQUE (shop_id, token_date_ist, token) WHERE token IS NOT NULL`
  - `uq_bookings_tracking_token`: `UNIQUE (tracking_token_hash) WHERE tracking_token_hash IS NOT NULL`
  - `uq_bookings_pending_qr_phone`: `UNIQUE (shop_id, guest_phone) WHERE source = 'QR_WALK_IN' AND status = 'REQUESTED'` (enforces 1 pending QR request per phone per shop)
  - `idx_bookings_capacity`: `(shop_id, slot_start, slot_end) WHERE status IN ('ACCEPTED', 'WAITING', 'WASHING') OR (status = 'REQUESTED' AND source = 'ONLINE')` (`QR_WALK_IN` excluded while `REQUESTED`)
  - `idx_bookings_shop_queue`: `(shop_id, status, slot_start, accepted_at)`
  - `idx_bookings_customer_created`: `(customer_id, created_at DESC) WHERE customer_id IS NOT NULL`
  - `idx_bookings_requested_expiry`: `(request_expires_at) WHERE status = 'REQUESTED'`
  - `idx_bookings_shop_paid_at`: `(shop_id, paid_at) WHERE status = 'PAID'` (for daily earnings totals)

---

### 15. `booking_events` *(append-only — no `updated_at`)*
Immutable audit log for every booking status change, auto-rejection, start-code bypass, and vehicle/price correction.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `booking_id` | `UUID` | NO | — | FK → `bookings(id)` |
| `from_status` | `TEXT` | YES | — | `NULL` on initial creation |
| `to_status` | `TEXT` | NO | — | Resulting status |
| `event_type` | `TEXT` | NO | `'STATUS_CHANGE'` | `CREATED`, `STATUS_CHANGE`, `AUTO_REJECTED`, `START_CODE_BYPASSED`, `VEHICLE_CORRECTED` |
| `actor_id` | `UUID` | YES | — | FK → `users(id)`; `NULL` for system auto-reject or guest QR link action |
| `note` | `TEXT` | YES | — | Human-readable reason or note |
| `metadata` | `JSONB` | YES | — | Structured audit diff (e.g., old/new `vehicle_type`, `price_paise`, `duration_min`) |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC (immutable) |

- **Constraints:**
  - `PK (id)`
  - `FK (booking_id) REFERENCES bookings(id) ON DELETE RESTRICT`
  - `FK (actor_id) REFERENCES users(id) ON DELETE SET NULL`
  - `CHECK (event_type IN ('CREATED', 'STATUS_CHANGE', 'AUTO_REJECTED', 'START_CODE_BYPASSED', 'VEHICLE_CORRECTED'))`
  - No `updated_at` column. Application DB role should avoid `UPDATE`/`DELETE` on this table.
- **Indexes:**
  - `idx_booking_events_booking`: `(booking_id, created_at)`

---

### 16. `approvals` *(append-only — no `updated_at`)*
Immutable history of admin shop review and enforcement decisions.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `admin_id` | `UUID` | NO | — | FK → `users(id)` |
| `decision` | `TEXT` | NO | — | `APPROVED`, `REJECTED`, `SUSPENDED`, `REINSTATED` |
| `reason` | `TEXT` | YES | — | Required when `decision` is `REJECTED` or `SUSPENDED` |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC (immutable) |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE RESTRICT`
  - `FK (admin_id) REFERENCES users(id) ON DELETE RESTRICT`
  - `CHECK (decision IN ('APPROVED', 'REJECTED', 'SUSPENDED', 'REINSTATED'))`
  - `CHECK (decision NOT IN ('REJECTED', 'SUSPENDED') OR (reason IS NOT NULL AND length(btrim(reason)) > 0))`
  - No `updated_at` column.
- **Indexes:**
  - `idx_approvals_shop`: `(shop_id, created_at DESC)`

---

### 17. `shop_fees`
Flat advance fee records entered by admins (no default amount). Testing free period uses `0`-paise `shop_fees` rows only (no global flag). Controls whether a shop can accept online bookings.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `shop_id` | `UUID` | NO | — | FK → `shops(id)` |
| `admin_id` | `UUID` | NO | — | FK → `users(id)` who recorded the fee |
| `amount_paise` | `INTEGER` | NO | — | Admin-specified amount (`0` used for testing/free period; no global flag) |
| `valid_from` | `TIMESTAMPTZ` | NO | — | Inclusive start of fee coverage (UTC) |
| `valid_to` | `TIMESTAMPTZ` | NO | — | Exclusive end of fee coverage (UTC) |
| `reference` | `TEXT` | YES | — | Payment/receipt reference |
| `note` | `TEXT` | YES | — | Optional admin note |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE RESTRICT`
  - `FK (admin_id) REFERENCES users(id) ON DELETE RESTRICT`
  - `CHECK (amount_paise >= 0)`
  - `CHECK (valid_to > valid_from)`
- **Indexes:**
  - `idx_shop_fees_active_lookup`: `(shop_id, valid_from, valid_to)`

---

### 18. `device_tokens`
Expo push notification tokens per user device.

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `user_id` | `UUID` | NO | — | FK → `users(id)` |
| `push_token` | `TEXT` | NO | — | Expo push token string |
| `platform` | `TEXT` | NO | — | `ANDROID`, `IOS`, `WEB` |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | NO | `now()` | UTC |

- **Constraints:**
  - `PK (id)`
  - `FK (user_id) REFERENCES users(id) ON DELETE CASCADE`
  - `UNIQUE (push_token)`
  - `CHECK (platform IN ('ANDROID', 'IOS', 'WEB'))`
- **Indexes:**
  - `idx_device_tokens_user`: `(user_id)`

---

### 19. `audit_log` *(append-only — no `updated_at`)*
Immutable security audit trail for staff account changes, admin creation, and admin MFA setup/reset. **Never store passwords, OTPs, tokens, or TOTP secrets in `metadata`.**

| Column | Type | Null | Default | Notes |
|---|---|---|---|---|
| `id` | `UUID` | NO | `gen_random_uuid()` | Primary key |
| `actor_id` | `UUID` | YES | — | FK → `users(id)` (`NULL` for server CLI/system actions) |
| `action` | `TEXT` | NO | — | `STAFF_CREATED`, `STAFF_PASSWORD_RESET`, `STAFF_DEACTIVATED`, `STAFF_REACTIVATED`, `ADMIN_CREATED`, `ADMIN_MFA_SETUP`, `ADMIN_MFA_RESET`, `ADMIN_PASSWORD_RESET`, `SHOP_REAPPROVAL_REQUIRED` |
| `target_user_id` | `UUID` | YES | — | FK → `users(id)` |
| `shop_id` | `UUID` | YES | — | FK → `shops(id)` (nullable until Phase 4 shop wiring) |
| `metadata` | `JSONB` | YES | — | Non-secret structured context |
| `ip_address` | `TEXT` | YES | — | Resolved client IP (nullable for CLI) |
| `created_at` | `TIMESTAMPTZ` | NO | `now()` | UTC (immutable) |

- **Constraints:**
  - `PK (id)`
  - `FK (actor_id) REFERENCES users(id) ON DELETE SET NULL`
  - `FK (target_user_id) REFERENCES users(id) ON DELETE SET NULL`
  - `FK (shop_id) REFERENCES shops(id) ON DELETE SET NULL`
  - `CHECK (action IN ('STAFF_CREATED', 'STAFF_PASSWORD_RESET', 'STAFF_DEACTIVATED', 'STAFF_REACTIVATED', 'ADMIN_CREATED', 'ADMIN_MFA_SETUP', 'ADMIN_MFA_RESET', 'ADMIN_PASSWORD_RESET', 'SHOP_REAPPROVAL_REQUIRED'))`
  - No `updated_at` column.
- **Indexes:**
  - `idx_audit_log_target_user`: `(target_user_id, created_at DESC)`
  - `idx_audit_log_action_created`: `(action, created_at DESC)`
  - `idx_audit_log_actor`: `(actor_id, created_at DESC) WHERE actor_id IS NOT NULL`

---

## Concurrency & Integrity Notes

### Capacity Check & Booking Creation
1. Inside a single database transaction: `SELECT id, bays, status, open_state FROM shops WHERE id = :shopId FOR UPDATE`.
2. Expire any overdue `REQUESTED` bookings for this shop (`request_expires_at <= now()`), setting `status = 'REJECTED'` and inserting `booking_events` (`event_type = 'AUTO_REJECTED'`).
3. For **new** requests, verify `shops.status = 'APPROVED'`, `open_state` permits the booking source (`OPEN`: all; `BUSY`: `QR_WALK_IN` and `STAFF_WALK_IN` only; `CLOSED`: blocks new requests only — staff can still accept/reject existing requests and finish the queue), and (for `ONLINE`) an active `shop_fees` row covers `now()` (`0`-paise rows count as active for testing).
4. **`ONLINE` creation (`POST /bookings`), `STAFF_WALK_IN` creation (`POST /shops/{id}/walk-ins`), `QR_WALK_IN` acceptance (`POST /bookings/{id}/accept`, after recalculating `slot_start`/`slot_end`), and non-QR-pending vehicle corrections (`PATCH /bookings/{id}/vehicle`)** compute overlapping bookings holding capacity (`status IN ('ACCEPTED', 'WAITING', 'WASHING') OR (status = 'REQUESTED' AND source = 'ONLINE')`) where `slot_start < :newEnd AND slot_end > :newStart`. Using a sweep-line check across the interval ensures concurrent occupancy never exceeds `shops.bays` at any instant.
5. **`QR_WALK_IN` requests (`POST /public/shops/{id}/walk-ins`) do NOT hold capacity while `REQUESTED`.** `guest_phone` is required and `uq_bookings_pending_qr_phone` enforces at most one pending QR request per phone per shop.
6. **Reducing `shops.bays` (`PUT /shops/{id}`):** Lock the shop row and run the same sweep-line check across current and future bookings holding capacity; reject with `409 BAY_REDUCTION_CONFLICT` if peak occupancy exceeds the new `bays` value.
7. Insert/update the booking and `booking_events` row, then commit.

### Atomic Daily Token Generation
On `accept` (or `STAFF_WALK_IN` creation):
1. Compute `service_date_ist = (now() AT TIME ZONE 'Asia/Kolkata')::date`.
2. `INSERT INTO shop_daily_counters (shop_id, service_date_ist, online_seq, walkin_seq) VALUES (:shopId, :date, 0, 0) ON CONFLICT (shop_id, service_date_ist) DO NOTHING`.
3. Lock the row (`FOR UPDATE`) and increment `online_seq` (for `ONLINE`, prefix `A-`) or `walkin_seq` (for `QR_WALK_IN` and `STAFF_WALK_IN`, prefix `W-`), zero-padded to at least 2 digits (`A-01`, `A-02`, ..., `A-100`).

### Account Anonymization (`DELETE /users/me`)
Inside one transaction:
1. Revoke all rows in `refresh_tokens` for `user_id`.
2. Delete all rows in `device_tokens`, `vehicles`, and `user_mfa` for `user_id`.
3. Update `users`: `status = 'DELETED'`, `name = 'Deleted User'`, `phone = NULL`, `email = NULL`, `password_hash = '<unusable>'`, `deleted_at = now()`.
4. Historical `bookings` keep `customer_id` pointing to the anonymized row (`guest_name`/`guest_phone` unaffected). Partial unique indexes immediately free the original phone and email for future sign-ups.

### Planned Flyway Migrations
- `V1__auth_and_users.sql` (`users`, `refresh_tokens`, `otp_challenges`, `user_mfa`, `device_tokens`)
- `V2__shops_and_catalog.sql` (`shops`, `shop_staff`, `shop_hours`, `shop_photos`, `shop_documents`, `services`, `service_prices`, `approvals`, `shop_fees`)
- `V3__vehicles_and_bookings.sql` (`vehicles`, `shop_daily_counters`, `bookings`, `booking_events`)
- `V4__audit_log.sql` (`audit_log`)
- `V5__totp_replay_protection.sql` (`user_mfa.last_used_step`)
- `V6__imagekit_and_admin_reset_audit.sql` (rename `cloudinary_public_id` → `imagekit_file_id`, add `file_path`, extend `audit_log.action`)
