# CLAUDE.md

Ledger: double-entry bookkeeping app. **[DESIGN.md](DESIGN.md) is the spec. Read §2 (rules for the AI assistant) before
writing code.** Work one phase (§10) at a time and stop at the end of each phase.

## Commands

| Task | Command (run from repo root unless noted) |
|---|---|
| Run everything in Docker | `docker compose up -d --build --wait` → web app http://localhost:3000 (demo data, `dev` profile), API/Swagger on 8081 |
| Start only PostgreSQL + Mailpit (for local dev) | `docker compose up -d --wait postgres mailpit` |
| Stop them | `docker compose stop` (`docker compose down -v` also wipes the data) |
| Read emails the app sent | Mailpit UI http://localhost:8025 (invitation and reset links) |
| Front-end setup | `cd frontend; npm ci` (Node 22+) |
| Run front end | `cd frontend; npm run dev` → http://localhost:5173 (proxies `/api` to `localhost:8080`, or `LEDGER_API_URL`) |
| Front-end tests / type check / lint | `cd frontend; npm test` / `npm run typecheck` / `npm run lint` |
| Run backend | `cd backend; ./mvnw spring-boot:run` → http://localhost:8080/actuator/health |
| Run backend with demo data | `cd backend; ./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"` (logins in DESIGN.md §6.3, e.g. `demo@ledger.local` / `demo1234`, system admin `admin@ledger.local` / `admin1234`) |
| Run backend with a throwaway DB | `cd backend; ./mvnw spring-boot:test-run` (Testcontainers, no Compose needed) |
| End-to-end tests | Start the app (`docker compose up -d --build --wait`), then `cd e2e; npm ci; npx playwright install chromium; npm test` (Chromium runs on this machine). `E2E_BASE_URL` / `MAILPIT_URL` override `localhost:3000` / `localhost:8025` |
| Lint / test the front end here | `npm run lint` and `npm test` are blocked locally (see Stack). Run them in Linux from `frontend/`: `docker run --rm -v "${PWD}:/src:ro" node:24-alpine sh -c "mkdir /w && cd /src && tar cf - --exclude=node_modules --exclude=dist . \| tar xf - -C /w && cd /w && npm ci --silent && npm run lint && npm test"` |
| CI | `.github/workflows/ci.yml` on every push and PR: jobs `backend` (`./mvnw -B verify`), `frontend` (lint, typecheck, test, build), then `e2e` (Compose + Playwright); on `main` only, then `images` (arm64, GHCR) and `deploy` (SSM). Check a run with `gh run list` / `gh run view --log-failed` |
| AWS sign-in | `aws login` (short-lived credentials, region `us-east-2`; re-run when expired). Check with `aws sts get-caller-identity` |
| Infrastructure | `cd infra/main; terraform plan` / `terraform apply` (you apply; see `infra/README.md`). One-time stack: `infra/bootstrap` |
| Live demo | https://ledger.wentzware.com (seed logins, reset daily 09:00 UTC). Shell on the server: `aws ssm start-session --target <instance id>` (`terraform -chdir=infra/main output -raw instance_id`) |
| **Full test/check** (used by `;c`) | `cd backend; ./mvnw -B verify && cd ../frontend && npm run typecheck && docker run --rm -v "${PWD}:/src:ro" node:24-alpine sh -c "mkdir /w && cd /src && tar cf - --exclude=node_modules --exclude=dist . \| tar xf - -C /w && cd /w && npm ci --silent && npm test"` (front-end tests in Docker, see Stack) |
| Coverage report | Produced by `verify` at `backend/target/site/jacoco/index.html`. `verify` fails below 80% line coverage in `journal`, `report`, `business`, `auth` or `usage` (DESIGN.md §9) |

Docker must be running for the tests (Testcontainers) and for Compose.

## Stack (as built)

- Java 21, **Spring Boot 4.2** (DESIGN.md §3 originally said 3.x; changed to 4.x because 3.x is out of OSS support).
  Spring Boot 4 splits starters per technology (`spring-boot-starter-webmvc`, `spring-boot-starter-flyway`, and a
  matching `-test` starter for each), and test auto-config packages moved (e.g.
  `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`).
- PostgreSQL 17 (`postgres:17-alpine`), the same image in `docker-compose.yml` and `TestcontainersConfiguration`. Keep
  them in sync.
