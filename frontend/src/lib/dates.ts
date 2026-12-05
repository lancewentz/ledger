// Dates are ISO "YYYY-MM-DD" strings in the user's local calendar, matching the API (DESIGN.md §7).

function pad(n: number): string {
  return String(n).padStart(2, '0')
}

export function toIsoDate(date: Date): string {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

export function today(): string {
  return toIsoDate(new Date())
}

export function firstOfMonth(date: Date = new Date()): string {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-01`
}

export function firstOfYear(date: Date = new Date()): string {
  return `${date.getFullYear()}-01-01`
}

const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/

export function isIsoDate(value: string): boolean {
  const m = ISO_DATE.exec(value)
  if (!m) return false
  const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]))
  return toIsoDate(d) === value
}

function parts(iso: string): [number, number, number] {
  const m = ISO_DATE.exec(iso)
  if (!m) throw new Error(`Not an ISO date: ${iso}`)
  return [Number(m[1]), Number(m[2]), Number(m[3])]
}

/** `iso` moved by `days` (negative goes back), in calendar days. */
export function addDays(iso: string, days: number): string {
  const [y, m, d] = parts(iso)
  const date = new Date(Date.UTC(y, m - 1, d + days))
  return `${date.getUTCFullYear()}-${pad(date.getUTCMonth() + 1)}-${pad(date.getUTCDate())}`
}

/**
 * The first day of the fiscal year containing `iso`, for a year ending on the last day of `endMonth` (1–12): the
 * first of the month after `endMonth`, in the latest year where that day is on or before `iso` (DESIGN.md §5.5).
 * The back end's `FiscalYear.startOf` is the reference; the two must agree.
 */
export function fiscalYearStart(iso: string, endMonth: number): string {
  const [year, month] = parts(iso)
  const startMonth = (endMonth % 12) + 1
  return `${month >= startMonth ? year : year - 1}-${pad(startMonth)}-01`
}

/**
 * R12: the latest date an entry can have, the last day of the fiscal year after the one containing `todayIso`. Mirrors
 * the back end's `JournalService.latestEntryDate`.
 */
export function latestEntryDate(todayIso: string, endMonth: number): string {
  const start = fiscalYearStart(todayIso, endMonth)
  return addDays(`${Number(start.slice(0, 4)) + 2}${start.slice(4)}`, -1)
}

/** Month names for the fiscal year-end month (index 0 = January). */
export const MONTHS = [
  'January',
  'February',
  'March',
  'April',
  'May',
  'June',
  'July',
  'August',
  'September',
  'October',
  'November',
  'December',
] as const

const dateFormat = new Intl.DateTimeFormat('en-US', { year: 'numeric', month: 'short', day: 'numeric', timeZone: 'UTC' })

/** "2026-11-20" → "Nov 20, 2026". Formats in UTC so the calendar date never shifts with the time zone. */
export function formatDate(iso: string | null | undefined): string {
  if (!iso) return ''
  const m = ISO_DATE.exec(iso)
  if (!m) return iso
  return dateFormat.format(new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]))))
}

const instantFormat = new Intl.DateTimeFormat('en-US', { dateStyle: 'medium', timeStyle: 'short' })

export function formatInstant(iso: string | null | undefined): string {
  if (!iso) return ''
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : instantFormat.format(d)
}
