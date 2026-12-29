# Safora Backend

Spring Boot 4.2.1 backend (Java 21, PostgreSQL, Flyway) — currently **Phase 2** (skeleton, schema migrations, and health endpoints only).

## Environment Variables

Copy `.env.example` to `.env` (never commit `.env` or print its values):

```text
DATABASE_URL=jdbc:postgresql://<host>:5432/<db>?sslmode=require
DATABASE_USER=<user>
DATABASE_PASSWORD=<password>
SERVER_PORT=8080
```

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

## Health Endpoints

| Endpoint | Purpose | Queries DB? |
|---|---|---|
| `GET /api/v1/health/live` | Lightweight liveness probe for frequent host health checks | No |
| `GET /api/v1/health` | Readiness/health check verifying PostgreSQL connectivity | Yes (`SELECT 1`) |

All other endpoints are denied by Spring Security in Phase 2 and return `{ "code", "message", "fields" }`.

## Tests

Requires Docker running (uses Testcontainers PostgreSQL):

```bash
./mvnw test
```

## Docker (512 MB Free-Instance Profile)

Never bake `.env` into the image. Pass environment variables at runtime:

```bash
docker build -t safora-backend:local .
docker run --rm --memory=512m -p 8080:8080 --env-file .env safora-backend:local
```
