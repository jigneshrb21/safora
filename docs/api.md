# Safora REST API Specification

Base path: `/api/v1` (except health check alias if also exposed via Spring Actuator). Aligned with [blueprint.md](file:///c:/dev/safora/docs/blueprint.md) (v2) and [database.md](file:///c:/dev/safora/docs/database.md).

## Global Conventions

### Authentication & Client Transports
- **Access tokens:** Short-lived JWT Bearer tokens containing `sub` (`user_id`), `role`, `mustChangePassword`, `iat`, `exp`.
- **Refresh tokens:** Long-lived opaque random tokens stored SHA-256 hashed in `refresh_tokens` and rotated on every refresh.
- **Web client:** Proxied **same-origin** through Cloudflare Pages (`/api/*` → backend). Access and refresh tokens are sent via `HttpOnly; Secure; SameSite=Lax` cookies (refresh cookie scoped to `/api/v1/auth`). Backend enforces `Origin` check on state-changing cookie requests.
- **Mobile clients (Customer & Partner Expo apps):** Store tokens in **Expo SecureStore**. Send `Authorization: Bearer <accessToken>` and pass `refreshToken` in JSON body for `/auth/refresh` and `/auth/logout`.
- **First-login password change:** Users with `mustChangePassword = true` (newly created staff accounts) receive `403 PASSWORD_CHANGE_REQUIRED` on all protected endpoints except `POST /auth/change-password`, `POST /auth/logout`, `POST /auth/refresh`, and `GET /users/me`.
- **Admin accounts:** No public sign-up. Creation, TOTP setup, and TOTP reset are performed via the server CLI command; admins require an **email** and **phone**, and must complete **TOTP two-step login**.

### Data Formatting
- **Money:** Integer `paise` (GST-inclusive). Example: ₹250.00 → `25000`.
- **Timestamps:** ISO-8601 UTC (`2026-12-29T07:30:00Z`). Shop local schedules (`opensAt`, `closesAt`) are `HH:mm` in IST.
- **Vehicle numbers:** Normalized to uppercase, trimmed (e.g., `MH12AB1234`).
- **Pagination:** Query params `page` (0-indexed, default `0`) and `size` (default `20`, max `100`). Paginated responses return:
  ```json
  { "items": [], "page": 0, "size": 20, "totalElements": 0, "totalPages": 0 }
  ```

### Error Format & Status Codes
All error responses use one JSON shape:
```json
{
  "code": "VALIDATION_ERROR",
  "message": "One or more fields are invalid.",
  "fields": {
    "phone": "Must be a 10-digit number."
  }
}
```
(`fields` is `{}` when not tied to specific input fields.)

| HTTP | Typical `code` values | Meaning |
|---|---|---|
| `400` | `VALIDATION_ERROR`, `INVALID_VEHICLE_SERVICE`, `INVALID_FILE`, `MISSING_REQUIRED_DOCS` | Bad input or business validation error |
| `401` | `UNAUTHENTICATED`, `INVALID_CREDENTIALS`, `INVALID_TOKEN`, `INVALID_TOTP`, `INVALID_OTP` | Not signed in or invalid credentials/token |
| `403` | `FORBIDDEN`, `ACCOUNT_SUSPENDED`, `PASSWORD_CHANGE_REQUIRED`, `ONLINE_BOOKING_PAUSED`, `SHOP_CLOSED` | Authenticated but not permitted |
| `404` | `NOT_FOUND` | Resource does not exist (or hidden for privacy) |
| `409` | `CONFLICT`, `DUPLICATE_EMAIL`, `DUPLICATE_PHONE`, `SLOT_FULL`, `PENDING_REQUEST_EXISTS`, `BOOKING_LIMIT_EXCEEDED`, `VEHICLE_TIME_CONFLICT`, `NO_FREE_BAY`, `BAY_REDUCTION_CONFLICT`, `MANDATORY_RATES_REQUIRED`, `MEDIA_ALREADY_ATTACHED`, `MEDIA_LIMIT_EXCEEDED`, `REQUIRED_MEDIA_CANNOT_DELETE`, `INVALID_STATUS_TRANSITION`, `TOKEN_ALREADY_USED` | Slot full, pending QR request exists, booking limit/vehicle conflict, no free bay, bay reduction conflict, mandatory rates removal, media already attached/limit/required, wrong status, duplicate unique key |
| `429` | `ACCOUNT_LOCKED`, `RATE_LIMITED`, `START_CODE_LOCKED` | Too many attempts / rate limited / account locked |

*(Use only `429` for rate limits, repeated start-code tries, and login lockouts.)*

### Rate Limits & DB Lockouts
- **In-memory rate limits (single instance):** Applied to `/auth/login`, `/auth/admin/verify-totp`, `/auth/otp/request`, `/auth/otp/verify`, `/shops/{id}/slots`, `/public/shops/{id}/walk-ins`, `/public/bookings/{trackingToken}`, `/public/bookings/{trackingToken}/cancel`, and `/bookings/{id}/start`.
- **Database-persisted lockouts:**
  - `users.failed_login_attempts` / `users.locked_until` for login lockouts.
  - `bookings.start_code_attempts` (max **5** tries) for start codes.

---

## Booking State Transition Matrix

| From | To | Allowed Actor(s) | Endpoint | Notes |
|---|---|---|---|---|
| *(new)* | `REQUESTED` | Customer (`ONLINE`), Public QR (`QR_WALK_IN`) | `POST /bookings`, `POST /public/shops/{id}/walk-ins` | `ONLINE` holds capacity (`request_expires_at` = 10 min of shop opening time, ≤ `slot_start`). `QR_WALK_IN` does **not** hold capacity; expires after 10 min; max 1 pending per phone per shop; `guestPhone` required; `slot_start`/`slot_end` set at request time |
| *(new)* | `WAITING` | Staff, Owner (`STAFF_WALK_IN`) | `POST /shops/{id}/walk-ins` | Assigns `W-NN` token immediately; no start code needed; `guestPhone` optional |
| `REQUESTED` | `ACCEPTED` | Staff, Owner | `POST /bookings/{id}/accept` | Allowed even if `openState == CLOSED`. For `QR_WALK_IN`, recalculates `slot_start`/`slot_end` and checks capacity. Assigns daily `A-NN` / `W-NN` token and encrypted 4-digit start code (shown only to customer/tracking link) |
| `REQUESTED` | `REJECTED` | Staff, Owner, System | `POST /bookings/{id}/reject` / auto-reject job | Allowed even if `openState == CLOSED`. `ONLINE`: 10 min of shop opening time (≤ `slot_start`). `QR_WALK_IN`: 10 min. Sets `start_code_encrypted = NULL` |
| `ACCEPTED` | `WAITING` | Staff, Owner | `POST /bookings/{id}/arrive` | Sets `arrived_at` |
| `ACCEPTED` | `WASHING` | Staff, Owner | `POST /bookings/{id}/start` | Records `ACCEPTED → WAITING` and `WAITING → WASHING` together in one transaction; sets `start_code_encrypted = NULL` |
| `ACCEPTED` | `NO_SHOW` | Staff, Owner | `POST /bookings/{id}/no-show` | Allowed **only** from `ACCEPTED`; sets `start_code_encrypted = NULL` |
| `WAITING` | `WASHING` | Staff, Owner | `POST /bookings/{id}/start` | Verifies 4-digit start code (`ONLINE` & `QR_WALK_IN`; max 5 tries) or bypasses with audit log; `STAFF_WALK_IN` does not need one; sets `start_code_encrypted = NULL` |
| `REQUESTED` / `ACCEPTED` / `WAITING` | `CANCELLED` | Customer (owner of booking), QR tracking-link holder, Staff, Owner | `POST /bookings/{id}/cancel`, `POST /public/bookings/{token}/cancel` | Staff/owner must provide `reason`; sets `start_code_encrypted = NULL` |
| `WASHING` | `DONE` | Staff, Owner | `POST /bookings/{id}/done` | Sets `finished_at` |
| `DONE` | `PAID` | Staff, Owner | `POST /bookings/{id}/paid` | Requires `paidMode` (`CASH`, `UPI`, `CARD`, `OTHER`); sets `paid_at` |

All other transitions return `409 INVALID_STATUS_TRANSITION`.

---

## 1. Auth & Account

### `POST /auth/register`
- **Role:** Public. Creates `CUSTOMER` or `OWNER` only (`ADMIN` and `STAFF` rejected). **Phone and email are required.**
- **Request:**
  ```json
  {
    "name": "Aarav Patel",
    "phone": "9876543210",
    "email": "aarav@example.com",
    "password": "password123",
    "role": "CUSTOMER",
    "privacyAccepted": true
  }
  ```
- **Response `201 Created`:**
  ```json
  {
    "user": { "id": "uuid", "name": "Aarav Patel", "phone": "9876543210", "email": "aarav@example.com", "role": "CUSTOMER", "status": "ACTIVE", "mustChangePassword": false },
    "accessToken": "...",
    "refreshToken": "...",
    "expiresInSeconds": 900
  }
  ```
  *(Web receives tokens in `HttpOnly` cookies; `accessToken`/`refreshToken` may be omitted from JSON on cookie-based web client.)*
- **Errors:** `400 VALIDATION_ERROR` (bad phone/email/password `< 8` chars/privacy not accepted/`role` invalid), `409 DUPLICATE_PHONE`, `409 DUPLICATE_EMAIL`.

### `POST /auth/login`
- **Role:** Public. **Rate-limited + DB lockout.**
- **Request:**
  ```json
  { "identifier": "9876543210", "password": "password123", "clientType": "MOBILE" }
  ```
  (`identifier` accepts 10-digit phone or email.)
- **Response `200 OK` (Customer / Staff / Owner):**
  Same auth payload as `/auth/register`.
- **Response `200 OK` (Admin — TOTP required):**
  ```json
  { "mfaRequired": true, "mfaChallengeToken": "short-lived-jwt" }
  ```
- **Errors:** `400 VALIDATION_ERROR`, `401 INVALID_CREDENTIALS`, `403 ACCOUNT_SUSPENDED`, `429 ACCOUNT_LOCKED`, `429 RATE_LIMITED`.

### `POST /auth/admin/verify-totp`
- **Role:** Public (requires valid `mfaChallengeToken` from `/auth/login`). **Rate-limited.**
- **Request:**
  ```json
  { "mfaChallengeToken": "short-lived-jwt", "code": "123456" }
  ```
- **Response `200 OK`:** Full auth response (`HttpOnly` cookies for web).
- **Errors:** `400 VALIDATION_ERROR`, `401 INVALID_TOKEN`, `401 INVALID_TOTP`, `429 RATE_LIMITED`.

### `POST /auth/refresh`
- **Role:** Public (requires **only** a valid, unrevoked, unexpired refresh token; expired access token not required).
- **Request (Mobile):** `{ "refreshToken": "..." }` *(Web sends `HttpOnly` refresh cookie with empty body.)*
- **Response `200 OK`:** Rotated tokens + `expiresInSeconds` (old refresh token revoked and linked via `replaced_by_id`).
- **Errors:** `401 INVALID_TOKEN` (expired, revoked, or reused).

### `POST /auth/logout`
- **Role:** Public / Authenticated (revokes presented refresh token and clears cookies on web).
- **Request (Mobile):** `{ "refreshToken": "..." }`
- **Response `204 No Content`**
- **Errors:** None on already-revoked tokens (idempotent).

### `POST /auth/change-password`
- **Role:** Signed in (allowed when `mustChangePassword = true`).
- **Request:** `{ "currentPassword": "tempPassword", "newPassword": "newStrongPassword" }`
- **Response `200 OK`:** `{ "message": "Password updated." }` (clears `mustChangePassword`, revokes all other refresh tokens).
- **Errors:** `400 VALIDATION_ERROR`, `401 INVALID_CREDENTIALS` / `UNAUTHENTICATED`.

### `POST /auth/otp/request`
- **Role:** Public. **Rate-limited.** Uses OTP provider interface (dummy OTP only in non-production).
- **Request:** `{ "phone": "9876543210", "purpose": "PHONE_VERIFY" }` (`PHONE_VERIFY | LOGIN | PASSWORD_RESET`)
- **Response `200 OK`:** `{ "challengeId": "uuid", "expiresInSeconds": 300 }`
- **Errors:** `400 VALIDATION_ERROR`, `429 RATE_LIMITED`.

### `POST /auth/otp/verify`
- **Role:** Public. **Rate-limited.**
- **Request:** `{ "challengeId": "uuid", "code": "123456" }`
- **Response `200 OK`:** `{ "verified": true, "verificationToken": "short-lived-token" }`
- **Errors:** `400 VALIDATION_ERROR`, `401 INVALID_OTP`, `429 RATE_LIMITED`.

### `GET /users/me`
- **Role:** Any signed-in user.
- **Response `200 OK`:** User profile (`id`, `name`, `phone`, `email`, `role`, `status`, `mustChangePassword`, `privacyAcceptedAt`, `shopId` for staff/owner if assigned).
- **Errors:** `401 UNAUTHENTICATED`.

### `DELETE /users/me`
- **Role:** Signed-in user (blocks with `409 CONFLICT` if the customer has a `WASHING` booking; cancels remaining active bookings `REQUESTED`/`ACCEPTED`/`WAITING`, clears start codes, then anonymizes account per `docs/database.md` while keeping booking history and revoking all tokens).
- **Response `204 No Content`**
- **Errors:** `401 UNAUTHENTICATED`, `409 CONFLICT` (e.g., active `WASHING` booking or sole owner of an active shop).

---

## 2. Saved Vehicles (Customer)

### `GET /vehicles`
- **Role:** `CUSTOMER` (own records only).
- **Response `200 OK`:**
  ```json
  { "items": [{ "id": "uuid", "vehicleType": "HATCHBACK", "number": "MH12AB1234" }] }
  ```

### `POST /vehicles`
- **Role:** `CUSTOMER`.
- **Request:** `{ "vehicleType": "HATCHBACK", "number": "mh12ab1234" }`
- **Response `201 Created`:** Saved vehicle with normalized uppercase `number`.
- **Errors:** `400 VALIDATION_ERROR`, `409 CONFLICT` (duplicate number for this customer).

### `PUT /vehicles/{id}`
- **Role:** `CUSTOMER` (ownership checked).
- **Request:** `{ "vehicleType": "SEDAN", "number": "MH12AB1234" }`
- **Response `200 OK`:** Updated vehicle.
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 CONFLICT`.

### `DELETE /vehicles/{id}`
- **Role:** `CUSTOMER` (ownership checked).
- **Response `204 No Content`**
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`.

---

## 3. Public Shop Discovery & Slots

### `GET /shops`
- **Role:** Public. Returns **`APPROVED`** shops only. Shops with expired fees remain listed with `onlineBookingEnabled: false`.
- **Query params:** `lat`, `lng`, `pinCode` (6 digits), `q` (optional case-insensitive search on `name`, `city`, and `address`, max 100 chars; `%` and `_` treated as literal text), `vehicle` (`BIKE | HATCHBACK | SEDAN | SUV`), `sort` (`nearest | cheapest | shortest_wait`), `page`, `size`.
- **Response `200 OK`:**
  ```json
  {
    "items": [
      {
        "id": "uuid",
        "name": "Shine Point",
        "city": "Pune",
        "pinCode": "411001",
        "latitude": 18.5204,
        "longitude": 73.8567,
        "distanceKm": 1.8,
        "shopType": "BOTH",
        "openState": "OPEN",
        "onlineBookingEnabled": true,
        "startingPricePaise": 25000,
        "waitRangeMin": { "min": 10, "max": 20 },
        "frontPhotoUrl": "https://ik.imagekit.io/your_id/shops/..."
      }
    ],
    "page": 0, "size": 20, "totalElements": 1, "totalPages": 1
  }
  ```
- **Errors:** `400 VALIDATION_ERROR`.

### `GET /shops/{id}`
- **Role:** Public (for `APPROVED` shops).
- **Response `200 OK`:** Full shop details (`id`, `name`, `phone`, `address`, `city`, `pinCode`, `latitude`, `longitude`, `bays`, `shopType`, `openState`, `onlineBookingEnabled`, `gstin`, `hours[]`, `photos[]`, `services[]` with `prices[]`, `waitRangeMin`).
- **Errors:** `404 NOT_FOUND`.

### `GET /shops/{id}/slots`
- **Role:** Public. **Rate-limited per client IP.** Free 15-minute start slots within `shop_hours`, up to **3 days ahead**, checking capacity across `[slot_start, slot_start + duration_min)`. Past slots today are omitted. Triggers lazy expiry of overdue requests first.
- **Query params:** `serviceId` (required), `vehicleType` (required), `date` (`YYYY-MM-DD` in IST, default today; max today + 3 days).
- **Response `200 OK`:**
  ```json
  {
    "shopId": "uuid",
    "serviceId": "uuid",
    "vehicleType": "HATCHBACK",
    "date": "2026-12-29",
    "durationMin": 25,
    "pricePaise": 25000,
    "slots": [
      { "start": "2026-12-29T05:00:00Z", "end": "2026-12-29T05:25:00Z", "available": true }
    ]
  }
  ```
- **Errors:** `400 VALIDATION_ERROR` (date beyond 3 days / invalid service-vehicle combo), `404 NOT_FOUND`.

---

## 4. Partner Shop Management & Media

### `GET /shops/mine`
- **Role:** `OWNER`, `STAFF`. Returns the caller's shop(s), including `PENDING`/`REJECTED`/`SUSPENDED` shops for owners.
- **Response `200 OK`:** `{ "items": [ /* shop summaries with latestRejectionReason (for REJECTED) and latestStatusReason (for REJECTED or SUSPENDED) */ ] }`.

### `GET /shops/{id}/manage`
- **Role:** `OWNER` (owner of shop only; `STAFF` denied with `403`). Works for `PENDING`, `REJECTED`, `APPROVED`, and `SUSPENDED` shops.
- **Response `200 OK`:** Shop details, `hours[]`, `photos[]` (`id`, `kind`, `url`, `mimeType`, `sizeBytes`, `sortOrder`, `createdAt` — no `imagekitFileId` or `filePath`), **all** `services[]` (active and inactive), `onlineBookingEnabled`, `latestRejectionReason`, and `latestStatusReason` (for `REJECTED` or `SUSPENDED`). No document URLs or storage IDs are returned.
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`.

### `PATCH /shops/{id}/open-state`
- **Role:** `OWNER` or active `STAFF` of that shop. Updates `openState` (`OPEN | BUSY | CLOSED`) and logs the transition without personal data (`shopId`, `actorId`, `actorRole`, `from`, `to`).
- **Request:** `{ "openState": "BUSY" }`
- **Response `200 OK`:** `{ "id": "uuid", "openState": "BUSY" }`
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`.

### `POST /shops`
- **Role:** `OWNER`. Creates a shop draft in `PENDING` (or validates required assets/rates at submit time — see `POST /shops/{id}/resubmit`).
- **Request:**
  ```json
  {
    "name": "Aqua Bay",
    "phone": "9876543211",
    "address": "12 MG Road",
    "city": "Pune",
    "pinCode": "411001",
    "latitude": 18.52,
    "longitude": 73.85,
    "bays": 2,
    "shopType": "CAR",
    "gstin": null,
    "hours": [
      { "weekday": 1, "opensAt": "09:00", "closesAt": "20:00", "closed": false }
    ]
  }
  ```
- **Response `201 Created`:** Created shop (`status: "PENDING"`).
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN`.

### `PUT /shops/{id}`
- **Role:** `OWNER` (owner of shop only). Updates details, `phone`, `hours`, `bays`, `openState` (`OPEN | BUSY | CLOSED`). `CLOSED` blocks **new** requests only (staff can still accept/reject existing requests and finish the queue). If an **`APPROVED`** shop changes `name`, `address`, `pinCode`, `latitude`/`longitude`, or `shopType`, status resets to **`PENDING`** and an immutable `SHOP_REAPPROVAL_REQUIRED` entry is written to `audit_log`.
- **Response `200 OK`:** Updated shop.
- **Errors:** `400 VALIDATION_ERROR` (e.g., `bays < 1`), `403 FORBIDDEN`, `404 NOT_FOUND`, `409 BAY_REDUCTION_CONFLICT` (lowering `bays` would leave current or future bookings without a bay).

### `POST /shops/{id}/resubmit`
- **Role:** `OWNER` (owner of shop only). Moves a `REJECTED` shop back to `PENDING` (or completes initial submission check). Validates: `FRONT` photo uploaded, `ADDRESS_PROOF` uploaded, and mandatory rates present for `shopType`.
- **Response `200 OK`:** `{ "id": "uuid", "status": "PENDING" }`.
- **Errors:** `400 MISSING_REQUIRED_DOCS` / `VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

### `POST /shops/{id}/media/signature`
- **Role:** `OWNER` (owner of shop only). **Rate-limited per owner.** Issues a short-lived **ImageKit Upload API V2** one-time HS256 JWT (`header.kid = IMAGEKIT_PUBLIC_KEY`) locking `fileName`, `folder`, `isPrivateFile`, `checks` (MIME & `<= 5 MB`), and `exp`. Inside the JWT payload (and when the client submits the upload to ImageKit V2), `isPrivateFile` is encoded as the text `"true"`/`"false"`; the API response field stays a JSON boolean. `IMAGEKIT_PRIVATE_KEY` never leaves the server.
- **Request:** `{ "target": "PHOTO", "kind": "FRONT", "mimeType": "image/jpeg", "sizeBytes": 420000 }` (`target`: `PHOTO | DOCUMENT`).
- **Response `200 OK`:** `{ "uploadUrl": "https://upload.imagekit.io/api/v2/files/upload", "token": "<jwt>", "publicKey": "...", "urlEndpoint": "...", "folder": "/shops/{id}/photos", "fileName": "...", "isPrivateFile": false, "checks": "...", "expiresAt": 1767000600 }`. (`isPrivateFile: true` and `/shops/{id}/documents` for `DOCUMENT`.)
- **Errors:** `400 INVALID_FILE` (disallowed MIME type or size > 5 MB), `403 FORBIDDEN`, `404 NOT_FOUND`, `409 MEDIA_LIMIT_EXCEEDED`, `429 RATE_LIMITED`, `503 MEDIA_NOT_CONFIGURED`.

### `POST /shops/{id}/photos`
- **Role:** `OWNER` (owner of shop only). Locks the shop row and checks first whether `imagekitFileId` is already attached (returns `409 MEDIA_ALREADY_ATTACHED` without deleting from storage). Verifies the uploaded file server-side via ImageKit Get File Details API (`filePath` inside `/shops/{id}/photos/`, allowed MIME, size `<= 5 MB`, `isPrivateFile == false`). If verification fails and the file is inside this shop's own folder, deletes it from ImageKit; never deletes or attaches another shop's file. Replacing `FRONT` replaces the previous `FRONT` record.
- **Request:** `{ "kind": "FRONT", "imagekitFileId": "...", "sortOrder": 0 }`
- **Response `201 Created`:** Saved photo record (`id`, `kind`, `imagekitFileId`, `filePath`, `url`, `mimeType`, `sizeBytes`, `sortOrder`).
- **Errors:** `400 INVALID_FILE` / `VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 MEDIA_ALREADY_ATTACHED` / `MEDIA_LIMIT_EXCEEDED`, `503 MEDIA_NOT_CONFIGURED`.

### `DELETE /shops/{id}/photos/{photoId}`
- **Role:** `OWNER` (owner of shop only). Removes the photo record and deletes the ImageKit asset. Cannot delete the `FRONT` photo of an `APPROVED` shop (replace via `POST /shops/{id}/photos` instead).
- **Response `204 No Content`**
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 REQUIRED_MEDIA_CANNOT_DELETE`.

### `GET /shops/{id}/documents`
- **Role:** `OWNER` (owner of shop only). Lists metadata for the shop's private documents (no permanent URLs).
- **Response `200 OK`:** `{ "items": [{ "id": "uuid", "kind": "ADDRESS_PROOF", "mimeType": "application/pdf", "sizeBytes": 350000, "createdAt": "..." }] }`.

### `POST /shops/{id}/documents`
- **Role:** `OWNER` (owner of shop only). Locks the shop row and checks first whether `imagekitFileId` is already attached (returns `409 MEDIA_ALREADY_ATTACHED` without deleting from storage). Verifies the uploaded file server-side via ImageKit Get File Details API (`filePath` inside `/shops/{id}/documents/`, allowed MIME, size `<= 5 MB`, **`isPrivateFile == true`**). If verification fails and the file is inside this shop's own folder, deletes it; never deletes or attaches another shop's file. Replacing `ADDRESS_PROOF` on an `APPROVED` shop resets status to **`PENDING`** and logs `SHOP_REAPPROVAL_REQUIRED` in `audit_log`. **No Aadhaar numbers accepted or stored.**
- **Request:** `{ "kind": "ADDRESS_PROOF", "imagekitFileId": "..." }`
- **Response `201 Created`:** `{ "id": "uuid", "kind": "ADDRESS_PROOF", "mimeType": "application/pdf", "sizeBytes": 350000, "createdAt": "..." }` *(no public URL returned)*.
- **Errors:** `400 INVALID_FILE` / `VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 MEDIA_ALREADY_ATTACHED` / `MEDIA_LIMIT_EXCEEDED`, `503 MEDIA_NOT_CONFIGURED`.

### `GET /shops/{id}/documents/{docId}/url`
- **Role:** `OWNER` (owner of shop only). Generates a short-lived signed ImageKit URL (`ik-t`, `ik-s`) for viewing a private document.
- **Response `200 OK`:** `{ "url": "https://ik.imagekit.io/...?ik-t=...&ik-s=...", "expiresInSeconds": 300 }`.
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `503 MEDIA_NOT_CONFIGURED`.

### `DELETE /shops/{id}/documents/{docId}`
- **Role:** `OWNER` (owner of shop only). Removes the document record and deletes the private ImageKit asset. Cannot delete the `ADDRESS_PROOF` document of an `APPROVED` shop (replace instead).
- **Response `204 No Content`**
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 REQUIRED_MEDIA_CANNOT_DELETE`.

---

## 5. Services & Staff (Owner)

### `POST /shops/{id}/services`
- **Role:** `OWNER` (owner of shop only). Enforces vehicle restrictions (`BIKE_WASH` → `BIKE` only; `CAR_NORMAL`/`CAR_PREMIUM` → `HATCHBACK`/`SEDAN`/`SUV` only; `CUSTOM` → any vehicle type the shop serves).
- **Request:**
  ```json
  {
    "name": "Normal Wash",
    "type": "CAR_NORMAL",
    "description": "Exterior foam wash and dry",
    "prices": [
      { "vehicleType": "HATCHBACK", "pricePaise": 25000, "durationMin": 25 },
      { "vehicleType": "SEDAN", "pricePaise": 30000, "durationMin": 30 },
      { "vehicleType": "SUV", "pricePaise": 40000, "durationMin": 40 }
    ]
  }
  ```
- **Response `201 Created`:** Service with its prices.
- **Errors:** `400 INVALID_VEHICLE_SERVICE` / `VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 CONFLICT`.

### `PUT /shops/{id}/services/{serviceId}`
- **Role:** `OWNER` (owner of shop only). Locks the shop row. Updates name, description, active state, and prices. Price changes apply only to **new** bookings. For `APPROVED` and `SUSPENDED` shops, rejects any update that would leave mandatory rates incomplete (`409 MANDATORY_RATES_REQUIRED`).
- **Response `200 OK`:** Updated service.
- **Errors:** `400 INVALID_VEHICLE_SERVICE`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 MANDATORY_RATES_REQUIRED`.

### `DELETE /shops/{id}/services/{serviceId}`
- **Role:** `OWNER` (owner of shop only). Locks the shop row. Soft-deactivates (`active = false`) so existing booking FKs remain intact. For `APPROVED` and `SUSPENDED` shops, rejects deactivation that would leave mandatory rates incomplete (`409 MANDATORY_RATES_REQUIRED`).
- **Response `204 No Content`**
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 MANDATORY_RATES_REQUIRED`.

### `GET /shops/{id}/staff`
- **Role:** `OWNER` (owner of shop only).
- **Response `200 OK`:** `{ "items": [{ "userId": "uuid", "name": "Ravi", "phone": "9999988888", "email": null, "active": true, "mustChangePassword": true }] }`.

### `POST /shops/{id}/staff`
- **Role:** `OWNER` (owner of shop only). Creates a **new** `STAFF` user account with a temporary password (`mustChangePassword = true`) and links it to the shop (one active shop per staff user). **Phone is required; email is optional.**
- **Request:**
  ```json
  { "name": "Ravi", "phone": "9999988888", "email": null, "temporaryPassword": "TempPassword1!" }
  ```
- **Response `201 Created`:** Created staff assignment (`mustChangePassword: true`).
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 DUPLICATE_PHONE` / `DUPLICATE_EMAIL`.

### `PATCH /shops/{id}/staff/{userId}`
- **Role:** `OWNER` (owner of shop only). Activates/deactivates staff (`{ "active": false }`) or resets temp password (`{ "temporaryPassword": "..." }`, setting `mustChangePassword = true` and revoking sessions).
- **Response `200 OK`:** Updated staff record.
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`.

### `DELETE /shops/{id}/staff/{userId}`
- **Role:** `OWNER` (owner of shop only). Sets `shop_staff.active = false` and revokes the staff member's refresh tokens.
- **Response `204 No Content`**
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`.

---

## 6. Customer Bookings

### `POST /bookings`
- **Role:** `CUSTOMER`. Checks shop `APPROVED`, `openState == OPEN`, active `shop_fees` row (`0`-paise rows allowed for testing; no global flag), valid future slot (≤ 3 days ahead, 15-min grid), max 3 active `ONLINE` bookings per customer (`409 BOOKING_LIMIT_EXCEEDED`), no overlapping active booking for the same vehicle (`409 VEHICLE_TIME_CONFLICT`), locks shop row, expires overdue requests, checks capacity (keeping `WASHING`/`WAITING` occupying bays past `slot_end`), copies price & duration, creates as `REQUESTED` (`source: "ONLINE"`, holds capacity). `requestExpiresAt` is set to 10 minutes of shop opening time after creation, and never later than `slotStart`.
- **Request:**
  ```json
  {
    "shopId": "uuid",
    "serviceId": "uuid",
    "vehicleType": "HATCHBACK",
    "vehicleNumber": "MH12AB1234",
    "slotStart": "2026-12-29T05:00:00Z"
  }
  ```
- **Response `201 Created`:**
  ```json
  {
    "id": "uuid",
    "shopId": "uuid",
    "shopName": "Shine Point",
    "shopPhone": "9876543210",
    "serviceId": "uuid",
    "serviceName": "Normal Wash",
    "status": "REQUESTED",
    "token": null,
    "vehicleType": "HATCHBACK",
    "vehicleNumber": "MH12AB1234",
    "pricePaise": 25000,
    "durationMin": 25,
    "slotStart": "2026-12-29T05:00:00Z",
    "slotEnd": "2026-12-29T05:25:00Z",
    "requestExpiresAt": "2026-12-29T04:40:00Z"
  }
  ```
- **Errors:** `400 VALIDATION_ERROR`, `403 ONLINE_BOOKING_PAUSED` / `SHOP_CLOSED`, `404 NOT_FOUND`, `409 SLOT_FULL`.

### `GET /bookings/mine`
- **Role:** `CUSTOMER` (own bookings only).
- **Query params:** `scope` (`active | history | all`), `page`, `size`.
- **Response `200 OK`:** Paginated list with `shopName`, `shopPhone`, `serviceName`, live position, `waitRangeMin`, `token`, `status`, and `startCode` (decrypted from `start_code_encrypted` using `START_CODE_KEY`; included **only** while `status` is `ACCEPTED` or `WAITING`, removed once `WASHING` starts).

### `GET /bookings/{id}`
- **Role:** `CUSTOMER` (own booking), `STAFF` / `OWNER` (of that booking's shop).
- **Response `200 OK`:** Full booking details, receipt fields, queue position, `waitRangeMin`, and `events[]`. `startCode` is included **only** for the customer while `status` is `ACCEPTED` or `WAITING`; it is **never** returned to owner or staff, and is omitted once `WASHING` starts.
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`.

### `POST /bookings/{id}/cancel`
- **Role:** `CUSTOMER` (own booking), `STAFF` / `OWNER` (of that booking's shop). Allowed only before `WASHING` (`REQUESTED`, `ACCEPTED`, `WAITING`).
- **Request:** `{ "reason": "Running late" }` (**Required** for `STAFF`/`OWNER`; optional for `CUSTOMER`.)
- **Response `200 OK`:** Updated booking (`status: "CANCELLED"`).
- **Errors:** `400 VALIDATION_ERROR` (missing reason for staff/owner), `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

---

## 7. Public QR Walk-ins (No Account)

### `POST /public/shops/{id}/walk-ins`
- **Role:** Public. **Rate-limited.** Requires shop `APPROVED` and `openState != CLOSED` (`OPEN` and `BUSY` allowed; works even if monthly fee expired). Creates booking with `source: "QR_WALK_IN"` and `status: "REQUESTED"` — **does NOT hold capacity until accepted**. **`guestPhone` is required.** Allows at most **one pending (`REQUESTED`) QR request per phone per shop**. `requestExpiresAt = created_at + 10 min`. `slotStart` and `slotEnd` are set at request time and recalculated on accept.
- **Request:**
  ```json
  {
    "serviceId": "uuid",
    "vehicleType": "BIKE",
    "vehicleNumber": "MH12XY9876",
    "guestName": "Kiran",
    "guestPhone": "9876500000"
  }
  ```
- **Response `201 Created`:**
  ```json
  {
    "id": "uuid",
    "status": "REQUESTED",
    "trackingToken": "opaque-secret-token",
    "trackingUrl": "https://safora.example/track/opaque-secret-token",
    "pricePaise": 8000,
    "durationMin": 15,
    "requestExpiresAt": "2026-12-29T04:40:00Z"
  }
  ```
  *(Raw `trackingToken` is returned **only once**; backend stores only its SHA-256 hash.)*
- **Errors:** `400 VALIDATION_ERROR`, `403 SHOP_CLOSED`, `404 NOT_FOUND`, `409 PENDING_REQUEST_EXISTS`, `429 RATE_LIMITED`.

### `GET /public/bookings/{trackingToken}`
- **Role:** Public (knowledge of secret `trackingToken`).
- **Response `200 OK`:** Safe tracking view (`status`, `token`, `startCode` shown **only** while `ACCEPTED` or `WAITING`, removed once `WASHING` starts, `vehicleType`, `vehicleNumber`, `pricePaise`, `durationMin`, `position`, `waitRangeMin`, `shopName`, `shopPhone`, `requestExpiresAt`). No PII from other customers or other bookings.
- **Errors:** `404 NOT_FOUND`.

### `POST /public/bookings/{trackingToken}/cancel`
- **Role:** Public (knowledge of secret `trackingToken`). Allowed only before `WASHING`.
- **Response `200 OK`:** `{ "status": "CANCELLED" }`.
- **Errors:** `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

---

## 8. Partner Queue & Booking Lifecycle

### `POST /shops/{id}/walk-ins`
- **Role:** `STAFF`, `OWNER` (membership/ownership checked). Requires `openState != CLOSED` (`OPEN` and `BUSY` allowed). Creates booking with `source: "STAFF_WALK_IN"` and `status: "WAITING"`, immediately assigns a daily `W-NN` token, and **does not need a start code**. `guestPhone` and `guestName` are optional.
- **Request:**
  ```json
  {
    "serviceId": "uuid",
    "vehicleType": "SEDAN",
    "vehicleNumber": "MH12CD5678",
    "guestName": "Meera",
    "guestPhone": "9876501234"
  }
  ```
- **Response `201 Created`:** Booking with `status: "WAITING"`, `token: "W-02"`, `arrivedAt`, `acceptedAt`, `pricePaise`, `durationMin`.
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN` / `SHOP_CLOSED`, `404 NOT_FOUND`, `409 SLOT_FULL`.

### `GET /shops/{id}/queue`
- **Role:** `STAFF`, `OWNER` (membership/ownership checked). Polled every 10–15s. Triggers lazy expiry check or reads already-expired `REQUESTED` rows. **Never includes `startCode`.**
- **Query params:** `date` (`YYYY-MM-DD` IST, default today).
- **Response `200 OK`:**
  ```json
  {
    "shopId": "uuid",
    "bays": 2,
    "openState": "OPEN",
    "onlineBookingEnabled": true,
    "requests": [],
    "accepted": [],
    "waiting": [],
    "washing": [],
    "done": []
  }
  ```
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`.

### `POST /bookings/{id}/accept`
- **Role:** `STAFF`, `OWNER`. Allowed even if `openState == CLOSED` (finishing existing requests), **blocked** if shop is `SUSPENDED` or `PENDING` (`403 FORBIDDEN`). Locks shop row and expires overdue requests first (cannot accept an expired booking). For `QR_WALK_IN`, recalculates `slotStart`/`slotEnd` (from current time + `durationMin`) and checks bay capacity (after the 10-minute grace period, overdue `ACCEPTED` bookings no longer block walk-ins). Transitions `REQUESTED → ACCEPTED`, assigns daily `A-NN` (`ONLINE`) or `W-NN` (`QR_WALK_IN`) token, sets `acceptedAt`, and generates a 4-digit single-use start code (encrypted with `START_CODE_KEY`, shown only to customer/tracking link, **omitted** from this response).
- **Response `200 OK`:** Updated booking (`status: "ACCEPTED"`, `token: "A-01"`). No `startCode` returned.
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION` (e.g., already auto-rejected), `409 SLOT_FULL` (`QR_WALK_IN` cannot fit).

### `POST /bookings/{id}/reject`
- **Role:** `STAFF`, `OWNER`. Allowed even if `openState == CLOSED`. Transitions `REQUESTED → REJECTED` and sets `start_code_encrypted = NULL`.
- **Request:** `{ "reason": "Bay maintenance" }` (optional).
- **Response `200 OK`:** Updated booking (`status: "REJECTED"`).
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

### `POST /bookings/{id}/arrive`
- **Role:** `STAFF`, `OWNER`. Transitions `ACCEPTED → WAITING`, sets `arrivedAt`. For `ONLINE` bookings, refused before the booking date (IST) with `409 INVALID_STATUS_TRANSITION`.
- **Response `200 OK`:** Updated booking (`status: "WAITING"`).
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

### `PATCH /bookings/{id}/vehicle`
- **Role:** `STAFF`, `OWNER`. Corrects `vehicleType` before `WASHING` (`REQUESTED`, `ACCEPTED`, `WAITING`) with `customerConfirmed: true` (sufficient for v1). **Skips the capacity check** when `source == "QR_WALK_IN"` and `status == "REQUESTED"` (checked on `/accept`). Otherwise re-checks capacity if the new wash duration is longer and returns `409 SLOT_FULL` if it collides with a booked slot. Logs old/new `vehicleType`, `pricePaise`, and `durationMin` in `booking_events` (`event_type = 'VEHICLE_CORRECTED'`).
- **Request:**
  ```json
  { "vehicleType": "SUV", "customerConfirmed": true, "note": "Customer confirmed SUV rate at counter" }
  ```
- **Response `200 OK`:** Updated booking with new `vehicleType`, `pricePaise`, `durationMin`, and `slotEnd`.
- **Errors:** `400 VALIDATION_ERROR` (`customerConfirmed` must be `true` / price missing for new vehicle type), `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION` / `SLOT_FULL`.

### `POST /bookings/{id}/start`
- **Role:** `STAFF`, `OWNER`. **Rate-limited + DB `start_code_attempts` (max 5).**
  - Allowed from `WAITING`, or from `ACCEPTED` (records `ACCEPTED → WAITING` and `WAITING → WASHING` together in one transaction). For `ONLINE` bookings, refused before the booking date (IST) with `409 INVALID_STATUS_TRANSITION`.
  - `ONLINE` and `QR_WALK_IN` bookings require matching the 4-digit `startCode` against the value decrypted with `START_CODE_KEY`, or `bypassStartCode: true` (records `start_code_bypassed = true` and `START_CODE_BYPASSED` event with `reason`). `STAFF_WALK_IN` bookings (`start_code_encrypted IS NULL`) do not require a start code.
  - Sets `start_code_encrypted = NULL` once `WASHING` starts.
- **Request:**
  ```json
  { "startCode": "4821", "bypassStartCode": false, "reason": null }
  ```
- **Response `200 OK`:** Updated booking (`status: "WASHING"`, `arrivedAt`, `startedAt`).
- **Errors:** `400 VALIDATION_ERROR`, `401 INVALID_START_CODE`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION` / `NO_FREE_BAY`, `429 START_CODE_LOCKED` / `RATE_LIMITED`.

### `POST /bookings/{id}/done`
- **Role:** `STAFF`, `OWNER`. Transitions `WASHING → DONE`, sets `finishedAt`.
- **Response `200 OK`:** Updated booking (`status: "DONE"`).
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

### `POST /bookings/{id}/paid`
- **Role:** `STAFF`, `OWNER`. Transitions `DONE → PAID`, sets `paidAt` and `paidMode`.
- **Request:** `{ "paidMode": "UPI" }` (`CASH | UPI | CARD | OTHER`).
- **Response `200 OK`:** Updated booking (`status: "PAID"`, `paidMode: "UPI"`, `paidAt`).
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

### `POST /bookings/{id}/no-show`
- **Role:** `STAFF`, `OWNER`. Transitions **`ACCEPTED` → `NO_SHOW`** only, **after** the 10-minute grace period past `slotStart` has ended (`409 INVALID_STATUS_TRANSITION` before that). Sets `start_code_encrypted = NULL`.
- **Request:** `{ "note": "More than 10 min late" }` (optional).
- **Response `200 OK`:** Updated booking (`status: "NO_SHOW"`).
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

---

## 9. Partner Earnings, Fees & Counter QR

### `GET /shops/{id}/earnings`
- **Role:** `OWNER` (owner of shop only).
- **Query params:** `from` (`YYYY-MM-DD` IST), `to` (`YYYY-MM-DD` IST). Defaults to today IST.
- **Response `200 OK`:**
  ```json
  {
    "shopId": "uuid",
    "from": "2026-12-29",
    "to": "2026-12-29",
    "totalBookings": 14,
    "totalPaise": 385000,
    "byPaymentMode": { "CASH": 120000, "UPI": 235000, "CARD": 30000, "OTHER": 0 }
  }
  ```
- **Errors:** `400 VALIDATION_ERROR`, `403 FORBIDDEN`, `404 NOT_FOUND`.

### `GET /shops/{id}/fees`
- **Role:** `OWNER` (owner of shop only). Shows fee status/expiry and history.
- **Response `200 OK`:** `{ "onlineBookingEnabled": true, "currentValidTo": "2027-01-31T18:29:59Z", "items": [ /* fee records */ ] }`.

### `GET /shops/{id}/qr`
- **Role:** `OWNER`, `STAFF` (membership/ownership checked). Returns the counter QR walk-in payload/URL for printing.
- **Response `200 OK`:** `{ "shopId": "uuid", "walkInUrl": "https://safora.example/walk-in/{shopId}" }`.

---

## 10. Admin

*(All `/admin/**` endpoints require `ROLE_ADMIN` with completed TOTP 2FA.)*

### `GET /admin/shops`
- **Query params:** `status` (`PENDING | APPROVED | REJECTED | SUSPENDED`), `page`, `size`.
- **Response `200 OK`:** Paginated shop list for review/management.

### `GET /admin/shops/{id}`
- **Response `200 OK`:** Full shop record, owner contact info, `photos[]`, `documents[]` metadata (no permanent URLs), `services[]` & `prices[]`, `hours[]`, `approvals[]`, and active fee summary.
- **Errors:** `404 NOT_FOUND`.

### `GET /admin/shops/{id}/documents/{docId}/url`
- **Role:** `ADMIN` only. Generates a short-lived signed ImageKit URL (`ik-t`, `ik-s`) for viewing a private document (`ADDRESS_PROOF`, `OWNER_ID`, `GST_PROOF`).
- **Response `200 OK`:** `{ "url": "https://ik.imagekit.io/...?ik-t=...&ik-s=...", "expiresInSeconds": 300 }`.
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`, `503 MEDIA_NOT_CONFIGURED`.

### `POST /admin/shops/{id}/decision`
- **Role:** `ADMIN`. Logs an immutable row in `approvals` and updates `shops.status`.
- **Request:** `{ "decision": "APPROVED", "reason": null }` (`APPROVED | REJECTED | SUSPENDED | REINSTATED`; `reason` required for `REJECTED` and `SUSPENDED`).
- **Response `200 OK`:** Updated shop status + approval entry.
- **Errors:** `400 VALIDATION_ERROR`, `404 NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`.

### `GET /admin/shops/{id}/fees`
- **Role:** `ADMIN`. Returns paginated fee history for a shop.

### `POST /admin/shops/{id}/fees`
- **Role:** `ADMIN`. Records a fee period (amount set explicitly per record; `0`-paise rows are the only mechanism for testing free periods — no global flag).
- **Request:**
  ```json
  {
    "amountPaise": 0,
    "validFrom": "2026-12-29T00:00:00Z",
    "validTo": "2027-01-29T00:00:00Z",
    "reference": "TEST-FREE-001",
    "note": "Pilot testing free period"
  }
  ```
- **Response `201 Created`:** Created fee record.
- **Errors:** `400 VALIDATION_ERROR` (`validTo <= validFrom` or `amountPaise < 0`), `404 NOT_FOUND`.

---

## 11. Notifications & Health

### `POST /device-tokens`
- **Role:** Any signed-in user. Registers or reassigns an Expo push token to the caller.
- **Request:** `{ "pushToken": "ExponentPushToken[...]", "platform": "ANDROID" }`
- **Response `201 Created`:** `{ "id": "uuid", "pushToken": "...", "platform": "ANDROID" }`.
- **Errors:** `400 VALIDATION_ERROR`, `401 UNAUTHENTICATED`.

### `DELETE /device-tokens/{id}`
- **Role:** Any signed-in user (own token only).
- **Response `204 No Content`**
- **Errors:** `403 FORBIDDEN`, `404 NOT_FOUND`.

### `GET /health/live`
- **Role:** Public (`GET /api/v1/health/live`). Lightweight liveness probe for frequent host health checks. Does **not** query the database (avoids keeping serverless PostgreSQL awake).
- **Response `200 OK`:** `{ "status": "UP", "timestamp": "2026-12-29T07:30:00Z" }`.

### `GET /health`
- **Role:** Public (`GET /api/v1/health`). Readiness/health check that verifies PostgreSQL connectivity (`SELECT 1`).
- **Response `200 OK`:** `{ "status": "UP", "database": "UP", "timestamp": "2026-12-29T07:30:00Z" }`.
- **Response `503 Service Unavailable`:** `{ "status": "DOWN", "database": "DOWN", "timestamp": "2026-12-29T07:30:00Z" }`.
