# Ledger — Double-Entry Accounting System

**Design Document — v1.5**
**Author:** Lance
**Status:** v1.0 implemented through Phase 4. v1.1 (multiple businesses, roles, invitations) approved and implemented
through Phase 7 (CI and end-to-end tests). v1.2 (fiscal year and year end) implemented as Phase 9, which was built
before Phase 8. v1.3 (sign in with Google) is Phase 10. Phase 8 (AWS deployment) followed. v1.4 (usage statistics for
system admins) is Phase 11. v1.5 (starter chart of accounts) is Phase 12. Notes marked *as built* record where the implementation differs from the original text.

### Revision history

| Version | Change |
|---|---|
| 1.0 | Single business, any logged-in user can do everything. |
| 1.1 | Online app hosting many businesses: shared tables with `business_id` plus PostgreSQL row-level security; three roles (system admin, business admin, user); users can belong to several businesses; email invitations and password reset; business suspension. Phase 5 is split into 5a–5c. Changed sections: §1, §2, §3, §4, §5.2, §5.4 (new), §6.3, §6.4 (new), §7, §8, §9, §10, §11, §12. |
| 1.2 | Fiscal year and year end, replacing stretch goal "period close": a per-business fiscal year-end month, a designated Retained Earnings account, a **computed** year-end close (reports split equity into retained earnings and current-year net income; no closing entries are posted), and a **lock date** that rejects postings into closed periods (R11). New Phase 9 after Phase 8. Changed sections: §1, §5.2, §5.3, §5.4, §5.5 (new), §6.5 (new), §7.3, §7.4, §7.5, §7.7, §8, §9, §10, §11, §12. |
| 1.3 | Sign in with Google (OpenID Connect, authorization code flow with PKCE, completed by the back end). A Google account is linked to a user on purpose (when accepting an invitation, or from My account with the current password) and matched only by Google's subject id, never by email. Users may sign in with a password, Google, or both. Off unless configured. New Phase 10. Changed sections: §1.2, §3, §5.4, §6.7 (new), §7, §8.1, §9, §10, §12. |
| 1.4 | Usage statistics for system admins: each user's last login time, and per business the entries posted in the last 30 days, in total, and when last. Counts and timestamps only; a system admin still never sees a business's books. New Phase 11. Changed sections: §6.8 (new), §7.6, §8.1, §9, §10, §12. |
| 1.5 | Starter chart of accounts: a standard set of 14 accounts that a new business can start with, chosen by the system admin when onboarding (a checkbox, ticked by default) or added later by a business admin while the business has no accounts. No schema change. New Phase 12. Changed sections: §5.6 (new), §7.2, §7.6, §7.7, §8.1, §10, §12. |

---

## 1. Purpose

Ledger is a web-based double-entry bookkeeping application for small businesses. One installation hosts many
businesses, each with its own completely separate books. It records financial transactions as balanced journal entries
and produces the standard financial reports (trial balance, balance sheet, income statement).

This is also a **portfolio project**. The code should show modern, production-quality practices: clean architecture, strong typing, automated tests, containers, CI/CD, and cloud deployment. Clarity and correctness matter more than feature count.

### 1.1 Goals (v1)
- Maintain a chart of accounts.
- Record balanced journal entries (total debits = total credits, always).
- Treat posted entries as immutable; correct mistakes with reversing entries.
- View the general ledger for any account.
- Produce a trial balance, balance sheet, and income statement.
- Require authenticated users.
- Host many businesses in one installation, with each business's books isolated from every other business, enforced
  in the database as well as in the application (§5.4).
- Three roles: system admin, business admin, user (§5.4). One person can belong to several businesses.
- Onboard users by email invitation; let users reset a forgotten password by email.
- Close a fiscal year: reports carry prior years' income in Retained Earnings, and a lock date protects closed
  periods from new postings (§5.5, Phase 9).
- Run locally with one command (`docker compose up`).
- Run tests automatically on every push to GitHub.

### 1.2 Non-Goals (v1)
- Multi-currency
- Tax, payroll, inventory, invoicing, AP/AR sub-ledgers
- Self-service sign-up (system admins onboard businesses)
- Permissions finer than the three roles (e.g. a read-only role; see §11)
- System admins reading a business's books (they manage businesses and users only)
- Single sign-on other than Google sign-in (v1.3, §5.4), multi-factor authentication, changing a user's email
  address
- Closing entries posted to the journal (the year-end close is computed in reports, §5.5)
- Monthly or other sub-year periods; the lock date is a single date, not a period table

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
9. **Never trust a business id from a request body.** The business comes only from the URL path, after the access
   check in §5.4. Every query on accounting data is scoped to that business, and row-level security (§6.4) backs this
   up.

---

## 3. Technology Stack

| Layer | Choice | Notes |
|---|---|---|
| Language (back end) | Java 21 (LTS) | Use records, `var`, and modern switch where they help readability |
| Framework | Spring Boot 4.x (latest stable) | Spring Web, Spring Data JPA, Spring Security, Validation |
| Build | Maven | Use the Maven wrapper (`./mvnw`) |
| Database | PostgreSQL 16+ | Row-level security for business isolation (§6.4) |
| Migrations | Flyway | `src/main/resources/db/migration` |
| API docs | springdoc-openapi | Swagger UI at `/swagger-ui.html` |
| Auth | Spring Security + JWT | Stateless; BCrypt password hashing. JWTs are signed and verified with `spring-boot-starter-oauth2-resource-server` (Nimbus JOSE), HS256. *(v1.3)* Google sign-in uses the same Nimbus library to check Google's ID tokens and Spring's `RestClient` for the code exchange: no new dependency, no Google JavaScript in the front end |
| Email | `spring-boot-starter-mail` (SMTP) | Invitations and password reset. Local development uses **Mailpit** (`axllent/mailpit`) in Compose to catch outgoing mail; tests use a fake sender |
| Language (front end) | TypeScript (strict mode) | |
| UI framework | React 18+ with Vite | As built: React 19, Vite 8 |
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
| Hosting | AWS (Phase 8) | *As built:* one EC2 instance (`t4g.small`, `us-east-2`) running Docker Compose behind Caddy, Terraform, Amazon SES; see §10 |

---

## 4. Repository Layout

A monorepo:

