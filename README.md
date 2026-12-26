# Ledger

[![CI](https://github.com/lancewentz/ledger/actions/workflows/ci.yml/badge.svg)](https://github.com/lancewentz/ledger/actions/workflows/ci.yml)

A multi-tenant **double-entry bookkeeping** application for small businesses, built with Java 21, Spring Boot 4,
PostgreSQL, and a React + TypeScript front end.

The goal is a simple, trustworthy core ledger that enforces real accounting rules: balanced entries, history that
can't be changed, and exact money math. One installation hosts many businesses, and each business's books are fully
isolated from the others.

**Status:** all planned phases are built (0–10):
- a REST API for accounts, journal entries, reports, businesses, roles, login, email invitations and password reset,
  and fiscal years with a lock date;
- a React front end for all of it;
- GitHub Actions CI that runs every test, plus Playwright end-to-end tests against the app in Docker;
- sign in with Google (optional);
- deployment to AWS: every push to `main` that passes CI goes live.

**Live demo:** https://ledger.wentzware.com. Sign in as `demo@ledger.local` / `demo1234` (or the
other seed logins in [`DESIGN.md`](DESIGN.md) §6.3). The demo database resets every day at 09:00 UTC, and it can't
send email to other addresses. Sign in with Google is turned off there; to try it, run the app locally (see
[Sign in with Google](#sign-in-with-google-optional)).

`docker compose up` runs the whole thing locally.

| Dashboard | Journal entry (won't post until it balances) |
|---|---|
| ![Dashboard with cash, this month's revenue and expenses, and recent entries](docs/screenshots/dashboard.png) | ![New journal entry form showing live totals and a red difference](docs/screenshots/journal-entry.png) |
| **Balance sheet** (prior years closed into retained earnings) | **Income statement** with revenue and expenses by fiscal year |
| ![Balance sheet for Demo Company](docs/screenshots/balance-sheet.png) | ![Income statement with a bar chart by fiscal year](docs/screenshots/income-statement.png) |

Screenshots show the demo data that `docker compose up` loads.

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
- **Sign in with Google (optional).** OpenID Connect code flow with PKCE, finished on the server, with no Google
  script in the page. A Google account is linked on purpose (when accepting an invitation, or from My account with
  the password) and matched by Google's account id, never by email.
- **Reports.** General ledger with running balances, trial balance, balance sheet and income statement (with a
  revenue-and-expenses-by-fiscal-year chart), computed live from the posted lines. The dashboard's cash figure sums
  the accounts marked as cash or bank, never guessing from account names.
- **Year end without closing entries.** Each business sets its fiscal year-end month and a Retained Earnings account.
  The balance sheet and trial balance move earlier years' income into retained earnings and show only this year's as
  current net income, computed at report time, so changing the year end needs no re-closing. Accounts marked as
  owner's draws close the same way. A lock date that a
  business admin can move rejects postings and reversals into closed periods. The service checks it, and so does the
  same database trigger that numbers entries, so a posting can't slip in while the lock date changes.
- **A journal entry form that won't let you post a mistake.** Searchable account picker, live debit/credit totals,
  the difference in red until it balances, and Post enabled only for a balanced entry with at least two valid lines.
  Money is decimal math on strings in the browser too. Dates inside a locked period or past the end of next fiscal
  year are rejected; future dates get a warning. Each entry records who posted it.
- **Well tested.** About 320 back-end unit and integration tests run against a real PostgreSQL (Testcontainers),
  including tests that the database itself rejects bad data and that one business can never reach another's. Vitest
  and React Testing Library cover the front end's money handling, the journal form and the sign-in and routing flows.
  Playwright end-to-end tests drive the real app in a browser, including reading an invitation email from Mailpit.

---

## Tech Stack

### Backend
| Area | Technology |
|---|---|
| Language | Java 21 (LTS) |
| Framework | Spring Boot 4 (Web MVC, Data JPA, Security, Validation, Mail) |
| Build | Maven (wrapper) |
| Security | Spring Security, JWT (HS256, OAuth2 resource server), BCrypt password hashing, optional Google sign-in (OpenID Connect) |
| Email | Spring Boot Mail (SMTP); Mailpit for local development |
| API docs | springdoc-openapi (Swagger UI) |

### Database
| Area | Technology |
|---|---|
| Database | PostgreSQL 17 (Docker), with row-level security for business isolation |
| Migrations | Flyway |

### Frontend
| Area | Technology |
|---|---|
| Framework | React 19 + Vite |
| Language | TypeScript (strict mode) |
| Styling | Tailwind CSS |
| Data & routing | TanStack Query, React Router |
| Forms & validation | React Hook Form + Zod |
| Money | decimal.js |
| Serving | nginx (Docker), which also proxies `/api` to the back end |

### Testing
| Layer | Tools |
|---|---|
| Backend | JUnit 5, Mockito, AssertJ, Testcontainers, JaCoCo coverage (80% minimum line coverage in the journal, report, business and auth packages) |
| Frontend | Vitest, React Testing Library |
| End-to-end | Playwright (Chromium), against the app in Docker Compose; Mailpit's API for emails |

### DevOps
- Docker and Docker Compose (PostgreSQL, Mailpit, back end, front end)
- GitHub Actions CI on every push and pull request: back-end tests with coverage, front-end lint, type check, tests
  and build, then both Docker images and the end-to-end tests
- Dependabot: weekly updates for Actions, Maven, npm and Docker base images
- AWS hosting: one EC2 instance (ARM) running Docker Compose behind Caddy (automatic HTTPS), defined in Terraform
  ([`infra/`](infra/README.md)); email through Amazon SES; daily snapshots
- Continuous deployment: on `main`, CI builds ARM images, pushes them to GHCR and deploys over AWS Systems Manager,
  signing in to AWS with GitHub OIDC (no stored AWS keys, no SSH)

---

## Architecture

![Architecture: the React front end calls the Spring Boot API over HTTPS with JSON and a JWT; the API uses PostgreSQL 17 as a restricted role and sends email over SMTP](docs/architecture.svg)

See [`DESIGN.md`](DESIGN.md) for the full design: accounting rules, schema, API and phases.

---

## Getting Started

### Quick start: everything in Docker

All you need is Docker.

```bash
docker compose up -d --build --wait
```

- App: http://localhost:3000
- Mailpit (inbox for invitation and password-reset emails): http://localhost:8025
- API and Swagger UI: http://localhost:8081/swagger-ui.html

Compose starts the back end with the `dev` profile, which loads two demo businesses. Sign in with one of the demo
logins below.

### Development setup

Prerequisites: Java 21, Node.js 22+, Docker. Maven comes with the project (`./mvnw`).

1. Start only PostgreSQL and Mailpit:
   ```bash
   docker compose up -d --wait postgres mailpit
   ```
2. Run the back end with demo data (Flyway applies the migrations on startup):
   ```bash
   cd backend
   ./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
   ```
   API: http://localhost:8080/api/v1, Swagger UI: http://localhost:8080/swagger-ui.html
3. Run the front end (it proxies `/api` to the back end on port 8080):
   ```bash
   cd frontend
   npm ci
   npm run dev
   ```
   App: http://localhost:5173. Links in emails point here by default.

### Demo logins

Demo logins (`dev` profile only):

| Email | Password | Role |
|---|---|---|
| `demo@ledger.local` | `demo1234` | Business admin of Demo Company, user in Second Company |
| `bookkeeper@ledger.local` | `bookkeeper1234` | User in Demo Company |
| `second@ledger.local` | `second1234` | Business admin of Second Company (June year end, locked through 2026-06-30) |
| `admin@ledger.local` | `admin1234` | System admin |

Or try the API directly (with the development setup on port 8080):
```bash
curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"demo@ledger.local","password":"demo1234"}'
# then, with the returned token and a business id from the response:
curl -s localhost:8080/api/v1/businesses/1/reports/trial-balance -H "Authorization: Bearer <token>"
```

Without the `dev` profile the database starts empty. Set `LEDGER_BOOTSTRAP_ADMIN_EMAIL` to have the first system
admin invited by email at startup. Set `LEDGER_JWT_SECRET` (at least 32 bytes) anywhere shared or deployed; without
it, login tokens stop working whenever the app restarts.

### Sign in with Google (optional)

Off unless configured, and off on the live demo. To turn it on locally:

1. In the [Google Cloud console](https://console.cloud.google.com), create a project. Under **Google Auth Platform**,
   set the app name and support email, choose audience **External**, and while the app is in **Testing** add your
   Google account as a test user.
2. Under **Clients**, create an OAuth client of type **Web application** with these authorized redirect URIs:
   - `http://localhost:3000/auth/google/callback` (Docker Compose)
   - `http://localhost:5173/auth/google/callback` (`npm run dev`)

   The redirect URI the app uses is always `${LEDGER_APP_BASE_URL}/auth/google/callback`.
3. Put the client id and secret in a `.env` file at the repository root (git-ignored; Compose reads it):
   ```
   LEDGER_GOOGLE_CLIENT_ID=....apps.googleusercontent.com
   LEDGER_GOOGLE_CLIENT_SECRET=...
   ```
   For `./mvnw spring-boot:run`, set the same two environment variables instead.
4. Restart the back end (`docker compose up -d --build --wait`). The sign-in page now shows "Sign in with Google".

A Google account works only once it is linked: accept an invitation with "Continue with Google", or sign in with your
password and choose **Connect Google** on the account page. The demo logins can do the latter.

### Running tests
```bash
# Back end: unit + integration tests and the coverage check (Docker must be running for Testcontainers)
cd backend && ./mvnw verify

# Front end: type check and Vitest tests
cd frontend && npm run typecheck && npm test

# End-to-end: start the app in Docker first, then run Playwright (details in e2e/README.md)
docker compose up -d --build --wait
cd e2e && npm ci && npx playwright install chromium && npm test
```

CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) runs all of these on every push and pull request.

---

## Roadmap

The project is being built in phases (details in [`DESIGN.md`](DESIGN.md) §10).

- [x] Phase 0: project setup
- [x] Phase 1: database schema with integrity rules enforced in PostgreSQL
- [x] Phase 2: chart of accounts API
- [x] Phase 3: journal entries API (posting rules, reversals)
- [x] Phase 4: general ledger and financial reports
- [x] Phase 5: multiple businesses with row-level security, roles and JWT login, email invitations and password reset
- [x] Phase 6: React + TypeScript front end, and Docker images for the whole app
- [x] Phase 7: GitHub Actions CI and Playwright end-to-end tests
- [x] Phase 9: year end. Each business sets its fiscal year-end month and a Retained Earnings account. The balance
  sheet and trial balance show prior years' income in retained earnings and only this year's as current net income,
  computed live with no closing entries. A lock date that a business admin can move rejects postings into closed
  periods, in the service and in the database.
- [x] Phase 10: sign in with Google (optional, linked on purpose, matched by Google account id)
- [x] Phase 8: deploy to AWS (EC2 + Docker Compose + Caddy, Terraform, SES, continuous deployment from CI)
- [x] Phase 11: usage statistics for system admins: each user's last login, and how much each business posts (counts
  only, through one reviewed `SECURITY DEFINER` function, so row-level security stays intact)
- [x] Phase 12: starter chart of accounts. A new business can start with 14 standard accounts: a checkbox when a
  system admin onboards it, or "Add standard accounts" on its empty accounts page

Possible next steps after that: bank CSV import and reconciliation, an audit event log, report export.

---

## About

Built by **[Lance Wentz](https://www.linkedin.com/in/lance-wentz/)**, a senior Java engineer with 30+ years of
experience, most recently on enterprise manufacturing systems. I'm using this project to build production-quality
software on a modern Java/Spring and React stack.

**How it was built.** I wrote the specification first ([`DESIGN.md`](DESIGN.md): the accounting rules, schema, API
and phases) and built the app phase by phase with AI-assisted development (Claude Code). [`CLAUDE.md`](CLAUDE.md)
holds the project conventions the assistant follows. I reviewed every change against the spec, and the rules that
matter most are enforced by tests and by the database itself rather than by trust in any one layer.
