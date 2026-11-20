# Ledger — Double-Entry Accounting System

**Design Document — v1.0**
**Author:** Lance
**Status:** Approved for implementation

---

## 1. Purpose

Ledger is a web-based double-entry bookkeeping application for a single small business. It records financial transactions as balanced journal entries and produces the standard financial reports (trial balance, balance sheet, income statement).

This is also a **portfolio project**. The code should show modern, production-quality practices: clean architecture, strong typing, automated tests, containers, CI/CD, and cloud deployment. Clarity and correctness matter more than feature count.

### 1.1 Goals (v1)
- Maintain a chart of accounts.
- Record balanced journal entries (total debits = total credits, always).
- Treat posted entries as immutable; correct mistakes with reversing entries.
- View the general ledger for any account.
- Produce a trial balance, balance sheet, and income statement.
- Require authenticated users.
- Run locally with one command (`docker compose up`).
- Run tests automatically on every push to GitHub.

### 1.2 Non-Goals (v1)
- Multi-currency
- Multi-company / multi-tenant
- Tax, payroll, inventory, invoicing, AP/AR sub-ledgers
- Role-based permissions beyond "logged in"
- Period closing (planned stretch goal, see §11)

---

## 2. Instructions for the AI Coding Assistant

Read this section before writing any code.

1. **Work one phase at a time** (see §10). Do not start a phase until the previous phase's acceptance criteria pass. Stop at the end of each phase and summarize what was done.
2. **Never use `float`/`double` for money.** Use `BigDecimal` in Java, `NUMERIC(19,2)` in PostgreSQL, and strings or a decimal library on the front end. Never use JavaScript `number` arithmetic on amounts.
3. **The database is the last line of defense.** Enforce the balance rule and immutability in the database as well as in the service layer.
4. **Schema changes only through Flyway migrations.** Never edit a migration that has already been committed; add a new one.
5. **Write tests alongside code.** The posting rules (§5) must have unit tests and integration tests before the phase counts as done.
6. **Ask before** adding a dependency not listed in §3, changing the schema in §6, or changing the API contract in §7.
7. Keep a `CLAUDE.md` at the repo root with build, test, and run commands and any conventions decided during development.
8. Use conventional commit messages (`feat:`, `fix:`, `test:`, `docs:`, `chore:`).

---

## 3. Technology Stack

| Layer | Choice | Notes |
|---|---|---|
| Language (back end) | Java 21 (LTS) | Use records, `var`, and modern switch where they help readability |
| Framework | Spring Boot 4.x (latest stable) | Spring Web, Spring Data JPA, Spring Security, Validation |
| Build | Maven | Use the Maven wrapper (`./mvnw`) |
| Database | PostgreSQL 16+ | |
| Migrations | Flyway | `src/main/resources/db/migration` |
| API docs | springdoc-openapi | Swagger UI at `/swagger-ui.html` |
| Auth | Spring Security + JWT | Stateless; BCrypt password hashing |
| Language (front end) | TypeScript (strict mode) | |
| UI framework | React 18+ with Vite | |
| Server state | TanStack Query | Data fetching and caching |
| Routing | React Router | |
| Styling | Tailwind CSS | |
| Forms | React Hook Form + Zod | Zod schemas mirror back-end validation |
| Money on front end | `decimal.js` (or `big.js`) | Display and form math only |
| Back-end tests | JUnit 5, Mockito, AssertJ, Testcontainers | Integration tests against real PostgreSQL |
| Front-end tests | Vitest + React Testing Library | |
| End-to-end tests | Playwright | |
| Containers | Docker, Docker Compose | |
| CI | GitHub Actions | |
| Hosting | AWS (Phase 8) | Details deferred; see §10 |

---

## 4. Repository Layout

A monorepo:

