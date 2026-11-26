# Ledger

A multi-tenant **double-entry bookkeeping** application for small businesses, built with Java 21, Spring Boot 4 and
PostgreSQL. A React + TypeScript front end is next.

The goal is a simple, trustworthy core ledger that enforces real accounting rules: balanced entries, history that
can't be changed, and exact money math. One installation hosts many businesses, and each business's books are fully
isolated from the others.

**Status:** the back-end REST API is complete through Phase 5 (accounts, journal entries, reports, businesses, roles,
login, email invitations and password reset). The front end, CI and AWS deployment are the next phases (see
[Roadmap](#roadmap)).

<!-- Add a screenshot here once the front end exists, e.g. ![Ledger dashboard](docs/screenshot.png) -->

---

## Highlights

- **Double-entry enforced in the database, too.** Every journal entry must balance (debits = credits) and have at
  least two lines. The service layer checks this, and a PostgreSQL constraint trigger checks it again, so an
  unbalanced entry can never be saved, even by manual SQL.
- **Exact money math.** No `float` or `double` for money. Amounts are `BigDecimal` in Java, `NUMERIC` in PostgreSQL,
  and strings in JSON. An amount with more than two decimals is rejected, never silently rounded.
- **History that can't be changed.** Posted entries can't be edited or deleted (database triggers reject it). Mistakes
  are corrected with reversing entries, and each entry can be reversed only once.
- **Multi-tenant isolation.** Each business's data is separated three ways: every query is filtered by business,
  PostgreSQL **row-level security** hides other businesses' rows, and composite foreign keys stop an entry from
  touching another business's accounts. Entry numbers count from 1 per business, with no gaps.
- **Roles.** System admins onboard and manage businesses but never see their books. Business admins manage their
  business's members. Users do the bookkeeping. One person can belong to several businesses with a different role in
  each.
- **Accounts by email.** People are invited by email and set their own password through a one-time link; forgotten
  passwords are reset the same way. Stateless JWT login, BCrypt passwords; deactivating a user or changing a password
  takes effect on the very next request.
- **Reports.** General ledger with running balances, trial balance, balance sheet (with current net income in equity)
  and income statement, computed live from the posted lines.
- **Well tested.** About 250 unit and integration tests run against a real PostgreSQL (Testcontainers), including
  tests that the database itself rejects bad data and that one business can never reach another's.

---

## Tech Stack

### Backend
| Area | Technology |
|---|---|
| Language | Java 21 (LTS) |
| Framework | Spring Boot 4 (Web MVC, Data JPA, Security, Validation, Mail) |
| Build | Maven (wrapper) |
| Security | Spring Security, JWT (HS256, OAuth2 resource server), BCrypt password hashing |
| Email | Spring Boot Mail (SMTP); Mailpit for local development |
| API docs | springdoc-openapi (Swagger UI) |

### Database
| Area | Technology |
|---|---|
| Database | PostgreSQL 17 (Docker), with row-level security for business isolation |
| Migrations | Flyway |

### Frontend (Phase 6, planned)
| Area | Technology |
|---|---|
| Framework | React + Vite |
| Language | TypeScript (strict mode) |
| Styling | Tailwind CSS |
| Data & routing | TanStack Query, React Router |
| Forms & validation | React Hook Form + Zod |
| Money | decimal.js |

### Testing
| Layer | Tools |
|---|---|
| Backend | JUnit 5, Mockito, AssertJ, Testcontainers, JaCoCo coverage (80% minimum on the journal and report packages) |
| Frontend (planned) | Vitest, React Testing Library |
| End-to-end (planned) | Playwright |

### DevOps
- Docker and Docker Compose (PostgreSQL and Mailpit)
- GitHub Actions CI (Phase 7, planned)
- AWS hosting (Phase 8, planned)

---

## Architecture

```
┌──────────────────────┐      HTTPS / JSON + JWT      ┌──────────────────────────┐        SMTP
│  React + TypeScript  │  ─────────────────────────▶  │   Spring Boot REST API   │  ─────────────▶  Mailpit (local)
│  (planned, Phase 6)  │                              │  (Security, JPA,         │                  or SMTP service
│                      │  ◀─────────────────────────  │   Validation, Mail)      │
└──────────────────────┘                              └────────────┬─────────────┘
                                                                   │ JPA / JDBC (as a restricted role)
                                                                   ▼
                                                      ┌──────────────────────────┐
                                                      │  PostgreSQL 17           │
                                                      │  row-level security,     │
                                                      │  integrity triggers,     │
                                                      │  Flyway migrations       │
                                                      └──────────────────────────┘
```

See [`DESIGN.md`](DESIGN.md) for the full design: accounting rules, schema, API and phases.

---

## Getting Started

### Prerequisites
- Java 21
- Docker and Docker Compose

Maven comes with the project (`./mvnw`).

### 1. Start PostgreSQL and Mailpit
```bash
docker compose up -d --wait
```

### 2. Run the backend with demo data
```bash
cd backend
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```
Flyway applies the database migrations on startup; the `dev` profile also loads two demo businesses.

- API: http://localhost:8080/api/v1
- Swagger UI: http://localhost:8080/swagger-ui.html
- Mailpit (inbox for invitation and password-reset emails): http://localhost:8025

Demo logins (`dev` profile only):

| Email | Password | Role |
|---|---|---|
| `demo@ledger.local` | `demo1234` | Business admin of Demo Company, user in Second Company |
| `bookkeeper@ledger.local` | `bookkeeper1234` | User in Demo Company |
| `second@ledger.local` | `second1234` | Business admin of Second Company |
| `admin@ledger.local` | `admin1234` | System admin |

Try it:
```bash
curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"demo@ledger.local","password":"demo1234"}'
# then, with the returned token and a business id from the response:
curl -s localhost:8080/api/v1/businesses/1/reports/trial-balance -H "Authorization: Bearer <token>"
```

Without the `dev` profile the database starts empty. Set `LEDGER_BOOTSTRAP_ADMIN_EMAIL` to have the first system
admin invited by email at startup. Set `LEDGER_JWT_SECRET` (at least 32 bytes) anywhere shared or deployed; without
it, login tokens stop working whenever the app restarts.

### Running tests
```bash
# Unit + integration tests and the coverage check (Docker must be running for Testcontainers)
cd backend && ./mvnw verify
```

---

## Roadmap

The project is being built in phases (details in [`DESIGN.md`](DESIGN.md) §10).

- [x] Phase 0: project setup
- [x] Phase 1: database schema with integrity rules enforced in PostgreSQL
- [x] Phase 2: chart of accounts API
- [x] Phase 3: journal entries API (posting rules, reversals)
- [x] Phase 4: general ledger and financial reports
- [x] Phase 5: multiple businesses with row-level security, roles and JWT login, email invitations and password reset
- [ ] Phase 6: React + TypeScript front end
- [ ] Phase 7: GitHub Actions CI and Playwright end-to-end tests
- [ ] Phase 8: deploy to AWS

Possible next steps after that: period close, bank CSV import and reconciliation, an audit event log, report export.

---

## About

Built by **Lance** <!-- link to LinkedIn -->, a senior Java engineer with 30+ years of experience on enterprise manufacturing systems. I'm using this project to build production-quality software on a modern Java/Spring and React stack.
