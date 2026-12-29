# Safora project blueprint

Version 2, 29 December 2026

## Scope
Safora lets customers find a car or bike wash, compare rates, book or join a queue, and pay at the shop. Version 1 has a web app, a customer mobile app, a partner app for shops and one backend. The mobile apps are Android APKs for testing. Online payment, ratings and loyalty rewards come later.

## Architecture
```
Customer app (Expo)   Partner app (Expo)   Web app (React)
          \                  |                 /
       HTTPS + JWT     HTTPS + JWT    Same-origin proxy
          \                  |        (Cloudflare Pages
           \                 |         + HttpOnly cookie)
                 Spring Boot API (Docker)
           /                 |                 \
  Neon PostgreSQL       ImageKit         Expo push
                  (V2 JWT uploads;
                   private docs)
```
Backend modules: auth, users, shops, services, vehicles, bookings, queue, admin, fees, media, notifications. Only the backend decides price, capacity, queue order and permissions. Queue screens refresh every 10 to 15 seconds. OTP delivery sits behind a provider interface, with a dummy OTP allowed only in non-production environments. Rate limiting uses an in-memory store for a single instance; login lockouts and start-code attempts are persisted in PostgreSQL.

| Layer | Choice |
|---|---|
| Web | React, Vite, TypeScript, Tailwind CSS, React Router, TanStack Query, Framer Motion, Leaflet |
| Mobile | React Native, Expo, Expo Router, react-native-maps, Expo SecureStore |
| Backend | Java 21, Spring Boot, Spring Security, JPA, Flyway |
| Testing | JUnit, Mockito, Testcontainers, Postman |

## Roles and permissions
| Action | Customer | Staff | Owner | Admin |
|---|---|---|---|---|
| Browse shops and book | Yes | No | No | No |
| Manage saved vehicles | Yes | No | No | No |
| Manage the shop queue | No | Yes | Yes | No |
| Change rates, hours, staff, open state | No | No | Yes | No |
| Approve, reject, suspend or reinstate shops | No | No | No | Yes |
| Record shop fees | No | No | No | Yes |

Every request is checked for both role and ownership. Admin accounts have no public sign-up; creation, TOTP setup and TOTP reset are performed via a server command. Owners create new staff accounts with a temporary password that must be changed at first login. Phone is required for everyone; email is required for customers, owners and admins, optional for staff. Login accepts phone or email.