```
ledger/
├── CLAUDE.md
├── DESIGN.md                 # this file
├── README.md
├── docker-compose.yml        # postgres + backend + frontend
├── .github/workflows/ci.yml
├── backend/
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/
│       ├── main/java/com/lance/ledger/
│       │   ├── LedgerApplication.java
│       │   ├── account/        # entity, repository, service, controller, DTOs
│       │   ├── journal/        # entries + lines
│       │   ├── report/         # trial balance, balance sheet, income statement
│       │   ├── auth/           # users, JWT, security config
│       │   └── common/         # error handling, money utils, paging
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── db/migration/   # V1__..., V2__...
│       └── test/java/...
├── frontend/
│   ├── package.json
│   ├── Dockerfile
│   └── src/
│       ├── api/                # typed API client
│       ├── features/accounts/
│       ├── features/journal/
│       ├── features/reports/
│       ├── features/auth/
│       └── components/
└── e2e/                        # Playwright tests
```

Packages are organized **by feature** (account, journal, report), not by layer. Each feature package has its own controller → service → repository.

---

## 5. Domain Model and Accounting Rules

### 5.1 Account Types

| Type | Normal Balance | Appears On |
|---|---|---|
| ASSET | Debit | Balance Sheet |
| LIABILITY | Credit | Balance Sheet |
| EQUITY | Credit | Balance Sheet |
| REVENUE | Credit | Income Statement |
| EXPENSE | Debit | Income Statement |

An account's **balance** is `sum(debits) − sum(credits)` for debit-normal accounts, and `sum(credits) − sum(debits)` for credit-normal accounts. Reports show balances as positive numbers in their normal direction.

### 5.2 Posting Rules (invariants)

These rules must **never** be violated. Enforce each one in the service layer **and** in the database where noted.

| # | Rule | Enforced In |
|---|---|---|
| R1 | A journal entry has **at least two lines**. | Service + DB trigger |
| R2 | Each line has **exactly one** of debit or credit greater than zero; the other is zero. | DB CHECK + service |
| R3 | Amounts are non-negative and have at most 2 decimal places. | DB type/CHECK + validation |
| R4 | **Total debits = total credits** for every entry. | Service + DB deferred constraint trigger |
| R5 | Posted entries and their lines **cannot be updated or deleted**. | DB trigger + service (no update/delete endpoints) |
| R6 | Lines may only post to **active** accounts. | Service |
| R7 | An account with posted lines cannot be deleted; it can only be deactivated. | DB foreign key (RESTRICT) + service |
| R8 | A reversal entry swaps every line's debit and credit, references the original, and an entry can be reversed **only once**. | Service + DB unique constraint |
| R9 | Entry numbers are sequential and never reused. | DB sequence |

### 5.3 Correcting Mistakes
There is no edit. To fix a posted entry, the user **reverses** it (which creates a mirror-image entry dated today, or a chosen date) and then posts a new, correct entry. This keeps a full audit trail. It is standard accounting practice and a deliberate design decision.

---

## 6. Database Schema

All tables use `BIGINT GENERATED ALWAYS AS IDENTITY` primary keys and `TIMESTAMPTZ` audit columns.

### 6.1 Tables

```sql
-- V1__create_users.sql
CREATE TABLE app_user (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username        VARCHAR(50)  NOT NULL UNIQUE,
    password_hash   VARCHAR(100) NOT NULL,
    display_name    VARCHAR(100) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- V2__create_accounts.sql
CREATE TABLE account (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            VARCHAR(20)  NOT NULL UNIQUE,      -- e.g. '1000'
    name            VARCHAR(100) NOT NULL,
    type            VARCHAR(10)  NOT NULL
                    CHECK (type IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    parent_id       BIGINT REFERENCES account(id),     -- optional grouping
    description     VARCHAR(500),
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- V3__create_journal.sql
CREATE SEQUENCE journal_entry_number_seq START 1;

CREATE TABLE journal_entry (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_number    BIGINT       NOT NULL UNIQUE DEFAULT nextval('journal_entry_number_seq'),
    entry_date      DATE         NOT NULL,
    description     VARCHAR(500) NOT NULL,
    reference       VARCHAR(100),                       -- check #, invoice #, etc.
    reverses_entry_id BIGINT UNIQUE REFERENCES journal_entry(id),  -- R8: reverse only once
    created_by      BIGINT       NOT NULL REFERENCES app_user(id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE journal_line (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_id        BIGINT        NOT NULL REFERENCES journal_entry(id) ON DELETE RESTRICT,
    line_number     SMALLINT      NOT NULL,
    account_id      BIGINT        NOT NULL REFERENCES account(id) ON DELETE RESTRICT,  -- R7
    debit           NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (debit  >= 0),               -- R3
    credit          NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (credit >= 0),
    memo            VARCHAR(255),
    CONSTRAINT one_side_only CHECK (                                                     -- R2
        (debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0)
    ),
    UNIQUE (entry_id, line_number)
);

CREATE INDEX idx_journal_line_account ON journal_line(account_id);
CREATE INDEX idx_journal_entry_date   ON journal_entry(entry_date);
```

