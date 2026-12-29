# Safora Backend

Spring Boot 4.2.1 backend (Java 21, PostgreSQL, Flyway) — currently **Phase 5** (vehicles, availability, online bookings, QR and staff walk-ins, live queue, start codes, wait estimates, earnings, and shop fees). Deployed as Docker on **Render (Singapore, free)** with **Neon PostgreSQL**.

## Environment Variables

Copy `.env.example` to `.env` (never commit `.env` or print its values). Note that `APP_ENV` defaults to **`prod`** so `OTP_PROVIDER=dummy` fails closed unless explicitly set to a non-production value (`dev`, `local`, `test`).

`START_CODE_KEY` (Base64-encoded 32-byte AES-256 key) is **required** at startup (fail-fast). ImageKit variables (`IMAGEKIT_PUBLIC_KEY`, `IMAGEKIT_PRIVATE_KEY`, `IMAGEKIT_URL_ENDPOINT`) are optional at startup so health checks continue working before ImageKit is configured; media endpoints return `503 MEDIA_NOT_CONFIGURED` until set.

### Load `backend/.env` Locally (Without Printing Values)

**PowerShell (from `backend/`):**
```powershell
Get-Content .env | ForEach-Object {
  $line = $_.Trim()
  if ($line -and -not $line.StartsWith('#')) {
    $k, $v = $line.Split('=', 2)
    [System.Environment]::SetEnvironmentVariable($k.Trim(), $v.Trim(), 'Process')
  }
}
.\mvnw.cmd spring-boot:run
```

**macOS / Linux bash (from `backend/`):**
```bash
set -a
source .env
set +a
./mvnw spring-boot:run
```

## Admin CLI (Run Locally Against Render's Neon DB)

Render's free plan does not provide a shell, so admin creation, TOTP setup, and TOTP reset are run from your computer against the same Neon database. **You must use the exact same `MFA_ENCRYPTION_KEY` configured on Render** so Render can decrypt the TOTP secret during login.

Set `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD`, `JWT_SECRET`, and `MFA_ENCRYPTION_KEY` (matching Render) in your process environment, plus the CLI input variables (`ADMIN_NAME`, `ADMIN_PHONE`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`), then run without printing secrets:

```powershell
# Create a new ADMIN account + TOTP secret (prints otpauth:// URI once)
.\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.arguments=--safora.admin-cli=create-admin"

# Set up or rotate TOTP for an existing admin (revokes all active sessions on reset)
.\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.arguments=--safora.admin-cli=setup-totp"
.\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.arguments=--safora.admin-cli=reset-totp"

# Reset an admin's password (revokes all active sessions; never prints the password)
.\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.arguments=--safora.admin-cli=reset-password"
```

*(For `setup-totp` and `reset-totp`, set `ADMIN_EMAIL` or `ADMIN_PHONE`.)* Each command writes an entry to `audit_log` with zero secrets stored and exits immediately.

## Client IP Handling Behind Render & Cloudflare Pages

- `server.forward-headers-strategy` is set to `none` so Tomcat never trusts spoofed leftmost `X-Forwarded-For` values.
- If the request carries `X-Safora-Proxy-Secret` matching `PROXY_SHARED_SECRET` (constant-time check) and a valid IP in `X-Safora-Client-IP`, the backend trusts `X-Safora-Client-IP` (set by the Cloudflare Pages same-origin proxy).
- Otherwise, the backend falls back to the **rightmost** valid IP in `X-Forwarded-For` (added by Render's edge), or `request.getRemoteAddr()` if absent.

### Verifying Client IP Handling After Deploying to Render
1. Deploy with `PROXY_SHARED_SECRET` unset first (or send a request directly to Render without the header).
2. Send a request with a fake header `X-Forwarded-For: 203.0.113.10` and trigger the rate limit on `/api/v1/auth/login` with a non-existent identifier; confirm that changing the fake `X-Forwarded-For` value on every request **still** hits `429 RATE_LIMITED` (proving Render's rightmost IP is used, not the spoofed prefix).
3. Repeat through the Cloudflare Pages proxy after configuring `PROXY_SHARED_SECRET` on both Cloudflare Pages and Render, ensuring the proxy overwrites `X-Safora-Client-IP` from `CF-Connecting-IP` and sets `X-Safora-Proxy-Secret`. Confirm two different spoofed `X-Forwarded-For` headers from the same caller still share one rate-limit bucket.

## Health Endpoints

| Endpoint | Purpose | Queries DB? |
|---|---|---|
| `GET /api/v1/health/live` | Lightweight liveness probe for frequent host health checks | No |
| `GET /api/v1/health` | Readiness/health check verifying PostgreSQL connectivity | Yes (`SELECT 1`) |

## Tests

Requires Docker running (uses Testcontainers PostgreSQL — never runs against your main Neon DB):

```bash
./mvnw test
```

## Docker (512 MB Free-Instance Profile)

Uses `maven:3.9-eclipse-temurin-21` with the Google Maven Central mirror (`maven-settings.xml`). Never bake `.env` into the image:

```bash
docker build -t safora-backend:local .
docker run --rm --memory=512m -p 8080:8080 --env-file .env safora-backend:local
```
