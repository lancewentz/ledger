// Where the app and Mailpit run, and the demo logins the `dev` profile seeds (DESIGN.md §6.3).

export const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost:3000'
export const MAILPIT_URL = process.env.MAILPIT_URL ?? 'http://localhost:8025'

export const DEMO = { email: 'demo@ledger.local', password: 'demo1234', business: 'Demo Company' }
export const SYSTEM_ADMIN = { email: 'admin@ledger.local', password: 'admin1234' }

/**
 * A suffix that makes this run's account codes, names and emails unique. The Compose database is shared between
 * runs, and nothing can be deleted through the app, so tests only ever assert on rows they created themselves.
 */
export function uniqueSuffix(): string {
  return (Date.now().toString(36) + Math.random().toString(36).slice(2, 6)).toUpperCase()
}