- Maven via wrapper only (`./mvnw`); no global Maven install is assumed.
- Front end (`frontend/`, Phase 6): Vite 8, React 19, TypeScript 7 (strict, `noUncheckedIndexedAccess`), Tailwind 4
  (`@tailwindcss/vite`), TanStack Query 5, React Router 8 (`createBrowserRouter`, components only, no loaders), React
  Hook Form 7 + Zod 4 (`@hookform/resolvers`), decimal.js; Vitest 5 + Testing Library + jsdom. Lint is oxlint (from
  the Vite template). On this Windows ARM64 machine, Windows Application Control blocks the native binaries of
  oxlint and rolldown (used by Vitest), so `npm run lint` and `npm test` fail locally; they run in Linux (Docker/CI).
  This is deliberate: don't allow-list the binaries in Windows. `npm run typecheck` still runs locally. Lint runs `oxlint --deny-warnings`, so a warning fails
  CI too. `react/only-export-components` is off in `.oxlintrc.json`: it only affects hot reload in `npm run dev`, and
  files like `ui.tsx` deliberately export helpers next to components.
- End-to-end (`e2e/`, Phase 7): Playwright (`@playwright/test`, Chromium only) with its own `package.json` and lock
  file, TypeScript checked with `npm run typecheck` (imports use `.ts` extensions). CI uses Node 24 (as in
  `frontend/Dockerfile`). Dependabot (`.github/dependabot.yml`) opens weekly grouped updates for Actions, Maven, npm
  (`frontend`, `e2e`) and the Dockerfiles' base images. Major updates of the `eclipse-temurin` and `node`
  images are ignored: the images stay on Java 21 and Node 24 (LTS) until an upgrade is done on purpose.
