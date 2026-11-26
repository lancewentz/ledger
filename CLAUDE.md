# CLAUDE.md

Ledger: double-entry bookkeeping app. **[DESIGN.md](DESIGN.md) is the spec. Read §2 (rules for the AI assistant) before
writing code.** Work one phase (§10) at a time and stop at the end of each phase.

## Commands

| Task | Command (run from repo root unless noted) |
|---|---|
| Start PostgreSQL | `docker compose up -d --wait` |
| Stop PostgreSQL | `docker compose stop` (`docker compose down -v` also wipes the data) |
| Run backend | `cd backend; ./mvnw spring-boot:run` → http://localhost:8080/actuator/health |
| Run backend with demo data | `cd backend; ./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"` (user `demo` / `demo1234`) |
| Run backend with a throwaway DB | `cd backend; ./mvnw spring-boot:test-run` (Testcontainers, no Compose needed) |
| **Full test/check** (used by `;c`) | `cd backend; ./mvnw -B verify` |
| Coverage report | Produced by `verify` at `backend/target/site/jacoco/index.html`. `verify` fails below 80% line coverage in `journal` or `report` (DESIGN.md §9) |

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

- Packages by feature under `com.lance.ledger` (`account`, `journal`, `report`, `business`, `auth`, `common`).
- Config is `application.yml`. DB connection comes from `LEDGER_DB_URL`, `LEDGER_DB_USERNAME` and `LEDGER_DB_PASSWORD`,
  with defaults that match Compose. `LEDGER_DB_PORT` changes the host port Compose publishes.
- Hibernate `ddl-auto: validate`: the schema comes only from Flyway migrations in
  `backend/src/main/resources/db/migration`. Never edit a committed migration.
- Seed data lives in `db/seed` (V5) and loads only under the `dev` profile (`application-dev.yml` adds that Flyway
  location). New schema migrations go in `db/migration` starting at V6; never reuse V5. A dev seed that depends on
  schema migration `V<n>` is named `V<n>_1__...` in `db/seed` (DESIGN.md §6.3).
- DB triggers (V4) raise these SQLSTATEs, for mapping in the service/error layer: unbalanced or < 2 lines → `23514`
  (constraint `journal_entry_balanced` / `journal_entry_min_lines`, checked at **commit**); UPDATE of journal
  rows → `23000`. R2/R3 CHECKs → `23514`; R7 and R10 (cross-business reference) → `23503`; R8 duplicate reversal →
  `23505`; row-level-security violation or any DELETE by the app → `42501`.
- **Businesses (V6, DESIGN.md §5.4, §6.4).** Accounting endpoints live under `/api/v1/businesses/{businessId}/...`.
  `business.BusinessAccessInterceptor` checks the business (404 if missing or not a member, 403 `business-suspended`)
  and puts it in `BusinessContext`; services inject `business.CurrentBusiness` and pass its id to every repository
  method (`findByIdAndBusinessId`, never the inherited `findById`/`findAllById`). Never take a business id from a
  request body. Controllers don't declare `businessId` as a parameter; `OpenApiConfig` documents it.
- **Row-level security.** Pooled connections run as `ledger_app` (`SET ROLE` in Hikari `connection-init-sql`): no
  DELETE privilege, and `account`/`journal_entry`/`journal_line` show only the rows of `app.business_id`, which
  `BusinessScopedTransactionManager` sets at the start of each transaction from `BusinessContext`. So accounting SQL
  only sees data **inside a Spring transaction with a business in scope**; outside one it sees nothing (fail closed).
  Flyway runs as the owner on its own connection (`IsolationDataConfig`). `business`/`app_user` have no RLS.
- **Entry numbers (R9)** come from `business.next_entry_number` via a `BEFORE INSERT` trigger: per business, from 1,
  no gaps; any supplied value is ignored. `journal_line.business_id` must equal its entry's (composite FKs, R10).
- Membership is a placeholder until Phase 5b (`PlaceholderBusinessMembership`: everyone is a member of everything);
  `/api/v1/admin/**` is unprotected until then.
