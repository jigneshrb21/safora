# Safora

Private monorepo for Safora — a car and bike wash discovery, booking, and live-queue platform.

**Active phase:** Phase 6 — Web app and map (Step 6.1 in `web/`).

## Monorepo Layout
- `backend/` — Java 21, Spring Boot 4.2.1, Spring Security, JPA, Flyway (PostgreSQL on Neon, Docker on Render — Singapore, free).
- `web/` — React, Vite, TypeScript, Tailwind CSS, React Router, TanStack Query, Framer Motion (Cloudflare Pages with same-origin `/api` Function proxy).
- `customer-app/` — React Native, Expo (upcoming).
- `partner-app/` — React Native, Expo (upcoming).
- `docs/` — Project blueprint, schema, API contract, and static UI prototype.

## Documentation
- [Blueprint](docs/blueprint.md)
- [Database Schema](docs/database.md)
- [API Specification](docs/api.md)
- [Backend Setup, Admin CLI & Deployment Notes](backend/README.md)
- [Project Rules](AGENTS.md)

## Quick Backend Test
Requires Docker running (uses Testcontainers PostgreSQL):

```bash
cd backend
./mvnw test
```