### 6.2 Database-Level Integrity (V4 migration)

1. **Balance and minimum-lines check (R1, R4):** a `CONSTRAINT TRIGGER ... DEFERRABLE INITIALLY DEFERRED` on `journal_line` (AFTER INSERT) that, at commit time, verifies the entry has ≥ 2 lines and `SUM(debit) = SUM(credit)`. Because it is deferred, the header and all lines can be inserted in one transaction before the check runs.
2. **Immutability (R5):** `BEFORE UPDATE OR DELETE` triggers on `journal_entry` and `journal_line` that raise an exception.

Integration tests (Testcontainers) must show that a raw SQL insert of an unbalanced entry, and a raw SQL update or delete, are each rejected by the database.

### 6.3 Seed Data (V5, dev profile only)

A small-business chart of accounts:

| Code | Name | Type |
|---|---|---|
| 1000 | Cash | ASSET |
| 1100 | Accounts Receivable | ASSET |
| 1500 | Equipment | ASSET |
| 2000 | Accounts Payable | LIABILITY |
| 2100 | Loan Payable | LIABILITY |
| 3000 | Owner's Capital | EQUITY |
| 3100 | Owner's Draws | EQUITY |
| 3900 | Retained Earnings | EQUITY |
| 4000 | Sales Revenue | REVENUE |
| 4100 | Service Revenue | REVENUE |
| 5000 | Rent Expense | EXPENSE |
| 5100 | Utilities Expense | EXPENSE |
| 5200 | Supplies Expense | EXPENSE |
| 5300 | Wages Expense | EXPENSE |

Plus one demo user (`demo` / `demo1234`) and about 10 sample journal entries so reports have data. Seed data loads **only** under the `dev` Spring profile.

---

## 7. REST API