```
ledger/
├── CLAUDE.md
├── DESIGN.md                 # this file
├── README.md
├── docker-compose.yml        # postgres + mailpit + backend + frontend
├── .github/                  # workflows/ci.yml, dependabot.yml
├── backend/
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/
│       ├── main/java/com/lance/ledger/
│       │   ├── LedgerApplication.java
│       │   ├── account/        # entity, repository, service, controller, DTOs
│       │   ├── journal/        # entries + lines
│       │   ├── report/         # trial balance, balance sheet, income statement
│       │   ├── business/       # businesses, memberships, business context, system-admin endpoints
│       │   ├── auth/           # users, login, JWT, security config, invitations, password reset, email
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
│       ├── features/members/
│       ├── features/admin/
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

**Subtypes** *(added later)*. An account can carry one optional subtype, which the reports use instead of guessing
from names. Each fits one type only; it can be set or cleared at any time, postings or not.

| Subtype | Type | Effect |
|---|---|---|
| `CASH` | ASSET | Cash and bank accounts. The dashboard's cash balance is their sum. |
| `DRAWS` | EQUITY | Owner's draws or dividends. Closed into retained earnings at each fiscal year end, like income (§5.5). |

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
| R9 | Entry numbers are sequential **per business**, start at 1, have no gaps, and are never reused. *(v1.0: one global sequence.)* | DB trigger + per-business counter (§6.4) |
| R10 | An entry, its lines, the accounts they post to, an account's parent, and a reversal's original all belong to the **same business**. | DB composite foreign keys + service |
| R11 | An entry's date must be **after the business's lock date** (`locked_through`), when one is set. Reversals included. *(v1.2)* | Service + DB trigger (§6.5) |
| R12 | An entry's date must be **no later than the last day of the next fiscal year** (relative to today), which catches mistyped years. Reversals included. Dates after today but within the limit are allowed; the front end warns about them. *(Added later.)* | Service (depends on "today", so not in the DB) |

### 5.3 Correcting Mistakes
There is no edit. To fix a posted entry, the user **reverses** it (which creates a mirror-image entry dated today, or a chosen date) and then posts a new, correct entry. This keeps a full audit trail. It is standard accounting practice and a deliberate design decision.

A reversal is a new entry, so it follows R11: an entry in a locked period can still be reversed, but the reversal must
be dated after the lock date. The default date (today) normally is.

### 5.4 Businesses, Users and Roles *(new in v1.1)*

**Business.** A set of books: its own chart of accounts, journal and reports. Status is `ACTIVE` or `SUSPENDED`.

**User.** A person with one login: an email, plus a password, a linked Google account (v1.3), or both. Status:
- `INVITED`: invited by email but has not accepted yet (no password, no Google account).
- `ACTIVE`
- `DEACTIVATED`: a system admin switched the user off everywhere.

Users are never deleted, because journal entries record who posted them.

**Membership.** Links a user to a business with a role. A user can have memberships in any number of businesses, with a
different role in each. A membership can be deactivated, which removes the user from that business only.

| Role | Scope | Can |
|---|---|---|
| **System admin** | The whole installation; no memberships | Onboard businesses (create one and invite its first business admin); rename, suspend and reactivate businesses; invite more system admins; deactivate and reactivate users globally; add a business admin to a business, or resend an invitation, to fix a lockout. **Cannot** read or change any business's books. |
| **Business admin** | One business, through a membership | Everything a user can, plus: invite users and business admins to that business, change members' roles, deactivate and reactivate memberships, resend invitations. Set the business's fiscal year-end month, Retained Earnings account and lock date (§5.5, v1.2). |
| **User** | One business, through a membership | All accounting functions in that business: accounts, journal entries, reversals, ledger, reports. Can see the member list. Cannot change members. |

Access rules:

| # | Rule | Enforced In |
|---|---|---|
| A1 | Every request for a business's data must come from an `ACTIVE` user with an **active membership** in that business. Otherwise the response is **404**, so business ids can't be probed. | Service (per request) |
| A2 | A **suspended** business rejects all requests for its data from its members with **403** `business-suspended`. Its data is kept unchanged. System admins can still manage it. | Service (per request) |
| A3 | Business data is isolated: a database session sees only the rows of the business it was set to. | DB row-level security (§6.4) |
| A4 | Every business has at least one **business admin** whose membership is active and whose user is not `DEACTIVATED`. Invited admins count, which is how a new business is created. Demoting, deactivating, or globally deactivating the last one fails with **409** `last-business-admin`. | Service (locks the business row) + DB deferred constraint trigger |
| A5 | Once any system admin exists, at least one non-`DEACTIVATED` system admin remains. Breaking this fails with **409** `last-system-admin`. | Service + DB deferred constraint trigger |
| A6 | A system admin account has **no memberships**. A person who also keeps books uses a second account with a different email. | Service + DB trigger |
| A7 | Roles and statuses are checked **on every request** from the database, not read from the JWT. Deactivation and suspension take effect immediately. Changing or resetting a password invalidates all earlier tokens. | Service |

Onboarding and passwords:
- **Invitations.**
  - Inviting an email with no account creates an `INVITED` user and emails them a one-time **activation link**. The
    user opens it, sets a display name and password, and becomes `ACTIVE`.
  - Inviting an email that already has an active account adds the membership straight away and sends a notification
    email (no link).
  - There are **no temporary passwords**.
- **Forgot password.**
  - The user enters an email; if an `ACTIVE` account exists, it gets a one-time **reset link**.
  - The response is identical whether or not the account exists, so accounts can't be discovered this way.
- **Tokens.**
  - Random (32 bytes, URL-safe). Only a SHA-256 hash is stored.
  - Single use. Activation links expire after **7 days**, reset links after **1 hour**.
  - Issuing a new token of the same purpose for a user invalidates that user's older ones.
- **Passwords.** 8–72 characters (BCrypt's limit is 72 bytes), no composition rules.
- **The first system admin.**
  - At startup, if no non-`DEACTIVATED` system admin exists and `LEDGER_BOOTSTRAP_ADMIN_EMAIL` is set, the app creates
    that system admin and sends an activation link.
  - Once one exists this does nothing, so restarts are harmless. It is also the operator's recovery path.
  - *(As built:)* if the configured email is a system admin who hasn't activated yet, a restart sends a fresh link,
    so an expired bootstrap link is fixed by restarting.
  - No password ever appears in configuration, migrations or logs.
  - The `dev` profile seeds a ready-to-use system admin instead.

**Sign in with Google** *(v1.3)*. Optional: it is on only when a Google OAuth client id and secret are configured
(`LEDGER_GOOGLE_CLIENT_ID`, `LEDGER_GOOGLE_CLIENT_SECRET`). Off, every Google endpoint answers 404 and the front end
shows no Google buttons.
- **Flow.** OpenID Connect authorization code flow with PKCE, completed by the back end:
  1. The front end creates a random `state`, `nonce` and PKCE verifier, keeps them in `sessionStorage`, and sends the
     browser to Google (scopes `openid email profile`).
  2. Google redirects back to `${LEDGER_APP_BASE_URL}/auth/google/callback?code=…&state=…`. The page checks `state`,
     removes the code from the address bar, and posts `{code, codeVerifier, nonce}` to the API.
  3. The back end exchanges the code at Google's token endpoint with the client secret. It checks the returned ID
     token's signature against Google's published keys, `iss` (Google), `aud` (our client id), `exp`, `nonce`, and
     that `email_verified` is true.
  4. The user is found by the token's `sub` (Google's permanent account id), and the response is the same as a
     password login.
- **Why this flow.** No Google script runs in our pages (the session token lives in `sessionStorage` on our origin),
  so the page security headers stay as they are. The client secret never reaches the browser.
- **Linking is deliberate; email is never used to match.** A Google account can stay "verified" for an address its
  owner no longer controls. A Google account is linked only:
  - when an invited user accepts with "Continue with Google" instead of choosing a password (the invitation link
    proves they control the invited mailbox), or
  - by a signed-in user from My account ("Connect Google"), with their current password.

  Signing in with a Google account that no user has linked is 401 `google-not-linked`, which tells the person to sign
  in with their password and connect Google first. The lookup is by Google id, so this reveals nothing about which
  emails have accounts. The user's email in Ledger never changes to match Google's.

| # | Rule | Enforced In |
|---|---|---|
| A8 | Every `ACTIVE` user can sign in: they have a password, a linked Google account, or both. | Service + DB `CHECK` |
| A9 | A Google account is linked to at most one user. Linking one that is already linked → **409** `google-already-linked`. | Service + DB `UNIQUE` |
| A10 | Connecting or disconnecting Google needs the current password (422 `wrong-password`), so a stolen session token can't attach another Google account. A user without a password can't disconnect (422 `last-sign-in-method`); they set a password first through "Forgot password". | Service |
| A11 | Disconnecting Google invalidates every earlier token, like a password change (A7), and returns a new one. Deactivation blocks Google sign-in like any other sign-in. | Service |

- A user without a password can't use "change password" (422 `no-password`); "Forgot password" sets their first one.
- Reactivating a deactivated user returns them to `ACTIVE` if they have a password or a linked Google account, else
  to `INVITED`.
- System admins may link Google too. A6 is unaffected.

### 5.5 Fiscal Year and Year End *(new in v1.2)*

Each business has three year-end settings, all changed by a business admin (§7.5):

| Setting | Default | Meaning |
|---|---|---|
| Fiscal year-end month | 12 (December) | The fiscal year ends on the **last day** of this month. A fiscal year is named by the calendar year it ends in (a year ending 2027-06-30 is FY2027). |
| Retained Earnings account | none | An **EQUITY** account of the same business. Optional. |
| Lock date (`locked_through`) | none | Entries dated on or before it are rejected (R11). |

**Fiscal year start.** For a date `d`, `fyStart(d)` is the first day of the month after the year-end month, in the
latest year where that day is on or before `d`. With a June year end: `fyStart(2027-03-15) = 2026-07-01`,
`fyStart(2027-07-01) = 2027-07-01`.

**Computed year-end close.** No closing entries are posted. Revenue and expense accounts keep their full history, and
the reports split equity at `fyStart(asOf)`:
- **Prior years' income** = revenue − expense dated before `fyStart(asOf)`. It is added to the Retained Earnings
  account's own balance and shown on that account's line. With no Retained Earnings account set, it is shown on a
  computed line named "Retained earnings".
- **Draws** *(added later)*: accounts with subtype `DRAWS` close the same way. They show only the draws dated from
  `fyStart(asOf)`, and earlier draws are subtracted from the retained earnings above. So retained earnings = prior
  years' income − prior years' draws (+ anything posted to the account directly), and owner's capital is never
  touched. Unmarked, a draws account is an ordinary equity account that keeps every year's draws.
- **Current year net income** = revenue − expense dated from `fyStart(asOf)` through `asOf`, shown on a computed line.
- Totals are unchanged by the split, so the balance sheet and trial balance balance exactly as before.
- Changing the year-end month or the Retained Earnings account changes how **all** reports, including past dates,
  split equity (never the totals). That is intended: nothing is stored, so nothing needs re-closing. The settings page
  says so.

**Lock date.**
- A business admin sets it to close a period, typically the last day of a fiscal year once that year is filed.
- It must be **today or earlier** (by the injected `Clock`); null means nothing is locked.
- It can move **forward or back**. Moving it back reopens a period. Every change records when and by whom
  (`locked_through_changed_at`, `locked_through_changed_by`); a full history waits for the audit log (§11).
- It is independent of the fiscal year: it can be any date, such as a month end.

### 5.6 Starter Chart of Accounts *(new in v1.5)*

A new business has no accounts, and nothing can be posted until it has some. The **starter chart** is a standard
small-business set it can begin with:

| Code | Name | Type | Subtype |
|---|---|---|---|
| 1000 | Cash | ASSET | `CASH` |
| 1100 | Accounts Receivable | ASSET | |
| 1500 | Equipment | ASSET | |
| 2000 | Accounts Payable | LIABILITY | |
| 2100 | Loan Payable | LIABILITY | |
| 3000 | Owner's Capital | EQUITY | |
| 3100 | Owner's Draws | EQUITY | `DRAWS` |
| 3900 | Retained Earnings | EQUITY | |
| 4000 | Sales Revenue | REVENUE | |
| 4100 | Service Revenue | REVENUE | |
| 5000 | Rent Expense | EXPENSE | |
| 5100 | Utilities Expense | EXPENSE | |
| 5200 | Supplies Expense | EXPENSE | |
| 5300 | Wages Expense | EXPENSE | |

- It is the same set as the dev seed (§6.3), with the subtypes set. All accounts are active, top-level and have no
  description.
- Adding it also makes 3900 the business's Retained Earnings account (§5.5). The fiscal year-end month stays December.
- It can be added in two ways:
  - When a system admin onboards the business, with a checkbox that is ticked by default (§7.6). The business, its
    first admin's membership and the accounts are created in one transaction: all or nothing.
  - Later, by a business admin, but **only while the business has no accounts at all**, active or not (§7.2).
    Otherwise 409 `accounts-exist`, so it never mixes with accounts someone already set up.
- After that they are ordinary accounts: renamed, re-coded, deactivated or added to like any other (code and type lock
  once posted to, R-rules unchanged).
- The list lives in code (`account.StarterChart`), not in a table: there is one standard set, and changing it later
  affects only businesses that add it afterwards.
- A system admin still never reads a business's books (§1.2): onboarding creates the accounts but returns none of them.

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

**v1.1 additions (dev profile only).** A dev seed that depends on schema migration `V<n>` is versioned
`V<n>_1__...` in `db/seed`, so it runs right after `V<n>` and never collides with a later schema version.
- V6 moves the V5 data into a business, renamed **Demo Company** by `V6_1`.
- `V7_1` adds:
  - `demo@ledger.local` / `demo1234`: the V5 demo user, now with an email; business admin of Demo Company and user in a
    second business, **Second Company**, which has a few accounts and entries of its own.
  - `admin@ledger.local` / `admin1234`: a system admin.
  - `bookkeeper@ledger.local` / `bookkeeper1234`: a user in Demo Company only.
  - `second@ledger.local` / `second1234`: business admin of Second Company. *(Added when built: Second Company needs
    an admin of its own, A4.)*
- `V9_1` (v1.2, §6.5) gives both businesses a Retained Earnings account and entries in their previous fiscal year.
  Second Company has a June year end and is locked through 2026-06-30, so the demo shows a non-December year and a
  lock date.
- `V9_2` *(added later)* gives Demo Company three more past fiscal years of entries (FY2023, FY2024 and more of
  FY2025), so the reports and the computed year-end close show several prior years. A second seed after the same
  schema migration takes the next suffix (`V<n>_2`).
- `V10_1` *(added later, §6.6)* marks Demo Company's Owner's Draws (3100) as `DRAWS`. V10 itself already marks both
  businesses' Cash accounts as `CASH`.

### 6.4 Businesses, Users and Isolation (V6–V8) *(new in v1.1)*

V1–V5 stay as they are. New migrations change them.

**Existing data.**
- If V6 finds existing accounts or entries (the dev seed, or anything posted before v1.1), it creates one business
  named `Default Business`, assigns every existing row to it, and sets that business's entry counter to
  `max(entry_number) + 1`.
- On an empty database it creates nothing.
- The V4 immutability triggers are disabled **only around the backfill `UPDATE`s** and re-enabled in the same
  migration.

```sql
-- V6__tenancy.sql (Phase 5a), abridged
CREATE TABLE business (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name              VARCHAR(100) NOT NULL,
    status            VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED')),
    next_entry_number BIGINT       NOT NULL DEFAULT 1 CHECK (next_entry_number >= 1),   -- R9
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- account: business_id NOT NULL; codes unique per business; parent in the same business (R10)
ALTER TABLE account ADD COLUMN business_id BIGINT REFERENCES business(id);   -- backfill, then SET NOT NULL
--   UNIQUE (code)       -> UNIQUE (business_id, code)
--   + UNIQUE (id, business_id)                       -- target for composite FKs
--   FK parent_id        -> FOREIGN KEY (parent_id, business_id) REFERENCES account(id, business_id)

-- journal_entry: business_id NOT NULL; numbering per business (R9); reversal in the same business (R10)
--   entry_number: drop DEFAULT and UNIQUE -> UNIQUE (business_id, entry_number); DROP SEQUENCE journal_entry_number_seq
--   + UNIQUE (id, business_id)
--   FK reverses_entry_id -> FOREIGN KEY (reverses_entry_id, business_id) REFERENCES journal_entry(id, business_id)
--   (UNIQUE (reverses_entry_id) stays: R8)
--   idx_journal_entry_date -> INDEX (business_id, entry_date)

-- journal_line: business_id copied from the entry so the DB can check R10
--   FOREIGN KEY (entry_id,   business_id) REFERENCES journal_entry(id, business_id) ON DELETE RESTRICT
--   FOREIGN KEY (account_id, business_id) REFERENCES account(id, business_id)       ON DELETE RESTRICT  -- R7

-- R9: BEFORE INSERT trigger on journal_entry assigns the number, ignoring any value supplied:
--   UPDATE business SET next_entry_number = next_entry_number + 1
--    WHERE id = NEW.business_id RETURNING next_entry_number - 1 INTO NEW.entry_number;
-- The row lock serializes postings within one business, and a rolled-back posting rolls back its number,
-- so there are no gaps.

-- Row-level security (A3)
--   CREATE ROLE ledger_app NOLOGIN (only if it does not exist; roles are cluster-wide)
--   GRANT SELECT, INSERT, UPDATE on all tables (and future tables via ALTER DEFAULT PRIVILEGES) to ledger_app.
--     No DELETE: nothing in the app deletes rows. Nothing on flyway_schema_history.
CREATE FUNCTION current_business_id() RETURNS BIGINT LANGUAGE sql STABLE AS
  $$ SELECT NULLIF(current_setting('app.business_id', true), '')::BIGINT $$;
--   ENABLE ROW LEVEL SECURITY on account, journal_entry, journal_line, each with
--   POLICY business_isolation USING (business_id = current_business_id())
--                             WITH CHECK (business_id = current_business_id())
```

**How the application uses row-level security.**
- **The application never runs as the table owner.** Every pooled connection runs `SET ROLE ledger_app` when it is
  opened (Hikari `connection-init-sql`).
- **Flyway uses its own connection** as the owner, outside the pool. *(As built: a `FlywayConfigurationCustomizer`
  builds it from the same `JdbcConnectionDetails` as the pool, so it needs no extra settings and works with the
  Testcontainers `@ServiceConnection`.)*
- **The business is set at the start of each business-scoped transaction** with
  `set_config('app.business_id', :id, true)`, which lasts for the transaction only. *(As built: a `JpaTransactionManager`
  subclass does this in `doBegin` from a thread-local set by the access-check interceptor.)*
- **What this protects against.** A query that forgets its business filter. It is **not** a defense against SQL
  injection: any SQL the app runs could `RESET ROLE` back to the owner. Parameterized queries remain the defense there.
  A separate login role for the app would close that gap, at the cost of creating and managing a second database
  user outside Flyway (Compose init script, Testcontainers, Phase 8 infrastructure).
- **If nothing set it, every accounting query returns no rows and every insert fails.** A missing scope fails closed;
  it never leaks data.
- **Which tables have row-level security.** `business`, `app_user`, `business_membership` and `user_token` don't,
  because admin and login code must read them across businesses. Those queries are scoped in the service. None of that
  code reads accounting tables.

```sql
-- V7__users_and_memberships.sql (Phase 5b), abridged
ALTER TABLE app_user
    ADD COLUMN email                  VARCHAR(254),          -- stored lower-case; backfill '<username>@ledger.local'
    ADD COLUMN status                 VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE'
                                      CHECK (status IN ('INVITED','ACTIVE','DEACTIVATED')),
    ADD COLUMN system_admin           BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN credentials_changed_at TIMESTAMPTZ  NOT NULL DEFAULT now(),   -- A7: tokens issued earlier are rejected
    ADD COLUMN updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now();
--   email: SET NOT NULL, UNIQUE, CHECK (email = lower(email))
--   password_hash: DROP NOT NULL; CHECK (status <> 'ACTIVE' OR password_hash IS NOT NULL)
--   DROP COLUMN username (login is by email)
--   The Phase 3 placeholder user 'system' becomes DEACTIVATED (its entries keep their created_by).

CREATE TABLE business_membership (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    business_id BIGINT      NOT NULL REFERENCES business(id),
    user_id     BIGINT      NOT NULL REFERENCES app_user(id),
    role        VARCHAR(16) NOT NULL CHECK (role IN ('BUSINESS_ADMIN','USER')),
    active      BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (business_id, user_id)
);
CREATE INDEX idx_membership_user ON business_membership(user_id);
-- If V6 created 'Default Business', every existing non-system user becomes its BUSINESS_ADMIN.
-- A4: deferred constraint triggers on business (INSERT), business_membership (INSERT/UPDATE) and
--     app_user (UPDATE OF status) check that each affected business still has an admin.
-- A5: deferred constraint trigger on app_user (UPDATE OF status, system_admin).
-- A6: trigger on business_membership rejects rows for system admins.

-- V8__user_tokens.sql (Phase 5c)
CREATE TABLE user_token (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES app_user(id),
    purpose     VARCHAR(10) NOT NULL CHECK (purpose IN ('INVITE','RESET')),
    token_hash  VARCHAR(64) NOT NULL UNIQUE,      -- hex SHA-256 of the token (as built: VARCHAR, which Hibernate
                                                  -- validates against a String; always exactly 64 characters)
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ,                      -- set when used or superseded
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_user_token_user ON user_token(user_id, purpose);
```

New SQLSTATEs to map in the error layer:
- **R10 composite-FK violations → `23503`.** The service already rejects an `accountId`, `parentId` or reversal id
  from another business exactly as it rejects an unknown id, because row-level security hides it. The database error
  is only a backstop and maps to the same response.
- **A4 and A5 triggers → `23514`,** with constraint `business_has_admin` or `system_has_admin`. Both map to 409.

### 6.5 Year End (V9) *(new in v1.2)*

V9 is the next free migration number when Phase 9 starts; if Phase 7 or 8 add migrations, it moves up, and so does its
dev seed (`V9_1`). *(As built: Phase 9 came before Phase 8, and Phase 7 added no migrations, so it is V9.)*

```sql
-- V9__year_end.sql (Phase 9), abridged
ALTER TABLE business
    ADD COLUMN fiscal_year_end_month        SMALLINT    NOT NULL DEFAULT 12
                                            CHECK (fiscal_year_end_month BETWEEN 1 AND 12),
    ADD COLUMN retained_earnings_account_id BIGINT,
    ADD COLUMN locked_through               DATE,
    ADD COLUMN locked_through_changed_at    TIMESTAMPTZ,
    ADD COLUMN locked_through_changed_by    BIGINT REFERENCES app_user(id),
    -- R10-style: the account must belong to this business
    ADD FOREIGN KEY (retained_earnings_account_id, id) REFERENCES account(id, business_id);

-- Backfill: a business with an EQUITY account coded '3900' gets it as its Retained Earnings account.

-- Retained Earnings must be EQUITY (constraint retained_earnings_is_equity, SQLSTATE 23514), checked by triggers on
--   business (INSERT/UPDATE OF retained_earnings_account_id) and account (UPDATE OF type).
--   SECURITY DEFINER with a fixed search_path, so the check sees the account whatever row-level security shows.

-- R11: CREATE OR REPLACE the R9 numbering function so the same statement that locks the business row also reads
--   the lock date:
--   UPDATE business SET next_entry_number = next_entry_number + 1
--    WHERE id = NEW.business_id
--   RETURNING next_entry_number - 1, locked_through INTO NEW.entry_number, v_locked_through;
--   IF v_locked_through IS NOT NULL AND NEW.entry_date <= v_locked_through THEN
--     RAISE ... USING ERRCODE = '23514', CONSTRAINT = 'journal_entry_period_open';
--   END IF;
-- Changing the lock date updates the same row, so a posting and a lock change are serialized: a posting can never
-- slip in under a lock date set by a transaction that committed first. Keeping R11 inside the R9 function (rather
-- than a separate trigger) means trigger firing order (alphabetical by name) can't put the check before the lock.
```

New SQLSTATEs to map in the error layer:
- **`journal_entry_period_open` (`23514`) → 422 `period-locked`.** The service checks R11 first; the trigger is the
  backstop.
- **`retained_earnings_is_equity` (`23514`) → 422 `retained-earnings-not-equity`.** Also checked first in the service,
  including when an account's type change would hit it.

The `V9_1` dev seed sets the demo businesses' Retained Earnings account to `3900` and adds entries in the previous
fiscal year, so the demo shows prior-year income in retained earnings.

*As built:*
- The constraint names are named in `V9__year_end.sql`: `business_fiscal_year_end_month_check`,
  `business_retained_earnings_same_business` (the composite foreign key) and the triggers
  `business_retained_earnings_is_equity` and `account_retained_earnings_is_equity`.
- The business-side Retained Earnings trigger reads the account `FOR SHARE`. That conflicts with a concurrent `UPDATE`
  of the account's type, so the two triggers can't both pass on stale data.
- The error layer reads the violated constraint's name from the PostgreSQL error itself (`PSQLException`; the JDBC
  driver moved from `runtime` to `compile` scope for this). Hibernate only extracts names from PostgreSQL's own
  "violates check constraint" messages, not from names raised by triggers with `USING CONSTRAINT`. Until Phase 9 the
  A4–A6 mapping (§6.4) matched only because the trigger *function* names in the error's context line contain the
  constraint names; it now uses the constraint name too.
- Dev seed: Demo Company keeps a December year end and gets two FY2025 entries (prior-year income 6,500.00).
  Second Company gets a June year end, a new `3900` Retained Earnings account, an FY2026 entry (1,800.00), and a lock
  date of 2026-06-30 recorded as set by its admin. The entries are inserted before the lock date is set, because R11
  would reject them afterwards. No lock date is set for Demo Company: the end-to-end tests post there with past
  dates.

### 6.6 Account Subtypes (V10) *(added later)*

- `account.subtype VARCHAR(10)`, nullable, with `CHECK` constraint `account_subtype_matches_type`: `CASH` only on
  ASSET, `DRAWS` only on EQUITY (§5.1). The service checks it first and answers 422 `invalid-subtype`.
- V10 marks existing asset accounts named cash, bank, checking or savings as `CASH`, so the dashboard shows the same
  figure as before the upgrade. It marks nothing as `DRAWS`: that changes how reports split equity, so a person
  decides it.
- The year-end split (§5.5) treats a `DRAWS` account like revenue and expense in the same single query.

### 6.7 Google Sign-In (V11) *(new in v1.3)*

```sql
-- V11__google_sign_in.sql
ALTER TABLE app_user
    ADD COLUMN google_subject VARCHAR(255),   -- the ID token's `sub`; NULL = not linked
    ADD CONSTRAINT app_user_google_subject_key UNIQUE (google_subject),                       -- A9
    DROP CONSTRAINT app_user_active_has_password,
    ADD CONSTRAINT app_user_active_can_sign_in                                               -- A8
        CHECK (status <> 'ACTIVE' OR password_hash IS NOT NULL OR google_subject IS NOT NULL);
```

No dev seed change: a linked Google account can't be used without a real Google client.

### 6.8 Usage Statistics (V12) *(new in v1.4)*

```sql
-- V12__usage.sql (abridged)
ALTER TABLE app_user ADD COLUMN last_login_at TIMESTAMPTZ;   -- NULL = never logged in
CREATE INDEX idx_journal_entry_business_created ON journal_entry (business_id, created_at);

CREATE FUNCTION business_activity(p_since TIMESTAMPTZ)
RETURNS TABLE (business_id BIGINT, entries_since BIGINT, total_entries BIGINT, last_posted_at TIMESTAMPTZ)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS $$ ... $$;
REVOKE ALL ON FUNCTION business_activity(TIMESTAMPTZ) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION business_activity(TIMESTAMPTZ) TO ledger_app;
```

- **Last login.** Set to the current time by every successful login: password, Google, and accepting an invitation
  with either (they log the user in). One column, overwritten each time; no login history is kept. A failed login
  records nothing. It is a plain `UPDATE` of that column, so `updated_at` and `credentials_changed_at` (A7) don't
  change. Staying signed in with an unexpired token is not a new login.
- **Business activity.** Row-level security (§6.4) shows `ledger_app` only the business in scope, and system-admin
  requests have none, so they can't count journal entries themselves. `business_activity` runs as its owner, which RLS
  does not apply to, and returns only counts and the latest posting time per business (entries are counted by
  `created_at`, when they were posted, not by entry date). Only `ledger_app` may call it. `ledger_app` still sees no
  journal rows directly.
- No dev seed change: last logins fill in as people sign in, so the live demo never shows made-up activity.

---

## 7. REST API

- Base path: `/api/v1`
- JSON only. Money is sent as **strings** (`"1250.00"`) so precision is never lost in JSON number parsing.
- Dates use ISO-8601 (`"2026-11-20"`).
- **Authentication.**
  - All endpoints except `/auth/login`, `/auth/activate` (and `/check`), `/auth/forgot-password`,
    `/auth/reset-password` (and `/check`), and *(v1.3)* `/auth/providers`, `/auth/google/login` and
    `/auth/activate/google` require `Authorization: Bearer <jwt>`.
  - The JWT holds only the user id (`sub`), `iat`, `exp` and `cv`, the user's `credentials_changed_at` in epoch
    milliseconds. *(As built: A7 compares `cv` with the stored value instead of comparing `iat`, whose one-second
    precision could accept a token issued in the same second as a password change.)* Expiry is configurable
    (`LEDGER_JWT_EXPIRY`) and defaults to 8 hours. The HS256 secret comes from `LEDGER_JWT_SECRET` (at least 32 bytes);
    when unset, a random key is generated at startup, so tokens don't survive a restart.
  - Roles, memberships and statuses are read from the database on each request (A7).
- List endpoints are paginated: `?page=0&size=20&sort=entryDate,desc`.
- Errors use **RFC 9457 Problem Details** (Spring's `ProblemDetail`), with field-level validation errors in an `errors` array.
- **Accounting endpoints are scoped to a business by path:** `/businesses/{businessId}/...` (A1, A2). *(v1.0 had no
  prefix.)*

### 7.1 Auth

| Method | Path | Description |
|---|---|---|
| POST | `/auth/login` | `{email, password}` → `{token, expiresAt, user, businesses}`. Any failure (wrong password, unknown, invited or deactivated user) is the same 401 |
| GET | `/auth/me` | `{user, businesses}`. `user` = `{id, email, displayName, systemAdmin, hasPassword, googleConnected}` (the last two *v1.3*); `businesses` = the user's active memberships: `[{id, name, status, role}]` |
| PUT | `/auth/me` | `{displayName}` |
| POST | `/auth/change-password` | `{currentPassword, newPassword}`; invalidates earlier tokens and returns a new `{token, expiresAt}`. Wrong current password → 422 `wrong-password`; new password breaking the rules → 422 `invalid-password`; *(v1.3)* user has no password → 422 `no-password` |
| GET | `/auth/providers` | *(v1.3)* Public. `{google: {clientId, authorizationUri, redirectUri}}`, or `{google: null}` when Google sign-in is not configured |
| POST | `/auth/google/login` | *(v1.3)* Public. `{code, codeVerifier, nonce}` → same as login. 401 `google-not-linked` (no user has linked this Google account), 401 `google-sign-in-failed` (code exchange or ID token check failed, or email not verified), 401 `invalid-credentials` (linked user not `ACTIVE`) |
| POST | `/auth/activate/google` | *(v1.3)* Public. `{token, displayName, code, codeVerifier, nonce}` → same as login. Accepts the invitation with Google instead of a password: links the Google account and makes the user `ACTIVE`. Bad invitation token → 422 `invalid-token`; Google account already linked → 409 `google-already-linked` |
| POST | `/auth/google/connect` | *(v1.3)* `{code, codeVerifier, nonce, currentPassword}` → `{user, businesses}`. 422 `wrong-password`; 409 `google-already-linked` (also when the user already has one linked) |
| POST | `/auth/google/disconnect` | *(v1.3)* `{currentPassword}` → new `{token, expiresAt}`; earlier tokens stop working. 422 `wrong-password`, `last-sign-in-method` |

*(v1.3)* With Google sign-in off, the four Google endpoints answer 404 `google-disabled`. The redirect URI is always
`${LEDGER_APP_BASE_URL}/auth/google/callback`, from configuration, never from the request. Codes and Google tokens
are never logged.
| POST | `/auth/activate` | `{token, displayName, password}` → same as login. Expired, used or unknown token → 422 `invalid-token` |
| POST | `/auth/activate/check` | `{token}` → `{email, displayName}` (the name the inviter typed, to pre-fill the form) without using the link up. Same 422 `invalid-token` as activating |
| POST | `/auth/forgot-password` | `{email}` → always 202 with no body |
| POST | `/auth/reset-password` | `{token, password}` → 204; invalidates earlier tokens. Bad token → 422 `invalid-token` |
| POST | `/auth/reset-password/check` | `{token}` → `{email, displayName}` without using the link up. Bad token → 422 `invalid-token` |

Links in emails point to the front end (`${LEDGER_APP_BASE_URL}/activate?token=…`, `/reset-password?token=…`). The
front end posts the token to the API and serves those pages with `Referrer-Policy: no-referrer`. On load, those pages
check the link first (the `/check` endpoints, POST so the token stays out of URLs and logs), so a used or expired link
says so before the form is filled in.

### 7.2 Accounts

All paths below are under `/businesses/{businessId}`.

| Method | Path | Description |
|---|---|---|
| GET | `/accounts` | List. Filters: `type`, `active`, `q` (search code/name) |
| GET | `/accounts/{id}` | Single account including current balance |
| POST | `/accounts` | Create |
| PUT | `/accounts/{id}` | Update name, description, parent, subtype. `code` and `type` are locked once the account has postings. Full replace: a missing `subtype` clears it. A subtype that doesn't fit the type → 422 `invalid-subtype` |
| POST | `/accounts/{id}/deactivate` | Deactivate |
| POST | `/accounts/{id}/activate` | Reactivate |
| POST | `/accounts/starter-chart` | *(v1.5)* Business admin only (else 403). Adds the starter chart (§5.6) → 201 with the created accounts, as the list returns them. The business already has any account → 409 `accounts-exist` |
| GET | `/accounts/{id}/ledger` | General ledger: `?from=&to=` → opening balance, lines with running balance, closing balance. Missing `from` means from the beginning, missing `to` means today (returned in `to`) |

There is no DELETE (R7).

**Example: create account**
```json
POST /api/v1/businesses/7/accounts
{ "code": "5400", "name": "Advertising Expense", "type": "EXPENSE", "subtype": null, "description": null, "parentId": null }
```

Accounts (list and single) and trial balance rows include `subtype` (`CASH`, `DRAWS` or null, §5.1).

### 7.3 Journal Entries

All paths below are under `/businesses/{businessId}`.

| Method | Path | Description |
|---|---|---|
| GET | `/journal-entries` | List. Filters: `from`, `to`, `accountId`, `q` |
| GET | `/journal-entries/{id}` | Entry with lines, and who posted it (`createdBy`, `createdByName`) |
| POST | `/journal-entries` | Create and post (validated against R1–R6, R10–R12) |
| POST | `/journal-entries/{id}/reverse` | Create a reversing entry. Body: `{ "entryDate": "...", "description": "..." }` (both optional). The date must be after the lock date (R11) and within R12 |

There is no PUT or DELETE (R5).

**Example: post an entry**
```json
POST /api/v1/businesses/7/journal-entries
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

All paths below are under `/businesses/{businessId}`.

| Method | Path | Description |
|---|---|---|
| GET | `/reports/trial-balance?asOf=` | Each account with a debit or credit balance; totals must match. *(v1.2:)* revenue and expense rows cover the current fiscal year only (`fyStart(asOf)` to `asOf`); prior years' income is folded into the Retained Earnings row, or a computed "Retained earnings" row (§5.5) |
| GET | `/reports/balance-sheet?asOf=` | Assets = Liabilities + Equity. *(v1.2:)* equity shows the Retained Earnings line including prior years' income, and a computed "Current year net income" line (§5.5). Response fields `retainedEarnings` (new: the Retained Earnings line's amount) and `currentNetIncome` (now the current fiscal year only; v1.1 was all time) |
| GET | `/reports/income-statement?from=&to=` | Revenue, expenses, net income. Unchanged in v1.2: the range is always explicit (the front end defaults it to the fiscal year to date) |

Each report response includes a `generatedAt` timestamp and a `balanced` boolean where it applies. If a report is ever out of balance, that is a bug, and a test must catch it.

### 7.5 Members and Settings (business admins) *(new in v1.1; settings v1.2)*

All paths below are under `/businesses/{businessId}`. Any member can `GET`; the rest need `BUSINESS_ADMIN` (else 403).

| Method | Path | Description |
|---|---|---|
| GET | `/members` | List: `[{userId, email, displayName, role, active, userStatus}]`, by email. Filters: `active`, `q`. Not paginated (a business has few members) |
| GET | `/members/{userId}` | One member *(added when built, as the `Location` target of an invite)* |
| POST | `/members` | Invite `{email, displayName, role}` → 201. New email: `INVITED` user + activation email. Existing active user: membership added + notification email. Already an active member → 409. Inactive member → 409 (use `activate`). System-admin email → 422 (A6). Deactivated user → 422 `user-deactivated` (a system admin reactivates it first) |
| PUT | `/members/{userId}` | `{role}` (A4) |
| POST | `/members/{userId}/deactivate` | Deactivate the membership (A4) |
| POST | `/members/{userId}/activate` | Reactivate the membership |
| POST | `/members/{userId}/resend-invitation` | New activation link for an `INVITED` user; 409 otherwise *(Phase 5c)* |
| GET | `/settings` | Year-end settings (§5.5): `{fiscalYearEndMonth, retainedEarningsAccount: {id, code, name} \| null, lockedThrough, lockedThroughChangedAt, lockedThroughChangedBy: {id, displayName} \| null, currentFiscalYear: {start, end}}` *(Phase 9)* |
| PUT | `/settings` | `{fiscalYearEndMonth, retainedEarningsAccountId, lockedThrough}` (full replace; nulls allowed except the month) → the settings. Month outside 1–12 → 400. Unknown account or another business's → 422. Not EQUITY → 422 `retained-earnings-not-equity`. Lock date after today → 422 `lock-date-in-future`. The `lockedThroughChanged*` fields change only when the lock date does *(Phase 9)* |

### 7.6 System administration *(new in v1.1)*

All paths below are under `/admin` and need a system admin (else 403). None of them return accounting data: no
amounts, accounts or entry descriptions. *(v1.4)* The usage endpoints return counts and timestamps only.

| Method | Path | Description |
|---|---|---|
| GET | `/admin/businesses` | List: `[{id, name, status, memberCount, createdAt}]`. Filters: `status`, `q` |
| POST | `/admin/businesses` | Onboard `{name, admin: {email, displayName}, starterChart}` → 201. Creates the business and its first business admin membership (invited or existing user, as in §7.5). *(v1.5)* `starterChart: true` also adds the starter chart (§5.6) in the same transaction; missing or `false` adds nothing, so existing clients are unchanged |
| GET | `/admin/businesses/{id}` | One business |
| PUT | `/admin/businesses/{id}` | `{name}` |
| POST | `/admin/businesses/{id}/suspend` | Suspend (A2) |
| POST | `/admin/businesses/{id}/reactivate` | Reactivate |
| GET | `/admin/businesses/{id}/members` | Member list, as §7.5 |
| POST | `/admin/businesses/{id}/admins` | Add a business admin `{email, displayName}` (lockout repair) → 200 with the member. An existing member is promoted and reactivated |
| POST | `/admin/businesses/{id}/members/{userId}/resend-invitation` | As §7.5 *(Phase 5c)* |
| GET | `/admin/users` | List all users: `[{id, email, displayName, status, systemAdmin, businessCount, googleConnected, lastLoginAt}]` (`googleConnected` *v1.3*; `lastLoginAt` *v1.4*, null = never). Filters: `status`, `systemAdmin`, `q`. Sort also by `lastLoginAt`, where never counts as the oldest (first ascending, last descending) |
| POST | `/admin/users/{id}/deactivate` | Deactivate globally (A4, A5) |
| POST | `/admin/users/{id}/activate` | Back to `ACTIVE` (or `INVITED` if it never set a password or linked Google) |
| POST | `/admin/users/{id}/resend-invitation` | New activation link for any `INVITED` user, including an invited system admin; 409 otherwise *(added when built: otherwise an invited system admin whose link expired could not be repaired)* |
| POST | `/admin/system-admins` | Invite a system admin `{email, displayName}`. Existing email → 409 (A6) |
| GET | `/admin/usage` | *(v1.4)* `{activeUsers, usersLoggedInLast7Days, usersLoggedInLast30Days, invitedUsers, activeBusinesses, businessesPostedLast30Days, entriesPostedLast30Days}`. User counts leave out system admins; the 30-day window is fixed |
| GET | `/admin/usage/businesses` | *(v1.4)* Paginated `[{id, name, status, memberCount, entriesLast30Days, totalEntries, lastPostedAt}]` (`lastPostedAt` null = never posted). Filters: `status`, `q`. Sort: `name`, `status`, `memberCount`, `entriesLast30Days`, `totalEntries`, `lastPostedAt` (default ascending, never posted first) |

### 7.7 Status Codes

| Code | When |
|---|---|
| 200 / 201 / 202 / 204 | Success / created (with `Location` header) / accepted (forgot password) / no content |
| 400 | Malformed JSON, bad parameter types |
| 401 | Missing, invalid or expired token; token issued before a password change; user deactivated; *(v1.3)* `google-not-linked`, `google-sign-in-failed` |
| 403 | Authenticated but not allowed: business suspended (A2), user calling a business-admin endpoint, non-system-admin calling `/admin` |
| 404 | Resource not found, **or** a business the caller is not an active member of (A1). A system admin calling a business data endpoint also gets 404. *(v1.3)* `google-disabled` |
| 409 | Conflict: duplicate account code, entry already reversed, already a member, last business admin (A4), last system admin (A5), *(v1.3)* `google-already-linked` (A9), *(v1.5)* `accounts-exist` |
| 422 | Business-rule violation (R1–R6, R10, R11 `period-locked`, R12 `date-too-far-ahead` with `latestDate`), invalid or expired email token, invalid year-end settings (`retained-earnings-not-equity`, `lock-date-in-future`), `invalid-subtype`, *(v1.3)* `no-password`, `last-sign-in-method` |

---

## 8. Front End

### 8.1 Pages

| Route | Page |
|---|---|
| `/login` | Login form, with a "Forgot password?" link. *(v1.3)* "Sign in with Google" when configured |
| `/forgot-password` | Email form; always shows "If an account exists, we sent a link" |
| `/reset-password?token=` | New password form |
| `/activate?token=` | Set display name and password. *(v1.3)* Or "Continue with Google" instead of a password |
| `/auth/google/callback` | *(v1.3)* Where Google sends the browser back. Finishes a sign-in, an activation, or a connect (which asks for the current password here, so it never has to survive the redirect) |
| `/` | After login: business picker. With one business, go straight to it; system admins go to `/admin` |
| `/b/:businessId` | Dashboard: cash balance, month-to-date revenue/expense, 10 most recent entries |
| `/b/:businessId/accounts` | Chart of accounts table grouped by type; create/edit dialog; activate/deactivate. *(v1.5)* With no accounts: a business admin sees "Add standard accounts" (the §5.6 list, confirmed in a dialog) next to "New account"; a user sees that a business admin can set them up |
| `/b/:businessId/accounts/:id` | Account ledger with date range and running balance |
| `/b/:businessId/journal` | Journal entry list with filters |
| `/b/:businessId/journal/new` | Journal entry form |
| `/b/:businessId/journal/:id` | Entry detail with a "Reverse" button |
| `/b/:businessId/reports/trial-balance` | Trial balance with as-of date |
| `/b/:businessId/reports/balance-sheet` | Balance sheet with as-of date (v1.2: Retained Earnings and Current year net income lines) |
| `/b/:businessId/reports/income-statement` | Income statement with date range (v1.2: defaults to the fiscal year to date) |
| `/b/:businessId/members` | Member list; invite, change role, deactivate, resend (actions shown to business admins only) |
| `/b/:businessId/settings` | *(v1.2)* Fiscal year-end month, Retained Earnings account (EQUITY accounts only), lock date with a "Lock through end of last fiscal year" shortcut and who last changed it. Editable by business admins, read-only for users. Warns that changing the month or account re-splits equity on all reports |
| `/admin/businesses`, `/admin/businesses/:id` | Business list, onboarding form, suspend/reactivate, members, add admin. *(v1.5)* The onboarding form has "Start with a standard chart of accounts", ticked by default |
| `/admin/users` | User list, deactivate/reactivate, invite system admin. *(v1.4)* Last login column ("Never" if none) and a sort by last login |
| `/admin/usage` | *(v1.4)* Usage: tiles for users logged in (7 and 30 days, out of active users), pending invitations (links to the invited users), businesses that posted and entries posted in the last 30 days; then a business activity table with search, status filter and sort |
| `/account` | Own display name and password. *(v1.3)* Sign-in methods: connect or disconnect Google |

### 8.2 Journal Entry Form (key UX)
- Dynamic rows: account picker (searchable, active accounts only), debit, credit, memo.
- Entering a debit clears the credit on that row, and the reverse.
- A live footer shows total debits, total credits, and the difference. The difference is highlighted in red when non-zero.
- The **Post** button is disabled until the entry is balanced and has at least 2 valid lines.
- *(v1.2)* A date on or before the lock date shows an error next to the date and disables **Post** (rule in
  `balance.ts`). The reverse dialog applies the same rule.
- Server-side 422 errors are shown inline.
- *(added later)* Each valid line says in words what it does to its account, under the account picker: "▲ Increases
  Computer Equipment by 1,500.00", "▼ Decreases Cash by 1,500.00". The direction follows the normal balances (§5.1),
  except that a debit increases a `DRAWS` account. It makes a swapped debit and credit easy to spot (rule
  `lineEffect` in `balance.ts`). Not shown on posted entries.

### 8.3 Conventions
- One typed API client module; types match the back-end DTOs (consider generating them from the OpenAPI spec).
- The JWT is kept in memory, with a refresh on page load via `/auth/me`. Logout clears it.
- The header shows the current business name and a switcher when the user has more than one. Different browser tabs
  can work in different businesses because the business is in the URL.
- A 403 `business-suspended` shows a "This business is suspended" page instead of the business's screens.
- Amounts are right-aligned with two decimals and thousands separators. Negative amounts in reports use parentheses.
- *(added later)* All action buttons look the same site wide (filled teal); only risky actions (reverse an entry,
  suspend a business, disconnect Google) are red. Table header rows stay at the top of the window while a long table
  scrolls (on phones, wide tables scroll sideways instead).
- *As built (Phase 6):*
  - The token lives in memory and is also kept in the tab's `sessionStorage`, so a reload (or a link opened from the
    app) doesn't sign the user out; on load the app checks it with `/auth/me`. Closing the tab forgets it. Any 401 on
    a request sent with the current token signs out, and the session also ends at `expiresAt`.
  - `Referrer-Policy: no-referrer` is sent for every page (nginx header, dev-server header and a `<meta>` tag), not
    only `/activate` and `/reset-password`.
  - DTO types are written by hand in `frontend/src/api/types.ts`, not generated from the OpenAPI spec.
  - The dashboard's "cash" is the sum of the accounts with subtype `CASH` *(until V10: asset accounts whose name
    contained cash, bank, checking or savings)*. The account form shows a checkbox for the subtype that fits the
    chosen type, and the chart of accounts shows a badge. Balances on the accounts page come from today's trial
    balance (one request).
  - In Docker, nginx serves the built app and proxies `/api/` to the back end, and in development Vite's dev server
    does the same, so the API needs no CORS.

