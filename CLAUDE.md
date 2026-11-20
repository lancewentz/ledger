# CLAUDE.md

Ledger: double-entry bookkeeping app. **[DESIGN.md](DESIGN.md) is the spec. Read §2 (rules for the AI assistant) before
writing code.** Work one phase (§10) at a time and stop at the end of each phase.

## Commands

| Task | Command (run from repo root unless noted) |
|---|---|
| Start PostgreSQL | `docker compose up -d --wait` |
| Stop PostgreSQL | `docker compose stop` (`docker compose down -v` also wipes the data) |
| Run backend | `cd backend; ./mvnw spring-boot:run` → http://localhost:8080/actuator/health |
| Run backend with a throwaway DB | `cd backend; ./mvnw spring-boot:test-run` (Testcontainers, no Compose needed) |
| **Full test/check** (used by `;c`) | `cd backend; ./mvnw -B verify` |

Docker must be running for the tests (Testcontainers) and for Compose.

## Stack (as built)

- Java 21, **Spring Boot 4.2** (DESIGN.md §3 originally said 3.x; changed to 4.x because 3.x is out of OSS support).
  Spring Boot 4 splits starters per technology (`spring-boot-starter-webmvc`, `spring-boot-starter-flyway`, and a
  matching `-test` starter for each), and test auto-config packages moved (e.g.
  `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`).
- PostgreSQL 17 (`postgres:17-alpine`), the same image in `docker-compose.yml` and `TestcontainersConfiguration`. Keep
  them in sync.
- Maven via wrapper only (`./mvnw`); no global Maven install is assumed.

## Conventions

- Packages by feature under `com.lance.ledger` (`account`, `journal`, `report`, `auth`, `common`).
- Config is `application.yml`. DB connection comes from `LEDGER_DB_URL`, `LEDGER_DB_USERNAME` and `LEDGER_DB_PASSWORD`,
  with defaults that match Compose. `LEDGER_DB_PORT` changes the host port Compose publishes.
- Hibernate `ddl-auto: validate`: the schema comes only from Flyway migrations in
  `backend/src/main/resources/db/migration`. Never edit a committed migration.
- Integration tests `@Import(TestcontainersConfiguration.class)` to get a real PostgreSQL.
- Money: `BigDecimal` / `NUMERIC(19,2)` / JSON strings. Never float/double/JS number.
- Conventional commits (`feat:`, `fix:`, `test:`, `docs:`, `chore:`, `refactor:`).

## Progress

- [x] Phase 0: project setup
- [ ] Phase 1: database schema