## Database
All mutable tables have `id` (UUID), `created_at` and `updated_at`. Append-only tables (`booking_events`, `approvals`) have `id` and `created_at` only (no `updated_at`). Money is stored in paise as integers; prices are GST-inclusive. Times are stored in UTC and shown in IST. Deleted user accounts are anonymized while preserving booking history. See [database.md](file:///c:/dev/safora/docs/database.md) for the full schema, constraints, indexes and ER diagram.

| Table | Main columns | Rules |
|---|---|---|
| users | name, phone, email, password_hash, role, status, must_change_password, failed_login_attempts, locked_until, privacy_accepted_at | status: ACTIVE, SUSPENDED, DELETED; active phone and email unique; deleted accounts anonymized |
| refresh_tokens | user_id, token_hash, expires_at, revoked_at, replaced_by_id | revocable, stored hashed |
| otp_challenges | phone, purpose, code_hash, attempts, expires_at, consumed_at | used for non-admin OTP flows; dummy OTP disabled in prod |
| user_mfa | user_id, method, secret_encrypted, enabled, verified_at | TOTP two-step login for admins |
| shops | owner_id, name, phone, address, city, pin_code, latitude, longitude, bays, shop_type, status, open_state, gstin | status: PENDING, APPROVED, REJECTED, SUSPENDED; open_state: OPEN, BUSY, CLOSED; shop_type: BIKE, CAR, BOTH; bays at least 1 |
| shop_staff | shop_id, user_id, active | one row per shop and user; at most one active shop per staff user |
| shop_hours | shop_id, weekday, opens_at, closes_at, closed | one row per weekday (1=Mon to 7=Sun) |
| shop_photos | shop_id, kind, imagekit_file_id, file_path, url, sort_order | public shop photos; kind includes FRONT (required), GALLERY |
| shop_documents | shop_id, kind, imagekit_file_id, file_path, mime_type, size_bytes | private files; ADDRESS_PROOF required; OWNER_ID and GST_PROOF optional; never store Aadhaar numbers; short-lived signed URLs for admin and owning shop only |
| services | shop_id, name, type, description, active | type: BIKE_WASH, CAR_NORMAL, CAR_PREMIUM, CUSTOM |
| service_prices | service_id, vehicle_type, price_paise, duration_min | vehicle: BIKE, HATCHBACK, SEDAN, SUV; unique per service and vehicle; type restrictions enforced |
| vehicles | customer_id, vehicle_type, number | number stored in capitals |
| shop_daily_counters | shop_id, service_date_ist, online_seq, walkin_seq | daily per-shop token counters (IST) for A-NN and W-NN |
| bookings | shop_id, customer_id (optional), guest_name, guest_phone, service_id, vehicle_type, vehicle_number, source, token, slot_start, slot_end, status, price_paise, duration_min, start_code_encrypted, start_code_attempts, start_code_bypassed, tracking_token_hash, arrived_at, accepted_at, started_at, finished_at, paid_at, paid_mode, cancel_reason, request_expires_at | source: ONLINE, QR_WALK_IN, STAFF_WALK_IN; paid_mode: CASH, UPI, CARD, OTHER; price and duration copied at booking; start code encrypted with `START_CODE_KEY` and set to `NULL` once washing starts or booking reaches a final state |
| booking_events | booking_id, from_status, to_status, event_type, actor_id, note, metadata | append-only, never edited, no updated_at |
| approvals | shop_id, admin_id, decision, reason | append-only, no updated_at; decision: APPROVED, REJECTED, SUSPENDED, REINSTATED; reason required on rejection |
| shop_fees | shop_id, admin_id, amount_paise, valid_from, valid_to, reference, note | amount set by admin per record (no default); testing free period uses `0`-paise rows only (no global flag); decides whether online booking is open |
| device_tokens | user_id, push_token, platform | used for Expo push notifications |

## APIs
All paths start with `/api/v1`. See [api.md](file:///c:/dev/safora/docs/api.md) for full request, response, role and error specifications.

| Area | Main endpoints |
|---|---|
| Auth & user | `POST /auth/register`, `POST /auth/login`, `POST /auth/admin/verify-totp`, `POST /auth/refresh`, `POST /auth/logout`, `POST /auth/change-password`, `POST /auth/otp/request`, `POST /auth/otp/verify`, `GET /users/me`, `DELETE /users/me` |
| Vehicles | `GET /vehicles`, `POST /vehicles`, `PUT /vehicles/{id}`, `DELETE /vehicles/{id}` |
| Shops & media | `GET /shops?lat=&lng=&pinCode=&vehicle=&sort=`, `GET /shops/{id}`, `GET /shops/{id}/slots`, `GET /shops/mine`, `POST /shops`, `PUT /shops/{id}`, `POST /shops/{id}/resubmit`, `POST /shops/{id}/media/signature`, `POST /shops/{id}/photos`, `DELETE /shops/{id}/photos/{photoId}`, `POST /shops/{id}/documents` |
| Services & staff | `POST /shops/{id}/services`, `PUT /shops/{id}/services/{serviceId}`, `DELETE /shops/{id}/services/{serviceId}`, `GET /shops/{id}/staff`, `POST /shops/{id}/staff`, `PATCH /shops/{id}/staff/{userId}`, `DELETE /shops/{id}/staff/{userId}` |
| Bookings & queue | `POST /bookings`, `GET /bookings/mine`, `GET /bookings/{id}`, `POST /bookings/{id}/cancel`, `POST /public/shops/{id}/walk-ins`, `GET /public/bookings/{trackingToken}`, `POST /public/bookings/{trackingToken}/cancel`, `POST /shops/{id}/walk-ins`, `GET /shops/{id}/queue`, `POST /bookings/{id}/accept`, `POST /bookings/{id}/reject`, `POST /bookings/{id}/arrive`, `PATCH /bookings/{id}/vehicle`, `POST /bookings/{id}/start`, `POST /bookings/{id}/done`, `POST /bookings/{id}/paid`, `POST /bookings/{id}/no-show` |
| Earnings, fees & QR | `GET /shops/{id}/earnings`, `GET /shops/{id}/fees`, `GET /shops/{id}/qr` |
| Admin | `GET /admin/shops?status=PENDING`, `GET /admin/shops/{id}`, `GET /admin/shops/{id}/documents/{docId}/url`, `POST /admin/shops/{id}/decision`, `GET /admin/shops/{id}/fees`, `POST /admin/shops/{id}/fees` |
| Notifications & ops | `POST /device-tokens`, `DELETE /device-tokens/{id}`, `GET /health/live`, `GET /health` |

Errors use one shape: `code`, `message`, `fields`. Use 400 for bad input, 401 for not signed in, 403 for not allowed, 404 for not found, 409 for a full slot or wrong status, and 429 for too many tries.

`POST /auth/refresh` requires only a valid refresh token (web sends it in an `HttpOnly` cookie via the Cloudflare Pages same-origin proxy; mobile sends it from Expo SecureStore).

A walk-in from the counter QR gets a secret tracking link backed by a hashed tracking token, so no account is needed.

## Screens
| App | Screen | Key content and checks |
|---|---|---|
| Customer (web and mobile) | Sign up and login | 10-digit phone, valid email, password of 8 or more characters |
| Customer | Shops | List and map, sort by nearest, cheapest, shortest wait; search by PIN code; shows closed, busy and walk-in-only states |
| Customer | Shop details | Photos, hours, services, rates by vehicle, directions, call (`shops.phone`) |
| Customer | Booking | Vehicle, number, service, slot (up to 3 days ahead, 15-min starts), price summary (GST-inclusive) |
| Customer | Token | Token (`A-NN` / `W-NN`), position, wait range, start code (cleared to `NULL` once washing starts), cancel |
| Customer | History | Past washes and receipts |
| Partner (web and mobile) | Registration | Owner and shop details, shop phone, map pin, shop type, required front photo and address proof, optional owner ID and GST proof (never Aadhaar numbers), bays, hours, mandatory rates |
| Partner | Today | Requests, waiting, washing, done; large action buttons including arrive, start, vehicle correction, done, paid, no-show and cancel with reason |
| Partner | Add walk-in | Vehicle type, number, service, optional guest name and phone |
| Partner | Services | Standard and custom services with vehicle-type checks |
| Partner | Earnings and settings | Daily totals by payment mode (`CASH`, `UPI`, `CARD`, `OTHER`), staff (create with temp password), open state (`OPEN`, `BUSY`, `CLOSED`), fee expiry, counter QR |
| Admin (web only) | Login | TOTP two-step login, no public sign-up (creation, TOTP setup and reset via server command) |
| Admin | Shop review | Short-lived links to private documents, photos, location, rates, approve or reject with reason |
| Admin | Shops and fees | Suspend, reinstate, record fees (custom amount per record; `0`-paise rows for testing free period, no global flag), view history |

## Main flows
**Shop registration.** Owner signs up, fills the form, uploads media via ImageKit V2 JWT-signed uploads (shop front photo and address proof required; owner ID and GST proof optional; never Aadhaar numbers), sets mandatory rates (`BIKE_WASH` for bike shops; `CAR_NORMAL` and `CAR_PREMIUM` for hatchback, sedan and SUV for car shops; both for `BOTH`), and submits. The shop is `PENDING`. Admin checks the documents and location, then approves or rejects with a reason. A rejected owner can correct and resubmit. If an `APPROVED` shop changes its name, address, PIN code, map pin, shop type, or address proof, it returns to `PENDING` (logged in `audit_log`) until an admin approves it again. Required `FRONT` photo and `ADDRESS_PROOF` document of an `APPROVED` shop can be replaced, but not deleted.

**Online booking.** Customer picks a shop, vehicle, service and 15-minute start slot (up to 3 days ahead). The backend locks the shop's schedule, checks capacity using the service duration and creates the booking as `REQUESTED` (holding capacity). It expires after 10 minutes of shop opening time, and never later than `slot_start`. When the shop accepts, the customer gets a daily `A-NN` token and a 4-digit start code (shown only to the customer until washing starts).

**Walk-in.** A customer scanning the counter QR (`QR_WALK_IN`, `guestPhone` required) creates a `REQUESTED` booking (**does not** hold capacity until accepted; max one pending QR request per phone per shop, plus rate limits; expires after 10 minutes; `slot_start` and `slot_end` set at request time and recalculated on accept) and receives a secret tracking link backed by a hashed tracking token. When staff accepts, capacity is checked and the booking receives a `W-NN` token plus a 4-digit start code (shown only on the tracking link until washing starts). A staff-added walk-in (`STAFF_WALK_IN`, `guestPhone` optional) starts directly as `WAITING` with a `W-NN` token and does not need a start code.

**Start and finish.** When the customer arrives, staff marks `WAITING` via `/arrive`. When washing begins, staff enters the 4-digit start code (for `ONLINE` and `QR_WALK_IN`; `STAFF_WALK_IN` does not need one) or bypasses with audit logging, and status becomes `WASHING` (`start_code_encrypted` set to `NULL`). If `/start` is called while still `ACCEPTED`, the backend records arrival and start together in one transaction. Staff may correct the vehicle type before `WASHING` with `customerConfirmed: true` (skipped for pending `QR_WALK_IN` requests and checked on accept; otherwise returns `409 SLOT_FULL` if the longer wash collides with a booked slot; logged in `booking_events`). Staff taps Done, collects payment and marks Paid with `paid_mode`.

**Cancellation and no-show.** A customer can cancel before `WASHING`. Staff or owner can cancel before `WASHING` with a reason. An online `REQUESTED` booking expires after 10 minutes of shop opening time, and never later than `slot_start` (auto-rejected); a `QR_WALK_IN` `REQUESTED` booking expires after 10 minutes. Only an `ACCEPTED` booking can be marked `NO_SHOW` (e.g., customer more than 10 minutes late).

## Business rules
**Statuses.** `REQUESTED` → `ACCEPTED` → `WAITING` (arrived) → `WASHING` → `DONE` → `PAID`. `REQUESTED` can become `REJECTED` (manually or auto-rejected: `ONLINE` requests after 10 minutes of shop opening time and never later than `slot_start`; `QR_WALK_IN` requests after 10 minutes). Any status before `WASHING` (`REQUESTED`, `ACCEPTED`, `WAITING`) can become `CANCELLED` (by customer, tracking-link holder, staff or owner with reason). Only `ACCEPTED` can become `NO_SHOW`. Calling `/start` on `ACCEPTED` records `ACCEPTED → WAITING` and `WAITING → WASHING` together. Any other change is refused with `409`.

**Tokens.** Format `A-NN` (`ONLINE`) or `W-NN` (`QR_WALK_IN` and `STAFF_WALK_IN`), zero-padded to at least 2 digits, assigned on acceptance (or creation for `STAFF_WALK_IN`), and reset daily per shop at midnight IST.

**Capacity.** Bookings hold bay capacity in `ACCEPTED`, `WAITING`, and `WASHING` states, and `ONLINE` bookings also hold capacity while `REQUESTED`. `QR_WALK_IN` `REQUESTED` bookings do **not** hold capacity until accepted (`slot_start` and `slot_end` are recalculated and capacity is checked on accept). A `WASHING` or `WAITING` booking continues to occupy a bay even after its `slot_end` has passed so overruns never free a bay early. After the 10-minute grace period past `slot_start`, an `ACCEPTED` booking no longer blocks walk-ins. Each customer may have at most 3 active `ONLINE` bookings, and overlapping active bookings for the same vehicle are blocked. At any moment, overlapping bookings (`[slot_start, slot_end)`, where `slot_end = slot_start + duration_min`) must not exceed the shop's `bays`. Lowering `bays` returns `409` if current or future bookings would be left without a bay. Check and insert/accept happen in one transaction with a lock on the shop row.

**QR walk-in limits.** At most one pending (`REQUESTED`) QR walk-in request per phone per shop, plus in-memory rate limits.

**Booking slots.** Customers can book up to 3 days ahead. Slot start times are every 15 minutes within `shop_hours` (where `slot_start + duration_min <= closes_at`). Past slots today are not offered.

**Queue order.** Online customers who arrive on time keep their slot. Walk-ins fill the gaps in order of acceptance, only if the wash will not delay a booked slot.

**Wait time.** Set each bay's next free time from the wash in progress. Assign waiting vehicles in order to the earliest free bay, allowing for booked slots. Show the earliest free time as a range of 10 minutes.

**Start code.** 4-digit, single use, **encrypted with its own key (`START_CODE_KEY`)**, not hashed. Issued for `ONLINE` bookings and `QR_WALK_IN` walk-ins (`STAFF_WALK_IN` does not need one). Shown **only** to the customer (app or QR tracking link), **never** to owner or staff, and **set to `NULL`** when `WASHING` starts or the booking reaches a final state (`REJECTED`, `CANCELLED`, `NO_SHOW`). Five tries at most (`start_code_attempts` stored in PostgreSQL). Staff may start without it (`start_code_bypassed = true`), with the action recorded in `booking_events`.

**Shop open states.** `OPEN`: allows new online bookings and walk-ins (QR and staff). `BUSY`: blocks new online bookings, allows new QR and staff walk-ins. `CLOSED`: blocks **new** requests only (online bookings, QR walk-ins, and staff walk-ins); staff can still accept or reject existing requests and finish the queue. If a shop is `SUSPENDED` or back to `PENDING`, new requests and accepting pending requests are blocked, while existing accepted bookings can still be finished or cancelled.

**Shop fee.** Flat fee set by admin per record (no default amount), paid in advance. Testing free period uses `0`-paise `shop_fees` rows only (no global flag). When expired, the shop stays listed in search with online booking turned off; walk-ins still work.

**Service and vehicle rules.** `BIKE_WASH` is restricted to `BIKE`. `CAR_NORMAL` and `CAR_PREMIUM` are restricted to `HATCHBACK`, `SEDAN`, and `SUV`. `CUSTOM` services may use any vehicle type the shop serves. A bike shop must provide `BIKE_WASH` price and duration for `BIKE`. A car shop must provide `CAR_NORMAL` and `CAR_PREMIUM` prices and durations for `HATCHBACK`, `SEDAN`, and `SUV`. A `BOTH` shop must provide all of them.

**Price changes.** Prices are GST-inclusive and copied into the booking at creation; later rate changes apply to new bookings only. Staff may correct the vehicle type before `WASHING` with `customerConfirmed: true`; capacity check is skipped for pending `QR_WALK_IN` requests (checked on accept), and otherwise returns `409 SLOT_FULL` if the longer wash collides with a booked slot; the change is logged in `booking_events`.

## Design
| Item | Choice |
|---|---|
| Background and cards | #F7FBFF and #FFFFFF |
| Text and muted text | #14324A and #536B7F |
| Primary and water accent | #1565D8 and #22B8CF |
| Fonts | Sora for headings, Inter for text |
| Motion | Waves and bubbles on the landing page, queue progress, booking success |

Respect reduced motion. Buttons are at least 44 px high, and status always has a text label as well as a colour. Every screen needs loading, empty and error states.

## Security
- Passwords hashed with BCrypt; short-lived access tokens and revocable hashed refresh tokens in PostgreSQL.
- Web uses `HttpOnly` cookies proxied same-origin through Cloudflare Pages; mobile uses Expo SecureStore.
- Admin accounts are created via a server command; TOTP setup and reset are also performed via the server command.
- Staff accounts are created by owners with a temporary password that must be changed at first login (one active shop per staff user).
- Start codes are encrypted with a dedicated `START_CODE_KEY`, shown only to the customer, never to owner or staff, and set to `NULL` when washing starts or the booking reaches a final state.
- In-memory rate limits (single instance) on login, OTP, walk-in requests and start codes.
- Login lockouts (`failed_login_attempts`, `locked_until`) and start-code attempts persisted in PostgreSQL.
- Input validation on the server; file type and size limits (5 MB, photo/doc caps) for uploads; ImageKit V2 JWT-signed uploads with server-side post-upload verification.
- Private storage and short-lived signed links for ID and address proof documents. Collect only the proof needed; never store Aadhaar numbers.
- Secrets only in environment variables. CORS allows only the Safora web address when direct cross-origin requests are enabled.
- The dummy OTP is disabled in production; OTP delivery sits behind an interface.
- A privacy notice and account deletion (anonymize PII while preserving booking history) before real users join.

## Testing
| Area | Must pass |
|---|---|
| Booking | Two people cannot take the last slot; online `REQUESTED` holds capacity and expires after 10 min of shop opening time (≤ `slot_start`); QR walk-in `REQUESTED` does not hold capacity until accepted and enforces 1 pending request per phone per shop; Phase 5 must test that accepting and expiring the same booking at once can never accept an expired booking |
| Permissions | One shop or customer cannot read another's data; admin TOTP and forced staff password change enforced |
| Statuses | Invalid changes are refused; `/start` on `ACCEPTED` records arrival + start; `NO_SHOW` only from `ACCEPTED` |
| Wait time | Correct with 1, 2 and 3 bays and booked slots |
| Start code | Wrong, reused and repeated attempts (max 5) fail; bypass is audited |
| Devices | Phone browser, two Android phones, slow network |
| Recovery | A database backup can be restored |

## Deployment
| Part | Service | Settings |
|---|---|---|
| Database | Neon | DATABASE_URL, DATABASE_USER, DATABASE_PASSWORD |
| Backend | Render (Singapore, free) | JWT_SECRET, MFA_ENCRYPTION_KEY, START_CODE_KEY, IMAGEKIT_PUBLIC_KEY, IMAGEKIT_PRIVATE_KEY, IMAGEKIT_URL_ENDPOINT, ALLOWED_ORIGIN, PROXY_SHARED_SECRET |
| Web | Cloudflare Pages | VITE_API_BASE_URL (same-origin `/api` proxy to backend) |
| APKs | Expo EAS | EXPO_PUBLIC_API_URL |

Release order: run tests, back up the database, deploy the backend with Flyway migrations, deploy the web app, then build the APKs. Free plans are for development and testing, so review hosting before real shops depend on it.

## Build phases
| Phase | Work | Done when |
|---|---|---|
| 1 | Design, tables, APIs | Every screen's data has a table |
| 2 | Repo, backend, database, first deploy | Live health check works |
| 3 | Login and roles | Permission tests pass |
| 4 | Shops and admin approval | Only approved shops show |
| 5 | Booking, queue, walk-ins | Capacity tests pass |
| 6 | Web app and map | Full flow works on a phone |
| 7 | Partner app | A shop runs a day's queue |
| 8 | Customer app | Bookings reach the Partner app |
| 9 | Testing and pilot | A week with 2 to 3 shops, no lost bookings |
| 10 | Release | Web live and APKs installed |
