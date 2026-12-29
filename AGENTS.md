# AGENTS.md — Safora Project Rules

## Current Phase
- **Active phase:** Phase 6 — Web app and map (Step 6.1: design system, landing page, auth, and Cloudflare Pages proxy in `web/`).
- Work **only** on the current phase. Do not write mobile UI features or jump ahead to later phases until the user explicitly advances the phase.

## Monorepo Layout
- `backend/` — Java 21, Spring Boot, Spring Security, JPA, Flyway (PostgreSQL on Neon, Docker on Render — Singapore, free).
- `web/` — React, Vite, TypeScript, Tailwind CSS, React Router, TanStack Query, Framer Motion, Leaflet (Cloudflare Pages with same-origin `/api` proxy).
- `customer-app/` — React Native, Expo, Expo Router, `react-native-maps`, Expo SecureStore (Android APK via EAS).
- `partner-app/` — React Native, Expo, Expo Router, Expo SecureStore (Android APK via EAS).
- `docs/` — Project blueprint, database schema, API specification, and UI prototype.

## Core Rules
1. **Follow the blueprint:** Treat [docs/blueprint.md](file:///c:/dev/safora/docs/blueprint.md), [docs/database.md](file:///c:/dev/safora/docs/database.md), and [docs/api.md](file:///c:/dev/safora/docs/api.md) as the source of truth for scope, architecture, roles, schema, API contracts, design tokens, and security. Keep docs updated when approved decisions change.
2. **Work only on the current phase:** Check the Build phases table in `docs/blueprint.md`. Avoid speculative abstractions or features outside v1 (no online payments, ratings, or loyalty rewards).
3. **Never read out, log, or commit secrets:** Do not read out, print, log, or commit `.env` files, API keys, JWT secrets, encryption keys (`MFA_ENCRYPTION_KEY`, `START_CODE_KEY`), ImageKit credentials (`IMAGEKIT_PRIVATE_KEY`), database passwords, real personal data, or Aadhaar numbers. Use environment variables only. Ensure dummy OTP is disabled in production.
4. **No push, merge, or delete without approval:** Do not `git push`, merge branches, or delete files/branches without explicit user approval. Merge from the terminal after green checks — no pull requests. Also ask before switching frameworks/libraries, adding paid services, or changing locked design/domain decisions.
5. **Run tests before saying a task is done:** Run all relevant automated tests/checks for the area you changed (JUnit/Mockito/Testcontainers for backend, typecheck/lint/tests for web/mobile) before reporting completion. If a task is docs-only or tests cannot run in the environment, state clearly what was verified and what was not.

## Domain & Engineering Invariants
- **Backend is authoritative:** Only the backend decides price, capacity, queue order, wait time, token numbers, and permissions.
- **Role + ownership checks:** Every protected endpoint must verify both the caller's role and ownership/shop membership.
- **Money & time:** Store money as integer `paise` (GST-inclusive). Store timestamps in UTC (`TIMESTAMPTZ`) and display in IST (`Asia/Kolkata`).
- **Database changes:** Use versioned Flyway migrations. Never modify an already-applied migration. Append-only tables (`booking_events`, `approvals`, `audit_log`) have no `updated_at` and are never updated or deleted.
- **Privacy & media:** Never store Aadhaar numbers. Use ImageKit Upload API V2 JWT-signed uploads (`IMAGEKIT_PRIVATE_KEY` stays server-side only) and verify uploaded files server-side (folder, MIME, size, private flag). Shop documents are private and accessed only via short-lived signed URLs by admins and the owning shop. Deleted user accounts must be anonymized while preserving booking history.
- **API contract:** Prefix endpoints with `/api/v1`. Return errors using `{ code, message, fields }`. Respect the exact booking state-transition matrix in `docs/api.md`.
- **Auth transports:** Web uses `HttpOnly` cookies through the Cloudflare Pages same-origin proxy; mobile uses Expo SecureStore. Admin creation, TOTP setup, and TOTP reset are performed by a server command. Owners create staff accounts with temporary passwords requiring change on first login (one active shop per staff user). Phone is required for everyone; email is required for customers, owners, and admins, optional for staff.
- **Start codes & capacity:** 4-digit start codes are encrypted with `START_CODE_KEY` (never hashed), issued for `ONLINE` and `QR_WALK_IN` bookings (not `STAFF_WALK_IN`), shown only to the customer/tracking link, and set to `NULL` once `WASHING` starts or the booking reaches a final state (`REJECTED`, `CANCELLED`, `NO_SHOW`). `ONLINE` `REQUESTED` bookings hold capacity and expire after 10 minutes of shop opening time (≤ `slot_start`). `QR_WALK_IN` `REQUESTED` bookings require `guestPhone`, expire after 10 minutes, do not hold capacity until accepted (`slot_start`/`slot_end` recalculated on accept), and allow at most 1 pending request per phone per shop. `WASHING` and `WAITING` bookings keep occupying a bay past `slot_end` so overruns never free a bay early. After the 10-minute grace period, an `ACCEPTED` booking no longer blocks walk-ins and may be marked `NO_SHOW` (blocked before grace ends). Each customer is limited to 3 active online bookings, with no overlapping bookings for the same vehicle.
- **Shop states & fees:** `OPEN` allows all; `BUSY` blocks new online bookings and allows QR/staff walk-ins; `CLOSED` blocks new requests only (staff can still accept/reject existing requests and finish the queue). If a shop is `SUSPENDED` or back to `PENDING`, new requests and accepting pending requests are blocked (existing accepted bookings can still be finished or cancelled). Testing free period uses `0`-paise `shop_fees` rows only (no global flag).
- **UI & accessibility:** Use blueprint palette (`#F7FBFF`, `#FFFFFF`, `#14324A`, `#536B7F`, `#1565D8`, `#22B8CF`), Sora + Inter fonts, minimum 44px button height, reduced-motion support, text + color status labels, and loading/empty/error states on every screen.

## Working Style
- Prefer concise, surgical changes scoped to the request.
- Show a plan first when asked or before major multi-file/schema changes.
- Flag contradictions or missing requirements instead of silently inventing behavior.