- **Deployment (Phase 8, `infra/`, `deploy/`, `infra/README.md`).**
  - The server runs `deploy/docker-compose.prod.yml` (saved as `/opt/ledger/docker-compose.yml`), images
    `ghcr.io/lancewentz/ledger-{backend,frontend}:<commit sha>` built for `linux/arm64`. A new back-end setting needs
    an entry there (and an SSM parameter in `infra/main/secrets.tf` plus a line in `deploy/ledger-up.sh` if it
    differs per environment), not just in `docker-compose.yml`.
  - Settings come from SSM parameters `/ledger/*`; never put a secret in the repo, a workflow or a repository
    variable. The deploy job reads repository variables `AWS_DEPLOY_ROLE_ARN`, `LEDGER_INSTANCE_ID`, `LEDGER_URL`.
  - Google sign-in is off on the live site on purpose (owner's decision, 2026-12-22): no seed login is linked
    and the nightly reset drops links, so the button would only turn visitors away. Production has no
    `LEDGER_GOOGLE_*` settings; the README says so.
  - The live site is the `dev` seed and is wiped daily (`ledger-reset.timer`). Never remove the `caddy-data`
    volume (certificate rate limits). Terraform ignores AMI updates so the instance (and its data) isn't replaced.
  - Domain `wentzware.com` is registered at Cloudflare, and its DNS records are added there by hand (no Terraform
    for Cloudflare): the A record for `ledger`, the SES DKIM CNAMEs, DMARC. Caddy serves `ledger.<domain>` and
    redirects the old `ledger.<ip>.sslip.io` address to it. The bare domain is the separate `wentzware` site
    (Cloudflare Pages, repo `../wentzware`), which redirects `/ledger` to the app.
  - The GitHub OIDC trust policy matches the repository's immutable subject (`repo:lancewentz@<id>/ledger@<id>`);
    a plain `repo:lancewentz/ledger` subject is refused.
- Docker: `backend/Dockerfile` (Maven build, JRE runtime, tests skipped in the image) and `frontend/Dockerfile`
  (Node build, nginx serving `dist/` and proxying `/api/` to `backend:8080`, see `frontend/nginx.conf`). Compose ports:
  web `LEDGER_WEB_PORT` (3000), API `LEDGER_API_PORT` (8081), plus the DB/Mailpit ports above; `LEDGER_PROFILES`
  (default `dev`).

## Conventions

- Packages by feature under `com.lance.ledger` (`account`, `journal`, `report`, `business`, `auth`, `common`).
- Config is `application.yml`. DB connection comes from `LEDGER_DB_URL`, `LEDGER_DB_USERNAME` and `LEDGER_DB_PASSWORD`,
  with defaults that match Compose. `LEDGER_DB_PORT` changes the host port Compose publishes. `LEDGER_JWT_SECRET`
  (≥ 32 bytes) signs tokens; unset means a random key per start (logged as a warning). `LEDGER_JWT_EXPIRY` defaults
  to `8h`. Mail: `LEDGER_MAIL_HOST`/`LEDGER_MAIL_PORT` (default Mailpit `localhost:1025`), `LEDGER_MAIL_USERNAME`,
  `LEDGER_MAIL_PASSWORD`, `LEDGER_MAIL_AUTH`/`LEDGER_MAIL_STARTTLS` (default `false`; `true` for SES),
  `LEDGER_MAIL_FROM`, `LEDGER_APP_BASE_URL` (front end; links in emails point there,
  default `http://localhost:5173`). `LEDGER_BOOTSTRAP_ADMIN_EMAIL` (+ optional `LEDGER_BOOTSTRAP_ADMIN_NAME`) invites
  the first system admin at startup when none exists. `LEDGER_GOOGLE_CLIENT_ID` + `LEDGER_GOOGLE_CLIENT_SECRET`
  turn on Google sign-in (both or neither; startup fails on one alone); Compose passes them from a git-ignored `.env`.
- Hibernate `ddl-auto: validate`: the schema comes only from Flyway migrations in
  `backend/src/main/resources/db/migration`. Never edit a committed migration.
- Seed data lives in `db/seed` (V5, V6_1, V7_1, V9_1, V9_2, V10_1) and loads only under the `dev` profile
  (`application-dev.yml` adds that Flyway location). The next schema migration is V13; never reuse V5. A dev seed that depends on schema
  migration `V<n>` is named `V<n>_1__...` in `db/seed` (a second one `V<n>_2__...`, DESIGN.md §6.3). The seed sets a lock date on Second Company
  only; never lock Demo Company in the seed, because the end-to-end tests post there with past dates.
- DB triggers (V4) raise these SQLSTATEs, for mapping in the service/error layer: unbalanced or < 2 lines → `23514`
  (constraint `journal_entry_balanced` / `journal_entry_min_lines`, checked at **commit**); UPDATE of journal
  rows → `23000`. R2/R3 CHECKs → `23514`; R7 and R10 (cross-business reference) → `23503`; R8 duplicate reversal →
  `23505`; row-level-security violation or any DELETE by the app → `42501`. V7 access rules raise `23514` with
  constraint `business_has_admin` (A4, deferred), `system_has_admin` (A5, deferred) or
  `system_admin_has_no_membership` (A6); `GlobalExceptionHandler` maps those to 409. V9 raises `23514` with
  `journal_entry_period_open` (R11) and `retained_earnings_is_equity`, mapped to 422 `period-locked` and
  `retained-earnings-not-equity`. The handler reads the constraint name from `PSQLException`'s server error (Hibernate
  reports `constraint [null]` for names raised by triggers), so a new trigger constraint needs `USING CONSTRAINT = ...`
  and an entry in the handler.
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
- **Year end (Phase 9, V9, DESIGN.md §5.5).**
  - Settings on `business`: `fiscal_year_end_month`, `retained_earnings_account_id`, `locked_through` (+ changed at/by),
    served by `business.SettingsService` / `GET|PUT .../settings` (PUT is business admin only).
  - `SettingsService.yearEnd(id)` is what the journal and reports read. `common.FiscalYear` does the date math; the
    front end mirrors it in `lib/dates.ts` `fiscalYearStart`, so keep the two in step.
  - The close is computed, never posted: `ReportRepository.totalsSplitAt` gives revenue/expense since the fiscal year
    start plus prior years' income in one query, and `ReportService` folds that into the Retained Earnings row (or a
    computed "Retained earnings" row). `currentNetIncome` is the current fiscal year only. The income statement is
    unchanged (explicit range).
  - Accounts with subtype `DRAWS` close the same way (in that query's `closes` flag): only this year's draws show, and
    earlier ones come off retained earnings. In SQL compare `subtype` null-safely (`IS NOT DISTINCT FROM`); a plain
    `=` makes the flag NULL for ordinary accounts and drops their lines.
  - R11 (no entry dated on or before `locked_through`) is checked in `JournalService` for posts and reversals, and
    again inside the R9 numbering trigger function, which holds the business row lock. Keep it there; a separate
    trigger could fire before the lock.
  - R12 (no entry dated after the end of next fiscal year) is service-only: `JournalService.latestEntryDate`, mirrored
    by `lib/dates.ts` `latestEntryDate`; the front end also warns about any date after today (`futureDateProblem`).
    Tests that need past fiscal years use past dates (e.g. 2020–2024), never far-future ones.
  - The `Business` entity is `@DynamicUpdate`: write only the columns you change.
- **Entry numbers (R9)** come from `business.next_entry_number` via a `BEFORE INSERT` trigger: per business, from 1,
  no gaps; any supplied value is ignored. `journal_line.business_id` must equal its entry's (composite FKs, R10).
- **Auth (Phase 5b).** Spring Security resource server with HS256 JWTs (`auth.SecurityConfig`, `TokenService`).
  `POST /api/v1/auth/login`, health and OpenAPI are public; `/api/v1/admin/**` needs `ROLE_SYSTEM_ADMIN`; everything
  else needs a token. `UserJwtAuthenticationConverter` loads the user on **every request** (must be `ACTIVE`, token
  `cv` claim must equal `credentials_changed_at` millis) — so deactivation and password changes take effect at once.
  Inject `auth.CurrentUser` (or `AuthenticatedUser.current()`); roles in a business come from `business_membership`
  per request (`MembershipRepository.isActiveMember`/`hasActiveRole`), never from the token. 401/403 from the
  security filters are forwarded to `GlobalExceptionHandler` so they are Problem Details too.
- **Last-admin rules.** Demoting/deactivating a business admin goes through `business.LastAdminGuard` (locks the
  business row, then counts other admins); deactivating a system admin locks the remaining system admins
  (`AppUserRepository.lockRemainingSystemAdmins`). Keep that lock-then-count order for any new path that removes an
  admin.
- Emails are stored lower-case (`auth.Emails.normalize`); the DB has `CHECK (email = lower(email))`.
- **Email (Phase 5c).** Never call `JavaMailSender` directly: build an `OutgoingEmail` (texts in `auth.AccountEmails`)
  and queue it with `auth.MailOutbox.sendAfterCommit`, which hands it to the `Mailer` (`SmtpMailer`, background thread,
  logs failures) only after commit. One-time links come from `UserTokenService.issue`/`consume` (hash stored, single
  use, newest-only, INVITE 7 days / RESET 1 hour; any bad link → 422 `invalid-token`). Invitations go through
  `auth.Invitations` (activation link for INVITED users, notification for ACTIVE ones). Never log a link or token.
- **Google sign-in (Phase 10, V11, DESIGN.md §5.4).**
  - Code flow with PKCE finished on the back end: `auth.HttpGoogleIdentityClient` exchanges the code (client secret,
    `RestClient`) and checks the ID token with Nimbus (signature via Google's JWKS, `iss`, `aud`, `exp`, `nonce`,
    `email_verified`). The front end never loads a Google script; `features/auth/google.ts` keeps `state`, `nonce`
    and the verifier in `sessionStorage` (`ledger.google`) and `GoogleCallbackPage` finishes login / activate /
    connect.
  - Users are found by `app_user.google_subject` only, **never by email**. Linking happens only in
    `AuthService.activateWithGoogle` (invitation link) and `connectGoogle` (current password). Connect and disconnect
    check the password before calling Google, so a mistyped password can retry with the same code; disconnect bumps
    `credentials_changed_at`.
  - An ACTIVE user may have no password (`AppUser.hasPassword()`): never call `passwords.matches` on a null hash, and
    `reactivate` counts a Google link. The redirect URI is `GoogleConfig.redirectUri` (`LEDGER_APP_BASE_URL` +
    `/auth/google/callback`), never from a request. Never log a code or Google token.
  - With Google off every Google endpoint is 404 `google-disabled` (`GoogleSignInDisabledException`).
  - Tests: `TestcontainersConfiguration` registers `auth.FakeGoogleIdentityClient` (`codeFor(subject)`,
    `codeForNewAccount()`); the default context has Google **off**, `GoogleSignInApiTests` turns it on with properties
    (its own context). `HttpGoogleIdentityClientTests` runs the real client against a JDK `HttpServer` stub with its
    own RSA key. Front-end tests stub `googleRedirect.go`. A real Google sign-in can't run in CI or e2e.
- **Usage statistics (Phase 11, V12, DESIGN.md §6.8).**
  - `app_user.last_login_at` is written only by `AppUserRepository.recordLogin`, called from `AuthService.loggedIn`,
    which every login path ends in (the entity maps it read-only). A new login path must go through `loggedIn`.
    `login`/`loginWithGoogle` are read-write `@Transactional` for that.
  - System-admin code has no business in scope, so RLS hides all journal rows from it. Cross-business counts go only
    through the `SECURITY DEFINER` function `business_activity(since)` (counts and a timestamp per business). Never
    widen RLS or add another definer function that returns row data.
  - `usage.UsageRepository` maps each `?sort=` property to fixed SQL (`SORT_COLUMNS`); never splice the request's
    property into SQL. "Never" (null) counts as the oldest in both last-login and last-posted sorts. User counts leave
    out system admins. The 30-day window comes from the injected `Clock`.
- Tests never send real email: `TestcontainersConfiguration` registers `auth.RecordingMailer` as the primary
  `Mailer`. Find a test's mail with `mailer.lastTo(email)` and its link with `RecordingMailer.tokenIn(mail)`. A test
  that needs startup properties (like `BootstrapAdminTests`) gets its own context and therefore its own database.
- Tests: each test creates its own business (`business.TestBusinesses.create(jdbc)`, `path(id)`) **with its own
  business admin** (`adminOf(jdbc, id)`; a business can't exist without one), so lists, totals and entry numbers start
  empty. API tests build `mvc = auth.TestAuth.mvcAs(context, userId)` (real token on every request through the real
  filter chain); `TestAuth.anonymousMvc`, `bearer(token)` for one-off requests as someone else, `createUser(jdbc,
  prefix, systemAdmin)` (password `TestAuth.PASSWORD`). Code that calls services directly needs
  `TestAuth.authenticate(userId, sysAdmin)` + `clear()`; a MockMvc request clears it when it finishes, so do direct
  calls first. System admins are global: a test about "the last system admin" must deactivate the others itself. Raw SQL on accounting tables needs `TestBusinesses.enter(id)` (pair with `exit()` in
  `@AfterEach`) **and** a transaction (`tx.execute(...)`), and must set `business_id` columns. Raw JDBC connections
  from the pool must run `set_config('app.business_id', ?, true)` themselves. To check what is really stored, or to
  show a trigger holds even for the owner, use `TestBusinesses.asOwner(jdbcConnectionDetails, ...)`. Code outside a
  request can use `BusinessContext.callAs(id, ...)`.
- Integration tests `@Import(TestcontainersConfiguration.class)` to get a real PostgreSQL.
- **Starter chart (Phase 12, DESIGN.md §5.6).** The list is `account.StarterChart` (the dev seed's 14 accounts with
  subtypes); the front end's confirmation (`AccountsPage.tsx` `STARTER_CHART`) mirrors it, so keep the two in step.
  `StarterChartService.addTo` locks the business row, refuses any business that has an account (409
  `accounts-exist`, inactive ones count), inserts the accounts and sets the Retained Earnings account. Onboarding
  (`BusinessService.create`, `starterChart: true`) runs it in the same transaction after `scopeTransactionTo` sets
  `app.business_id` itself, because that transaction began with no business in scope; any other new path that writes
  accounting rows for a business created in the same transaction must do the same.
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
  Optional `subtype` (`account.AccountSubtype`, V10): `CASH` (ASSET only) is what the dashboard sums as cash, `DRAWS`
  (EQUITY only) closes at year end. Never find an account's role by its name.
- OpenAPI: springdoc 3.x (`/v3/api-docs`, `/swagger-ui.html`).
- **Front end (Phase 6).**
  - All HTTP goes through `src/api/client.ts` (`request`, `ApiError` with the Problem Details body and `slug`); one
    function per endpoint in `src/api/endpoints.ts`; DTO types in `src/api/types.ts` (hand-written to match the Java
    records; keep them in sync when a DTO changes).
  - Money: strings from the API, `decimal.js` for any math (`src/lib/money.ts`: `parseAmount` rejects more than two
    decimals, `formatMoney` adds separators and `(…)` with `parens`). Never `Number()`/`parseFloat` an amount.
  - Business pages live under `/b/:businessId` (`BusinessLayout` resolves it from `/auth/me` businesses and provides
    `useBusiness()`); never put a business id in a request body. Query keys start with `businessKey(id, ...)`
    (`['b', id, ...]`) so `invalidateQueries({ queryKey: businessKey(id) })` refreshes a business after a change.
  - Session: token in memory (`client.ts`), mirrored to `sessionStorage` for reloads (`features/auth/session.ts`),
    checked with `/auth/me` on load. Any 401 with the current token signs out. A `business-suspended` error anywhere
    re-reads `/auth/me` (`queryClient.ts` → `api/events.ts`) so the suspended page shows.
  - The journal form's rules live in `features/journal/balance.ts` (pure, unit-tested); the form only renders them.
    That includes the lock-date rule `lockedDateProblem`, also used by the reverse dialog, and `lineEffect`, the
    "▲ Increases / ▼ Decreases <account> by <amount>" hint under each line (debit increases ASSET, EXPENSE and
    `DRAWS` accounts).
  - Look (`components/ui.tsx`): every action button is filled teal (`Button`/`ButtonLink`; `primary` and `secondary`
    are the same), `danger` (red) only for risky actions, `ghost` for text-like ones ("+ Add line"). Tables use
    `Table` and the `th`/`thRight` classes, whose header cells stick to the top of the window; a table with its own
    wrapper uses `tableScroll` + `stickyTh`. Never put a table inside another scrolling or `overflow-hidden`
    container on md+ screens: sticky headers stop working. Section tabs (a business's pages, `AdminLayout` for
    `/admin`) use `components/Tabs.tsx` (`TabBar` + `Tab`); the header holds only the logo, business switcher and
    user links.
  - Year-end settings come from `features/settings/useSettings(businessId)` (key `businessKey(id, 'settings')`). The
    income statement treats a missing `from` as the fiscal year to date and an empty `from` as all time.
  - Tests: unit tests next to the code (`*.test.ts(x)`); app-level tests use `src/test/appHarness.tsx` (`mockApi`
    keyed by `"METHOD /path"`, `renderApp(path)`, `storeSession()`).
- **End-to-end tests (Phase 7).** They run against the Compose app with the `dev` seed and a database shared between
  runs, where nothing can be deleted. So: name everything a test creates with `uniqueSuffix()` and assert only on those
  rows (never on business-wide totals, since other runs post too); use only the seed's logins; select by role/label
  (add an accessible name to the front end rather than a `data-testid` where possible); no fixed waits, and poll
  Mailpit for email (`support/mailpit.ts`). Report amounts use fixed past dates and balance-sheet accounts, so they
  don't depend on today, time zones or the fiscal year (Phase 9). A UI text or label change can break these tests:
  search `e2e/` when renaming one.
- Conventional commits (`feat:`, `fix:`, `test:`, `docs:`, `chore:`, `refactor:`).

## Progress

- [x] Phase 0: project setup
- [x] Phase 1: database schema
- [x] Phase 2: accounts API
- [x] Phase 3: journal entries API
- [x] Phase 4: ledger and reports API
- [x] Phase 5a: businesses and isolation (DESIGN.md v1.1: §5.4, §6.4)
- [x] Phase 5b: authentication and roles
- [x] Phase 5c: invitations and password reset (mail)
- [x] Phase 6: front end
- [x] Phase 7: CI and end-to-end (done when CI is green on `main`)
- [x] Phase 9: year end (DESIGN.md v1.2: §5.5, §6.5), built before Phase 8
- [x] Phase 10: sign in with Google (DESIGN.md v1.3: §5.4, §6.7). Real sign-in checked by the owner on localhost
  (2026-12-14) with a Google client in "Testing" mode
- [x] Phase 8: deploy to AWS (DESIGN.md §10 as built: one EC2 instance, Compose + Caddy, Terraform, SES sandbox,
  deploys from CI over OIDC + SSM). Live since 2026-12-18
- [x] Phase 11: usage statistics for system admins (DESIGN.md v1.4: §6.8, §7.6). Last login per user, business
  activity, Usage tab under `/admin`
- [x] Phase 12: starter chart of accounts (DESIGN.md v1.5: §5.6, §7.2, §7.6). Onboarding checkbox + "Add standard
  accounts" on an empty accounts page
