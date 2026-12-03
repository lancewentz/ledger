# Ledger front end

React + TypeScript (strict) + Vite, Tailwind CSS, TanStack Query, React Router, React Hook Form + Zod, decimal.js.
See [DESIGN.md](../DESIGN.md) §8 for the pages and conventions.

| Task | Command (from `frontend/`) |
|---|---|
| Install | `npm ci` |
| Dev server (proxies `/api` to `http://localhost:8080`, or `LEDGER_API_URL`) | `npm run dev` → http://localhost:5173 |
| Tests (Vitest + React Testing Library) | `npm test` |
| Type check / lint | `npm run typecheck` / `npm run lint` |
| Production build | `npm run build` (output in `dist/`) |

Layout:

- `src/api/`: the one typed API client (`client.ts`), DTO types (`types.ts`) and endpoint functions (`endpoints.ts`).
- `src/features/<feature>/`: pages and their pieces (auth, accounts, journal, reports, members, admin, dashboard).
- `src/components/`: shared UI (buttons, fields, tables, dialogs, amounts, errors).
- `src/lib/`: money (`decimal.js`, never JS number math) and dates.