---

## 9. Testing Strategy

| Level | Tooling | Must Cover |
|---|---|---|
| Unit | JUnit 5, AssertJ, Mockito | Every posting rule R1–R11; balance math by account type; report calculations; `fyStart` for every year-end month, leap days and year boundaries; token generation and expiry |
| Integration | Spring Boot Test + Testcontainers (PostgreSQL) | Each REST endpoint (happy path and errors); DB triggers reject bad raw SQL; auth required; **isolation** (below); access rules A1–A11; invitation and reset flows using a fake mail sender that records sent messages; *(v1.3)* Google sign-in, activation, connect and disconnect with a fake Google client, and the real client's code exchange and ID token checks against a local stub server |
| Front-end | Vitest + React Testing Library | Journal form balancing logic; money formatting |
| End-to-end | Playwright | Log in → create account → post entry → see it in the trial balance → reverse it → balances return to prior values. Plus: system admin onboards a business → invitation link (read from Mailpit's API) → activate → log in to that business |

**Isolation tests (required).**
- **Every business-scoped endpoint:** a member of business A calling it with business B's id, or with an id belonging
  to B in a path or body, gets 404/422 and sees none of B's data.
- **Raw SQL as `ledger_app`:**
  - With no business set, the session sees zero rows.
  - With business A set, it can't read or insert B's rows.
  - A line, parent or reversal that crosses businesses is rejected by the composite foreign keys.
- **Concurrency:**
  - Two concurrent "demote the other admin" requests leave at least one admin (A4).
  - Concurrent postings in one business get gapless numbers (R9).
  - A posting and a lock-date change in one business are serialized (R11): a posting dated inside the new lock
    period can't commit after the lock change commits.

**Test data.** Each test creates its own business through a helper, so tests no longer share accounts or totals. The
v1.0 workarounds (unique codes per test, future-year dates) are no longer needed for new tests.

Target at least 80% line coverage on `journal` and `report` packages (JaCoCo). From Phase 5 on, also `business` and
`auth`; from Phase 11, `usage`.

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

### Phase 5a — Businesses and Isolation *(v1.1)*
- **Schema:** V6 (§6.4) with `business`, `business_id` columns, composite foreign keys, per-business numbering,
  `ledger_app` role and row-level security; `V6_1` dev seed.
- **Business context:**
  - Requests to `/businesses/{businessId}/...` resolve and check the business (A1, A2).
  - Each transaction sets `app.business_id`.
  - Connections run as `ledger_app`; Flyway runs as the owner.
- **Endpoints:** move §7.2–§7.4 under the business prefix, and add §7.6 business endpoints (`/admin/businesses` without
  `admin` and members).
- **Placeholders until 5b:**
  - `/admin` is not yet protected.
  - `PlaceholderCurrentUser` stays, and a placeholder membership check treats it as a member of every business.
- **Tests:** update existing tests to create their own business.
- **Done when:**
  - The §9 isolation tests pass.
  - R9 numbering is per business and gapless, including after a rolled-back posting.
  - All earlier tests pass against the new paths.

### Phase 5b — Authentication and Roles *(v1.1)*
- **Schema:** V7 (§6.4) and the `V7_1` dev seed.
- **Login:** BCrypt, `/auth/login`, `/auth/me`, `/auth/change-password`, `PUT /auth/me`, and a JWT filter backed by
  Spring Security's resource server.
- **Access:** real `CurrentUser` and membership check (A1–A7), and role checks.
- **Endpoints:** §7.5 members, and the rest of §7.6. Invitations create `INVITED` users and memberships but **send no
  email yet**. *(As built: `POST /admin/businesses` takes its first `admin` from 5b on, because the A4 trigger needs
  one; the resend-invitation endpoints move to 5c with the email they send.)*
- **Done when:**
  - Unauthenticated requests return 401, and tests use an authenticated helper.
  - Tests cover the role matrix (user / business admin / system admin × each endpoint group).
  - A4 and A5 hold, including under concurrency.
  - A deactivated user's or membership's existing token is rejected on the next request.
  - A password change invalidates older tokens.

### Phase 5c — Invitations and Password Reset *(v1.1)*
- **Schema:** V8 (§6.4).
- **Email:** `spring-boot-starter-mail` and a Mailpit service in `docker-compose.yml` (SMTP 1025, web UI 8025).
  Configuration: `LEDGER_MAIL_HOST`, `LEDGER_MAIL_PORT`, `LEDGER_MAIL_FROM`, `LEDGER_APP_BASE_URL`.
- **Flows:** activation and notification emails for invitations; `/auth/activate`; `/auth/forgot-password`;
  `/auth/reset-password`; resend-invitation endpoints; bootstrap system admin (`LEDGER_BOOTSTRAP_ADMIN_EMAIL`,
  optional `LEDGER_BOOTSTRAP_ADMIN_NAME`).
- **Done when:**
  - Invite → email (captured by a fake sender in tests, visible in Mailpit locally) → activate → log in works.
  - Forgot → reset → log in works.
  - Expired, used and superseded tokens are rejected.
  - The forgot-password response is identical for known and unknown emails.
  - Bootstrap creates exactly one system admin and does nothing on later restarts.
- *As built:*
  - Emails go out only after the transaction commits, and on a background thread, so a rolled-back change never sends
    a link and SMTP latency doesn't reveal through timing whether `forgot-password` found an account.
  - A failed send is logged (without the link) and can be retried with resend or forgot-password.
  - The mail health indicator is off, so an SMTP outage doesn't mark the application DOWN.
  - An activation or reset request whose password breaks the rules (422) does not use up the link.

### Phase 6 — Front End
- Vite + React + TS + Tailwind scaffold; API client; all pages in §8.1.
- Add the front end and back end to `docker-compose.yml`, so `docker compose up` runs everything.
- **Done when:** the full flow works in the browser and Vitest tests pass.
- *As built:*
  - Versions: React 19, Vite 8, TypeScript 7, Tailwind 4, React Router 8, TanStack Query 5, React Hook Form 7, Zod 4.
  - Supporting packages: `@tailwindcss/vite`, `@hookform/resolvers`, `jsdom`, `@testing-library/user-event` and
    `@testing-library/jest-dom`. Lint uses oxlint, which came with the Vite template.
  - Compose runs the back end on host port 8081 (so `./mvnw spring-boot:run` can keep 8080) and the web app on 3000,
    with the `dev` profile by default. Local development starts only `postgres mailpit`.

### Phase 7 — CI and End-to-End
- GitHub Actions: on push and PR, run back-end tests (with Testcontainers), front-end lint and type-check and tests, and build both Docker images.
- Playwright E2E test (§9).
- Status badge in the README.
- **Done when:** CI is green on `main`.
- *As built:*
  - One workflow, `.github/workflows/ci.yml`, on every push and pull request; a newer push cancels the older run.
    Jobs `backend` (`./mvnw -B verify`, uploads the JaCoCo report) and `frontend` (lint, type check, Vitest, build)
    run in parallel; `e2e` runs after both pass. It builds both images with `docker compose up --build --wait` (`dev`
    profile, a fixed CI-only JWT secret), runs Playwright, and uploads the report and traces and, on failure, the
    Compose logs.
  - `e2e/` is its own npm project. Two specs cover the two §9 flows. Because the Compose database is shared and
    nothing can be deleted, tests name what they create uniquely and assert only on those rows. "Balances return to
    prior values" is checked on the test's own accounts (they leave the trial balance), not on business-wide totals,
    which other runs can change.
  - The onboarding spec also checks that an activation link can't be used twice.
  - Dependabot (`.github/dependabot.yml`): weekly, minor and patch updates grouped per ecosystem.
  - Front-end lint runs only in CI and Docker (see CLAUDE.md); at the start of Phase 7 it reported 12 warnings and
    no errors.
    *(After Phase 9: the three warnings that pointed at real code were fixed, `react/only-export-components`
    (hot reload only) was turned off, and lint now runs with `--deny-warnings`, so it stays at zero.)*

### Phase 8 — Deploy to AWS
- *As built (2026-12-18), after Phases 9 and 10. Details and commands in `infra/README.md`.*
  - *One `t4g.small` EC2 instance (ARM, 2 GB + 2 GB swap) in `us-east-2`, on an AWS Free plan account, running
    `deploy/docker-compose.prod.yml`: Postgres, back end (1 GB memory cap), front end, and Caddy, the only service
    with published ports (80/443). HTTPS certificates come from Let's Encrypt through Caddy. No SSH: shell access
    and deploys go through SSM. An Elastic IP gives the server a fixed address; the site is `ledger.wentzware.com` (domain at Cloudflare, DNS
    records added by hand; the first address, `ledger.<ip>.sslip.io`, redirects to it; the bare domain is a separate site on
    Cloudflare Pages).*
  - *Terraform in `infra/`: `bootstrap/` (S3 state bucket, GitHub OIDC provider and deploy role; local state) and
    `main/` (network, instance, instance role, SSM parameters, SES, snapshots; state in S3 with S3 locking).*
  - *The public site is a demo: the `dev` profile with every seed login (§6.3), including the system admin. Because
    anyone can change that data, a systemd timer resets the database every day at 09:00 UTC (the seed reloads);
    Caddy's certificate volume is never removed.*
  - *Secrets (JWT key, database password, SES SMTP credentials) are generated by Terraform and stored in SSM
    Parameter Store under `/ledger/`; `deploy/ledger-up.sh` writes them into a root-only `.env` on the server.*
  - *Email: SES in the sandbox. Mail comes from `noreply@wentzware.com` (domain verified with DKIM) and can only go
    to verified addresses. Spring's mail sender
    speaks SMTP, so it uses SMTP credentials from an IAM user that can only send as that identity. New settings
    `LEDGER_MAIL_AUTH` and `LEDGER_MAIL_STARTTLS` (default off) turn on what SES needs.*
  - *Backups: Data Lifecycle Manager snapshots the volume daily at 08:00 UTC and keeps 7.*
  - *CI: on `main`, after the end-to-end tests, ARM images are built on GitHub's ARM runners and pushed to GHCR
    (public packages, tagged with the commit), then the deploy job assumes the OIDC role and runs `ledger-up.sh` over
    SSM and checks a demo login on the public URL. The repository uses GitHub's immutable OIDC subject
    (`repo:<owner>@<id>/<repo>@<id>:...`), so the role's trust policy matches on that, not on `owner/repo`.*
  - *Differences from the list below: the Free plan account has no console IAM users (people sign in as project
    owner or team members), so there is no IAM admin user; the CLI uses short-lived `aws login` credentials.*
- Before starting: create an AWS account, enable MFA on the root user, create an IAM admin user, and **set a billing budget alert** (for example, $10/month).
- Pick a simple, low-cost target: the front end on S3 + CloudFront, and the back end on App Runner or ECS Fargate (or a single small EC2 instance running Docker Compose for the cheapest option), with RDS PostgreSQL or Postgres on the same instance.
- Infrastructure as code with Terraform (preferred) or AWS CDK.
- GitHub Actions deploys from `main` using OIDC (no long-lived AWS keys in GitHub secrets).
- Decide the specific services at the start of this phase, after checking current AWS free-tier terms.
- Email through Amazon SES (or another SMTP provider), with a verified sending domain. The JWT signing secret and SMTP
  credentials come from AWS Secrets Manager or SSM Parameter Store.
- **Done when:** a public URL serves the app with demo data, and pushes to `main` deploy automatically.

### Phase 9 — Year End *(v1.2)*
- **Schema:** V9 and the `V9_1` dev seed (§6.5), including the R11 change to the numbering function and the
  Retained Earnings triggers.
- **Back end:**
  - A pure `FiscalYear.startOf(date, endMonth)` in `report`.
  - Settings endpoints (§7.5) in `business`, business admin only for `PUT`.
  - R11 check in `JournalService` for postings and reversals; error mappings for both new constraints.
  - Account updates refuse to change the type of the Retained Earnings account (422 `retained-earnings-not-equity`).
  - Balance sheet and trial balance split equity at `fyStart(asOf)` (§5.5, §7.4).
- **Front end:** settings page, balance sheet lines, income statement default range, lock-date rule in the journal
  form and reverse dialog (§8); `types.ts` updated for the changed and new DTOs.
- **Done when:**
  - Over two or more fiscal years, the balance sheet and trial balance still balance; prior years' income appears in
    Retained Earnings and only the current year's in Current year net income. Covered for a December and a
    non-December year end, with and without a Retained Earnings account, and with direct postings to that account.
  - R11 rejects postings and reversals dated on or before the lock date in the service (422 `period-locked`) and in
    the trigger, also for the table owner (`TestBusinesses.asOwner`); a later-dated reversal of a locked entry works.
  - The R11 concurrency test passes (§9).
  - Moving the lock date back reopens the period and records who and when.
  - Each settings validation rule is tested, and a user who is not a business admin gets 403 on `PUT`.
  - Existing report tests are updated for the new meaning of `currentNetIncome`.
  - Coverage stays at 80% or more in `journal`, `report` and `business`.
- *As built:*
  - Built before Phase 8, by decision. V9 kept its number.
  - `FiscalYear` (`startOf`, `containing`) lives in `common`, not `report`: the settings endpoint in `business` uses it
    too, and `report` already depends on `business`. The front end mirrors it in `lib/dates.ts`
    (`fiscalYearStart`), with tests on both sides for the same examples.
  - Settings: `business.SettingsService` and `SettingsController`; the role check is in the controller, as for
    members. `PUT` locks the business row first, so it waits for postings in progress (they lock the same row) and
    concurrent setting changes apply in turn. An unknown account, or another business's, is 422 `unknown-account`,
    as in the journal. Clearing the lock date counts as a change and is recorded. The `Business` entity uses
    `@DynamicUpdate`, so a system admin's rename and an admin's settings change don't overwrite each other's columns.
  - The journal and reports read the settings through `SettingsService.yearEnd(businessId)`. The R11 check runs after
    the amount and balance checks and before the account lookup. The 422 includes a `lockedThrough` member.
  - Reports: one query (`ReportRepository.totalsSplitAt`) returns the balance-sheet accounts' totals, the revenue and
    expense totals since the fiscal year start, and the prior years' income, so each report reads a single snapshot.
    The computed "Retained earnings" row (no account set) goes after the balance-sheet accounts on the trial balance.
    A Retained Earnings account with no postings yet still shows prior years' income, in code order. Line names:
    "Retained earnings" and "Current year net income" (v1.1: "Current net income").
  - The R11 concurrency test (`PeriodLockTests`) holds an uncommitted lock-date change on the business row, starts a
    posting through the API, waits until PostgreSQL shows it blocked on that row, then commits. The posting gets
    422 `period-locked` and no entry number is used up.
  - Front end:
    - a Settings tab (the phone layout now has three rows of tabs);
    - the settings page shows the "changes how every report splits equity" warning only when the month or account
      is changed;
    - the lock-date rule (`lockedDateProblem` in `balance.ts`) applies in the journal form and the reverse dialog;
    - the income statement shows the fiscal year to date when the URL has no `from`; an empty `from` means all time;
      presets: this month, this fiscal year, last fiscal year, all time.
  - The chart of accounts takes its balances from today's trial balance, so revenue and expense accounts show the
    current fiscal year there and the Retained Earnings account includes earlier years' income. The page says so.
    An account's ledger still runs over all its postings.
  - The JaCoCo rule now enforces 80% line coverage on `business` and `auth` as well as `journal` and `report`, as §9
    asks from Phase 5 on.

### Phase 10 — Sign in with Google *(v1.3)*
- **Schema:** V11 (§6.7).
- **Back end (`auth`):**
  - `GoogleProperties` (`ledger.google.*`): client id and secret (both or neither, else startup fails), Google's
    endpoints with defaults.
  - `GoogleIdentityClient` (interface) and `HttpGoogleIdentityClient`: code exchange, ID token checks (§5.4).
  - `AuthService`: Google login, activation, connect, disconnect, `no-password`; `AppUser.reactivate` counts a linked
    Google account. Endpoints in §7.1; `UserResponse` and the admin user list gain the new fields.
  - `docker-compose.yml` and `application.yml` pass `LEDGER_GOOGLE_CLIENT_ID` and `LEDGER_GOOGLE_CLIENT_SECRET`
    (empty by default, so Compose, CI and the end-to-end tests run with Google off).
- **Front end:** a pure, unit-tested module for `state`, `nonce`, PKCE and the Google URL; the callback page; Google
  buttons on login and activation; sign-in methods on My account; a Google badge on the admin user list.
- **Done when:**
  - Integration tests (fake Google client) cover A8–A11: login linked / not linked / deactivated / invited; activation
    with Google, also with a used link; connect with a wrong password or an already-linked Google account; disconnect
    as the last method and the old token rejected afterwards; `no-password`; reactivating a Google-only user; every
    Google endpoint 404 when off; the V11 `CHECK` and `UNIQUE`, also for the table owner.
  - The real client is tested against a local stub of Google's token and key endpoints: a good token, and each of
    wrong `aud`, wrong `iss`, wrong `nonce`, expired, unverified email, bad signature, token endpoint error.
  - Front-end unit tests cover the PKCE challenge (RFC 7636 example), `state` checks and the new pages.
  - Coverage stays at 80% or more in `auth`.
  - The owner signs in with a real Google client on localhost (manual; not possible in CI).
- *As built:* all of the above passed; the owner's real sign-in on localhost worked on 2026-12-14.

### Phase 11 — Usage Statistics *(v1.4)*
- **Schema:** V12 (§6.8).
- **Back end:**
  - `auth`: `AuthService` records `last_login_at` for every successful login (`AppUserRepository.recordLogin`);
    `login` and Google login become read-write transactions. The admin user list gains `lastLoginAt` and its sort.
  - New package `usage`: `UsageRepository` (SQL over `business_activity`, sort properties mapped to fixed SQL),
    `UsageService` (the window from the injected `Clock`), `UsageController` (§7.6).
- **Front end:** a Usage tab under `/admin` (§8.1); the Last login column and sort on the Users tab.
- **Done when:**
  - Integration tests: each login path (password, Google, activation by password and by Google) sets
    `last_login_at`, a failed login doesn't, and the other timestamps don't move; sorting users by last login; the usage
    summary and business list (counts, never-posted rows, sorts, filters, paging, 400 for an unknown sort, 403 for
    non-system-admins); the window counts entries by when they were posted; `ledger_app` still sees no journal rows
    without a business in scope, and only it may call `business_activity`.
  - Front-end tests cover the Usage page and the Users page's new column.
  - The end-to-end onboarding test also checks that the system admin sees the new admin's login and the new business
    on the Users and Usage tabs.
  - Coverage stays at 80% or more in `auth` and `usage`.

### Phase 12 — Starter Chart of Accounts *(v1.5)*
- **Schema:** none. The accounts are ordinary `account` rows.
- **Back end:**
  - `account`: `StarterChart` (the §5.6 list) and a service method that adds it to the business in scope and sets its
    Retained Earnings account, after checking the business has no accounts (409 `accounts-exist`). The check takes
    the business row lock first, so two requests at once can't both add the chart.
  - `AccountController`: `POST .../accounts/starter-chart` (§7.2), business admin only.
  - `business`: `BusinessService.create` takes `starterChart` (§7.6). Row-level security only lets a transaction
    insert accounts for the business it was started with, and onboarding starts with none. So after inserting the
    business, `create` puts the new business in scope for the rest of its own transaction (the same `set_config` call
    `BusinessScopedTransactionManager` makes, on the same connection), then adds the chart. One transaction: if the
    chart fails, no business is created.
- **Front end:** the onboarding checkbox and the empty accounts page (§8.1); `api/types.ts` and `endpoints.ts` gain
  the field and the endpoint.
- **Done when:**
  - Integration tests: onboarding with and without `starterChart` (and with it missing); the 14 accounts, their
    subtypes and the Retained Earnings setting; the endpoint for a business admin (201), a user (403), a business that
    has any account, including an inactive one (409), and another business's id (404); the accounts belong only to
    their own business (raw SQL as `ledger_app` with another business in scope sees none of them); a failure while
    adding the chart during onboarding leaves no business behind; two concurrent requests add the chart once.
  - Front-end tests: the checkbox is ticked by default and its value is sent; the empty accounts page shows the button
    to business admins only, and the list appears after confirming.
  - The end-to-end onboarding test checks that the new business starts with the starter chart.
  - Coverage stays at 80% or more in `business`.

---

## 11. Stretch Goals (after v1)

Pick one or two. Each adds a résumé-relevant skill.

1. ~~**Period close**~~ *(v1.2: moved into the plan as Phase 9, with a computed close and a lock date instead of a
   periods table and closing entries; see §5.5.)*
2. **Bank CSV import and reconciliation:** upload a bank statement, match transactions to ledger lines, flag unmatched items.
3. **Audit event log:** publish domain events (`EntryPosted`, `EntryReversed`, `AccountDeactivated`, and from v1.1 `MemberInvited`, `MemberDeactivated`, `BusinessSuspended`) with Spring events, or Kafka for extra credit; store them in an append-only audit table.
4. **Report export:** PDF and CSV downloads.
5. **Observability:** Micrometer metrics, structured JSON logs, OpenTelemetry tracing.
6. **Read-only role:** a `VIEWER` membership role that can see but not post. *(v1.0 listed `VIEWER` vs `BOOKKEEPER`;
   v1.1's three roles cover the rest.)*
7. **Login hardening:** rate limiting on login and forgot-password, account lockout, MFA.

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
| Shared tables with `business_id` + PostgreSQL row-level security | One schema and one migration path for all businesses. RLS means a query that forgets its business filter returns nothing instead of another business's books |
| Composite foreign keys `(id, business_id)` | The database itself rejects an entry that posts to another business's account |
| Business in the URL, membership checked per request | Explicit and testable; tabs can work in different businesses; deactivation and suspension take effect immediately |
| Per-business counter row for entry numbers | Each business numbers from 1 with no gaps; a sequence can't do per-business numbering and leaves gaps on rollback |
| Email invitation links, no temporary passwords | Passwords are never emailed or chosen by anyone except the user |
| 404 for other businesses' ids | Doesn't reveal which business ids exist |
| Computed year-end close, no closing entries *(v1.2)* | Matches "no stored balances": reports split equity at the fiscal year start on the fly, so income statements for past years stay intact, back-dated postings need no re-closing, and nothing special-cases a "closing" entry kind. QuickBooks and Xero work the same way |
| Google sign-in by code flow + PKCE, finished on the back end *(v1.3)* | No third-party script runs on the origin that holds the session token; the client secret stays on the server; `state`, `nonce` and PKCE stop login CSRF and code or token replay |
| Google accounts linked on purpose, matched by `sub`, never by email *(v1.3)* | A Google account can stay "verified" for an address its owner has lost; linking by invitation link or current password ties it to someone who proved control of the Ledger account |
| Usage counted through one `SECURITY DEFINER` function, not by relaxing row-level security *(v1.4)* | RLS stays the rule for every query the application writes; the one exception is a reviewed function that can only return counts and a timestamp per business |
| Starter chart offered, never imposed, and only on an empty chart *(v1.5)* | Most small businesses want the same dozen accounts to begin with; adding them only while the business has none means it never merges with or duplicates accounts someone already set up |
| Lock date checked inside the entry-numbering trigger *(v1.2)* | The business row lock that serializes numbering also serializes posting against lock changes, so no posting slips into a period locked by an earlier commit |
