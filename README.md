# Ledger

Double-entry bookkeeping for a small business. See [DESIGN.md](DESIGN.md) for the full design.

**Stack:** Java 21 · Spring Boot 4 · PostgreSQL 17 · Flyway · React + TypeScript (coming) · Docker Compose

## Run locally

Prerequisites: JDK 21 and Docker. Maven comes with the project (`./mvnw`).

```sh
docker compose up -d --wait          # PostgreSQL on localhost:5432
cd backend
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"   # API on http://localhost:8080, with demo data
curl http://localhost:8080/actuator/health
```

## Test

```sh
cd backend
./mvnw verify                        # starts its own PostgreSQL via Testcontainers (Docker required)
```

## Layout

| Path | Contents |
|---|---|
| `backend/` | Spring Boot API |
| `frontend/` | React app (Phase 6) |
| `e2e/` | Playwright tests (Phase 7) |
| `docker-compose.yml` | Local PostgreSQL |
