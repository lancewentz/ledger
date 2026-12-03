# End-to-end tests

Playwright tests that drive the whole app (nginx + back end + PostgreSQL + Mailpit) in a real browser
(DESIGN.md §9, Phase 7). CI runs them on every push and pull request (`.github/workflows/ci.yml`).

| Spec | Flow |
|---|---|
| `tests/bookkeeping.spec.ts` | Sign in as the demo user → create two accounts → post an entry (Post stays disabled until it balances) → trial balance shows it and balances → reverse it → the accounts leave the trial balance |
| `tests/onboarding.spec.ts` | System admin onboards a business → invitation email read from Mailpit's API → activate → land in the new business → the link can't be used twice → sign in again with the new password |

## Running locally

```bash
# from the repo root: the app with demo data (the `dev` profile is the Compose default)
docker compose up -d --build --wait

cd e2e
npm ci
npx playwright install chromium   # once
npm test                          # or: npx playwright test --ui
npm run report                    # the HTML report of the last run
```

`E2E_BASE_URL` (default `http://localhost:3000`) and `MAILPIT_URL` (default `http://localhost:8025`) point the tests
somewhere else, for example at `npm run dev` on port 5173 with a back end on 8080.

## Writing tests

- The Compose database is shared between runs and nothing can be deleted through the app. Give everything a test
  creates a name or code from `uniqueSuffix()`, and assert only on those rows. `docker compose down -v` wipes the
  leftovers.
- Rely only on the `dev` seed's logins (`support/env.ts`), not on its accounts or entries.
- Find elements by role and label (`getByRole`, `getByLabel`). If a control has no accessible name, add one in the
  front end; use `data-testid` only when there is nothing a user could name, such as a report total.
- No fixed waits: use Playwright's auto-waiting assertions, and `expect.poll` for email (`support/mailpit.ts`), which
  is sent on a background thread after the transaction commits.
- Use fixed past dates and balance-sheet accounts where a test checks report amounts, so results don't depend on
  today's date, time zones or the fiscal year.