- Base path: `/api/v1`
- JSON only. Money is sent as **strings** (`"1250.00"`) so precision is never lost in JSON number parsing.
- Dates use ISO-8601 (`"2026-11-20"`).
- All endpoints except `/auth/login` require `Authorization: Bearer <jwt>`.
- List endpoints are paginated: `?page=0&size=20&sort=entryDate,desc`.
- Errors use **RFC 9457 Problem Details** (Spring's `ProblemDetail`), with field-level validation errors in an `errors` array.

### 7.1 Auth

| Method | Path | Description |
|---|---|---|
| POST | `/auth/login` | `{username, password}` → `{token, expiresAt, user}` |
| GET | `/auth/me` | Current user |

### 7.2 Accounts

| Method | Path | Description |
|---|---|---|
| GET | `/accounts` | List. Filters: `type`, `active`, `q` (search code/name) |
| GET | `/accounts/{id}` | Single account including current balance |
| POST | `/accounts` | Create |
| PUT | `/accounts/{id}` | Update name, description, parent. `code` and `type` are locked once the account has postings |
| POST | `/accounts/{id}/deactivate` | Deactivate |
| POST | `/accounts/{id}/activate` | Reactivate |
| GET | `/accounts/{id}/ledger` | General ledger: `?from=&to=` → opening balance, lines with running balance, closing balance |

There is no DELETE (R7).

**Example: create account**
```json
POST /api/v1/accounts
{ "code": "5400", "name": "Advertising Expense", "type": "EXPENSE", "description": null, "parentId": null }
```

### 7.3 Journal Entries

| Method | Path | Description |
|---|---|---|
| GET | `/journal-entries` | List. Filters: `from`, `to`, `accountId`, `q` |
| GET | `/journal-entries/{id}` | Entry with lines |
| POST | `/journal-entries` | Create and post (validated against R1–R6) |
| POST | `/journal-entries/{id}/reverse` | Create a reversing entry. Body: `{ "entryDate": "...", "description": "..." }` (both optional) |

There is no PUT or DELETE (R5).

**Example: post an entry**
```json
POST /api/v1/journal-entries
{
  "entryDate": "2026-11-20",
  "description": "November office rent",
  "reference": "CHK 1042",
  "lines": [
    { "accountId": 12, "debit": "1500.00", "credit": "0.00", "memo": null },
    { "accountId": 1,  "debit": "0.00",    "credit": "1500.00", "memo": null }
  ]
}
```

**Example: unbalanced entry → 422**
```json
{
  "type": "https://ledger.example/problems/unbalanced-entry",
  "title": "Journal entry is not balanced",
  "status": 422,
  "detail": "Total debits (1500.00) do not equal total credits (1400.00).",
  "totalDebits": "1500.00",
  "totalCredits": "1400.00"
}
```

### 7.4 Reports

| Method | Path | Description |
|---|---|---|
| GET | `/reports/trial-balance?asOf=` | Each account with a debit or credit balance; totals must match |
| GET | `/reports/balance-sheet?asOf=` | Assets = Liabilities + Equity. Equity includes **current net income** (revenue − expense since the start of time, or since the fiscal year start once period close exists) as a computed line |
| GET | `/reports/income-statement?from=&to=` | Revenue, expenses, net income |

Each report response includes a `generatedAt` timestamp and a `balanced` boolean where it applies. If a report is ever out of balance, that is a bug, and a test must catch it.

### 7.5 Status Codes

| Code | When |
|---|---|
| 200 / 201 | Success / created (with `Location` header) |
| 400 | Malformed JSON, bad parameter types |
| 401 | Missing or invalid token |
| 404 | Resource not found |
| 409 | Conflict: duplicate account code, entry already reversed |
| 422 | Business-rule violation (R1–R6) |

---

## 8. Front End

### 8.1 Pages

| Route | Page |
|---|---|
| `/login` | Login form |
| `/` | Dashboard: cash balance, month-to-date revenue/expense, 10 most recent entries |
| `/accounts` | Chart of accounts table grouped by type; create/edit dialog; activate/deactivate |
| `/accounts/:id` | Account ledger with date range and running balance |
| `/journal` | Journal entry list with filters |
| `/journal/new` | Journal entry form |
| `/journal/:id` | Entry detail with a "Reverse" button |
| `/reports/trial-balance` | Trial balance with as-of date |
| `/reports/balance-sheet` | Balance sheet with as-of date |
| `/reports/income-statement` | Income statement with date range |

### 8.2 Journal Entry Form (key UX)
- Dynamic rows: account picker (searchable, active accounts only), debit, credit, memo.
- Entering a debit clears the credit on that row, and the reverse.
- A live footer shows total debits, total credits, and the difference. The difference is highlighted in red when non-zero.
- The **Post** button is disabled until the entry is balanced and has at least 2 valid lines.
- Server-side 422 errors are shown inline.

### 8.3 Conventions
- One typed API client module; types match the back-end DTOs (consider generating them from the OpenAPI spec).
- The JWT is kept in memory, with a refresh on page load via `/auth/me`. Logout clears it.
- Amounts are right-aligned with two decimals and thousands separators. Negative amounts in reports use parentheses.

---

## 9. Testing Strategy

| Level | Tooling | Must Cover |
|---|---|---|
| Unit | JUnit 5, AssertJ, Mockito | Every posting rule R1–R9; balance math by account type; report calculations |
| Integration | Spring Boot Test + Testcontainers (PostgreSQL) | Each REST endpoint (happy path and errors); DB triggers reject bad raw SQL; auth required |
| Front-end | Vitest + React Testing Library | Journal form balancing logic; money formatting |
| End-to-end | Playwright | Log in → create account → post entry → see it in the trial balance → reverse it → balances return to prior values |

Target at least 80% line coverage on `journal` and `report` packages (JaCoCo).

---

## 10. Implementation Phases

Complete in order. Each phase ends with passing tests and a commit.

### Phase 0 — Project Setup
- Create the monorepo layout (§4), `README.md`, `CLAUDE.md`, `.gitignore`, `.editorconfig`.
- Spring Boot skeleton with `/actuator/health`.
- `docker-compose.yml` running PostgreSQL.
- **Done when:** `./mvnw test` passes and the app starts against the Compose database.

### Phase 1 — Database Schema
- Flyway migrations V1–V4 (§6.1, §6.2). V5 seed data (dev profile).
- **Done when:** Testcontainers tests show that the schema migrates cleanly, an unbalanced raw insert fails, a one-line entry fails, a debit-and-credit-on-one-line insert fails, and UPDATE/DELETE on posted rows fail.

### Phase 2 — Accounts API
- Entity, repository, service, controller, DTOs, validation, ProblemDetail error handler, OpenAPI.
- **Done when:** all §7.2 endpoints work (except ledger), with integration tests.

### Phase 3 — Journal Entries API
- Posting service enforcing R1–R9; reversal endpoint.
- **Done when:** all §7.3 endpoints work, and unit and integration tests cover each rule.

### Phase 4 — Ledger and Reports API
- Account ledger with running balance; trial balance; balance sheet; income statement.
- **Done when:** tests prove that the trial balance always balances, the balance sheet always balances (including net income in equity), and reversals net to zero.

### Phase 5 — Authentication
- `app_user`, BCrypt, `/auth/login`, JWT filter; all other endpoints protected.
- **Done when:** unauthenticated requests return 401 and tests use an authenticated helper.

### Phase 6 — Front End
- Vite + React + TS + Tailwind scaffold; API client; all pages in §8.1.
- Add the front end and back end to `docker-compose.yml`, so `docker compose up` runs everything.
- **Done when:** the full flow works in the browser and Vitest tests pass.

### Phase 7 — CI and End-to-End
- GitHub Actions: on push and PR, run back-end tests (with Testcontainers), front-end lint and type-check and tests, and build both Docker images.
- Playwright E2E test (§9).
- Status badge in the README.
- **Done when:** CI is green on `main`.

### Phase 8 — Deploy to AWS *(needs an AWS account — not yet created)*
- Before starting: create an AWS account, enable MFA on the root user, create an IAM admin user, and **set a billing budget alert** (for example, $10/month).
- Pick a simple, low-cost target: the front end on S3 + CloudFront, and the back end on App Runner or ECS Fargate (or a single small EC2 instance running Docker Compose for the cheapest option), with RDS PostgreSQL or Postgres on the same instance.
- Infrastructure as code with Terraform (preferred) or AWS CDK.
- GitHub Actions deploys from `main` using OIDC (no long-lived AWS keys in GitHub secrets).
- Decide the specific services at the start of this phase, after checking current AWS free-tier terms.
- **Done when:** a public URL serves the app with demo data, and pushes to `main` deploy automatically.

---

## 11. Stretch Goals (after v1)

Pick one or two. Each adds a résumé-relevant skill.

1. **Period close:** fiscal periods table; closing entries move net income to Retained Earnings; no postings into closed periods.
2. **Bank CSV import and reconciliation:** upload a bank statement, match transactions to ledger lines, flag unmatched items.
3. **Audit event log:** publish domain events (`EntryPosted`, `EntryReversed`, `AccountDeactivated`) with Spring events, or Kafka for extra credit; store them in an append-only audit table.
4. **Report export:** PDF and CSV downloads.
5. **Observability:** Micrometer metrics, structured JSON logs, OpenTelemetry tracing.
6. **Roles:** `VIEWER` vs `BOOKKEEPER` permissions.

---

## 12. Key Design Decisions (for the README)

| Decision | Rationale |
|---|---|
| `NUMERIC(19,2)` / `BigDecimal`, money as JSON strings | Floating point cannot represent currency exactly |
| Immutable posted entries, corrections by reversal | Standard accounting practice; complete audit trail |
| Rules enforced in both service and database | Defense in depth; the DB rejects bad data even from a buggy client or manual SQL |
| Deferred constraint trigger for balance check | Lets header and lines insert in one transaction, then validates at commit |
| Feature-based packages | Each feature (account, journal, report) can be understood in isolation |
| Testcontainers over H2 | Tests run against real PostgreSQL, including triggers |
| Stateless JWT auth | Simple horizontal scaling; standard for SPA + API |
| Monorepo | One clone, one CI pipeline, atomic front-end/back-end changes |
