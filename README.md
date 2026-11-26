# Ledger

A full-stack, multi-tenant **double-entry bookkeeping** application for small businesses, built with Java 21, Spring Boot, PostgreSQL, and React + TypeScript.

The goal is a fast, simple core ledger that enforces real accounting rules (balanced entries, unchanging history, exact money math) and hides the debit/credit details behind everyday tasks like invoices, expenses, and deposits.

<!-- Add a screenshot here, e.g. ![Ledger dashboard](docs/screenshot.png) -->

---

## Highlights

- **Double-entry enforced at the core.** Every journal entry must balance (debits = credits), and this is checked inside a database transaction, so an unbalanced entry can never be saved.
- **Exact money math.** No `float` or `double` for money. The backend uses exact numeric types, the frontend uses `decimal.js`, and rounding rules are explicit.
- **Unchanging, auditable history.** Posted entries are never edited or hard-deleted. Corrections are made with reversing entries, voids, and period close.
- **Multi-tenant isolation.** Each business's data is kept separate using PostgreSQL **row-level security**, so one business can never see another's data.
- **Role-based access.** Owner/Admin and Bookkeeper/Staff roles, with stateless JWT authentication.
- **Standard chart of accounts.** Assets, Liabilities, Equity, Revenue, and Expenses, with numbered account codes and normal-balance sides, plus a starter chart of accounts for small businesses.
- **Well tested.** Unit, integration (real PostgreSQL via Testcontainers), and end-to-end (Playwright) tests run in CI.

---

## Tech Stack

### Backend
| Area | Technology |
|---|---|
| Language | Java 21 (LTS) |
| Framework | Spring Boot 4 (Web, Data JPA, Security, Validation) |
| Build | Maven (wrapper) |
| Security | Spring Security, JWT (HS256, OAuth2 resource server), BCrypt password hashing |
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
| Framework | React + Vite |
| Language | TypeScript (strict mode) |
| Styling | Tailwind CSS |
| Data & routing | TanStack Query, React Router |
| Forms & validation | React Hook Form + Zod |
| Money | decimal.js |

### Testing
| Layer | Tools |
|---|---|
| Backend | JUnit 5, Mockito, AssertJ, Testcontainers, JaCoCo coverage |
| Frontend | Vitest, React Testing Library |
| End-to-end | Playwright |

### DevOps
- Docker and Docker Compose
- GitHub Actions CI
- AWS hosting (planned)

---

## Architecture

```
┌──────────────────────┐      HTTPS / JSON + JWT      ┌──────────────────────────┐
│  React + TypeScript  │  ─────────────────────────▶  │   Spring Boot REST API   │
│  (Vite, Tailwind,    │                              │  (Security, JPA,         │
│   TanStack Query)    │  ◀─────────────────────────  │   Validation, Mail)      │
└──────────────────────┘                              └────────────┬─────────────┘
                                                                   │ JPA / JDBC
                                                                   ▼
                                                      ┌──────────────────────────┐
                                                      │  PostgreSQL 17           │
                                                      │  row-level security      │
                                                      │  Flyway migrations       │
                                                      └──────────────────────────┘
```

See [`DESIGN.md`](DESIGN.md) for the full design.

---

## Getting Started

### Prerequisites
- Java 21
- Node.js <!-- version -->
- Docker and Docker Compose

### 1. Start PostgreSQL and Mailpit
```bash
docker compose up -d
```

### 2. Run the backend
```bash
cd backend
./mvnw spring-boot:run
```
Flyway applies the database migrations on startup.

- API: http://localhost:8080 <!-- confirm port -->
- Swagger UI: http://localhost:8080/swagger-ui.html
- Mailpit (test email inbox): http://localhost:8025

### 3. Run the frontend
```bash
cd frontend
npm install
npm run dev
```
Open http://localhost:5173

### Running tests
```bash
# Backend unit + integration tests (Docker must be running for Testcontainers)
cd backend && ./mvnw verify

# Frontend unit tests
cd frontend && npm test

# End-to-end tests
cd frontend && npx playwright test
```

---

## Roadmap

The project is being built in phases.

- [x] Phases 1–4: <!-- e.g. project setup, auth, chart of accounts, journal entries -->
- [ ] Phase 5: <!-- current phase -->
- [ ] Phase 6–7: <!-- e.g. bank import & reconciliation, financial reports (P&L, Balance Sheet, Cash Flow) -->
- [ ] Phase 8: Deploy to AWS

---

## About

Built by **Lance** <!-- link to LinkedIn -->, a senior Java engineer with 30+ years of experience on enterprise manufacturing systems. I'm using this project to build production-quality software on a modern Java/Spring and React stack.