- Tests: each test creates its own business (`business.TestBusinesses.create(jdbc)`, `path(id)`), so lists, totals and
  entry numbers start empty. Raw SQL on accounting tables needs `TestBusinesses.enter(id)` (pair with `exit()` in
  `@AfterEach`) **and** a transaction (`tx.execute(...)`), and must set `business_id` columns. Raw JDBC connections
  from the pool must run `set_config('app.business_id', ?, true)` themselves. To check what is really stored, or to
  show a trigger holds even for the owner, use `TestBusinesses.asOwner(jdbcConnectionDetails, ...)`. Code outside a
  request can use `BusinessContext.callAs(id, ...)`.
- Integration tests `@Import(TestcontainersConfiguration.class)` to get a real PostgreSQL.
- Money: `BigDecimal` / JSON strings. Never float/double/JS number. **Deviation from DESIGN.md §6.1:**
  `journal_line.debit`/`credit` are plain `NUMERIC` with `CHECK (scale(x) = 2 AND x >= 0 AND x < 1e17)`, not
  `NUMERIC(19,2)`, because a typed column silently rounds `10.005` before any CHECK sees it. More than 2 decimals is
  rejected, never rounded. Write SQL amounts as `100.00` (not `100`); in Java call `amount.setScale(2)` with **no**
  rounding mode, so `1500` becomes `1500.00` and `10.005` throws.
- Errors: throw `NotFoundException` (404), `ConflictException` (409) or `BusinessRuleException` (422) from
  `common`; `GlobalExceptionHandler` renders them as ProblemDetail with `type`
  `https://ledger.example/problems/<slug>`. Bean-validation failures are 400 with an `errors` array of
  `{field, message}`. Unique-violation (23505) that slips past the service becomes 409.
- Lists return `common.PageResponse` (`content, page, size, totalElements, totalPages`), never Spring's `PageImpl`.
  Max page size 100. Spring Data 4 moved `PropertyReferenceException` to `org.springframework.data.core`.
  Lists backed by a custom `@Query` must call `Search.requireSortable(pageable, ALLOWED)`: an unknown `?sort=`
  property otherwise reaches Hibernate and becomes a 500. `Search.likePattern(q)` builds the `?q=` LIKE pattern.
- Current user: inject `auth.CurrentUser`. Until Phase 5b it is `PlaceholderCurrentUser`, which acts as an `app_user`
  named `system` (created on first use, in a second connection, cannot log in). Phase 5b replaces it with the JWT
  principal.
- Journal: entities are `@Immutable`; after saving, `JournalService` runs `SET CONSTRAINTS ... IMMEDIATE` so the
  deferred balance triggers fail inside the request (as `DataIntegrityViolationException`), not at commit. Reversals are
  exempt from R6 (inactive accounts). "Today" comes from the injected `java.time.Clock` bean.
- Reports (`report` package, also serves `GET .../accounts/{id}/ledger`): computed live with SQL aggregates
  (`ReportRepository`, `NamedParameterJdbcTemplate`); no stored balances. Date bounds are inclusive; missing
  `asOf`/`to` means today, missing `from` means all time. Report amounts are in each account's normal direction
  (negative = abnormal side); the trial balance puts each net balance in the debit or credit column by sign. Zero
  balances are omitted. `ReportRepository` filters every query by the current business.
- Money out: `Money.format(amount)` → `"1500.00"` string fields in DTOs.
- Accounts: a parent must have the same type as its children; `code`/`type` are locked once an account has postings.
- OpenAPI: springdoc 3.x (`/v3/api-docs`, `/swagger-ui.html`).
- Conventional commits (`feat:`, `fix:`, `test:`, `docs:`, `chore:`, `refactor:`).

## Progress

- [x] Phase 0: project setup
- [x] Phase 1: database schema
- [x] Phase 2: accounts API
- [x] Phase 3: journal entries API
- [x] Phase 4: ledger and reports API
- [x] Phase 5a: businesses and isolation (DESIGN.md v1.1: §5.4, §6.4)
- [ ] Phase 5b: authentication and roles
- [ ] Phase 5c: invitations and password reset (mail)
