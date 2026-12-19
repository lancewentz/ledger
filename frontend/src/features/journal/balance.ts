// Balancing logic for the journal entry form (DESIGN.md §8.2), kept free of React so it can be unit-tested. All math
// is decimal.js on strings.

import type { AccountSummary, JournalLineRequest } from '../../api/types'
import { formatDate, isIsoDate, latestEntryDate } from '../../lib/dates'
import { Decimal, parseAmount, toMoneyString, ZERO } from '../../lib/money'

export interface LineInput {
  accountId: string
  debit: string
  credit: string
  memo: string
}

export const blankLine = (): LineInput => ({ accountId: '', debit: '', credit: '', memo: '' })

export type LineState = 'blank' | 'valid' | 'invalid'

export interface LineCheck {
  state: LineState
  /** Parsed amounts; null when the text isn't a valid amount. Blank is zero. */
  debit: Decimal | null
  credit: Decimal | null
  /** Why the line can't be posted, for showing next to it. */
  problem?: string
}

/** A line nobody has touched is ignored; otherwise it needs an account and exactly one positive amount (R2, R3). */
export function checkLine(line: LineInput): LineCheck {
  const debit = parseAmount(line.debit)
  const credit = parseAmount(line.credit)
  const touched =
    line.accountId !== '' || line.debit.trim() !== '' || line.credit.trim() !== '' || line.memo.trim() !== ''
  if (!touched) return { state: 'blank', debit, credit }

  let problem: string | undefined
  if (debit === null || credit === null) problem = 'Amounts need digits and at most two decimals.'
  else if (debit.isZero() && credit.isZero()) problem = 'Enter a debit or a credit.'
  else if (debit.greaterThan(0) && credit.greaterThan(0)) problem = 'A line is either a debit or a credit, not both.'
  else if (line.accountId === '') problem = 'Choose an account.'
  return { state: problem ? 'invalid' : 'valid', debit, credit, problem }
}

export interface LineEffect {
  direction: 'increase' | 'decrease'
  amount: Decimal
}

/**
 * What a line does to its account, for the plain-language hint under it ("Increases Cash by 1,500.00"). Follows the
 * normal balances in DESIGN.md §5.1: a debit increases assets and expenses, a credit increases liabilities, equity and
 * revenue. Draws (EQUITY, subtype DRAWS) are the exception: a debit increases them, as owners think of drawing money.
 * Undefined unless the line is valid and its account is known.
 */
export function lineEffect(account: AccountSummary | undefined, line: LineInput): LineEffect | undefined {
  const check = checkLine(line)
  if (!account || check.state !== 'valid' || !check.debit || !check.credit) return undefined
  const isDebit = check.debit.greaterThan(0)
  const debitIncreases = account.type === 'ASSET' || account.type === 'EXPENSE' || account.subtype === 'DRAWS'
  return {
    direction: isDebit === debitIncreases ? 'increase' : 'decrease',
    amount: isDebit ? check.debit : check.credit,
  }
}

export interface EntryTotals {
  debits: Decimal
  credits: Decimal
  /** debits − credits; zero when balanced. */
  difference: Decimal
  validLines: number
  invalidLines: number
  balanced: boolean
  /** The Post button's rule: balanced, at least two valid lines, no half-filled ones, and not all zero. */
  canPost: boolean
}

export function entryTotals(lines: readonly LineInput[]): EntryTotals {
  let debits = ZERO
  let credits = ZERO
  let validLines = 0
  let invalidLines = 0
  for (const line of lines) {
    const check = checkLine(line)
    if (check.debit) debits = debits.plus(check.debit)
    if (check.credit) credits = credits.plus(check.credit)
    if (check.state === 'valid') validLines++
    if (check.state === 'invalid') invalidLines++
  }
  const difference = debits.minus(credits)
  const balanced = difference.isZero()
  return {
    debits,
    credits,
    difference,
    validLines,
    invalidLines,
    balanced,
    canPost: balanced && validLines >= 2 && invalidLines === 0 && debits.greaterThan(0),
  }
}

/** The lines to send: blank rows dropped, amounts as two-decimal strings. Only call when canPost is true. */
export function toRequestLines(lines: readonly LineInput[]): JournalLineRequest[] {
  return lines
    .map((line) => ({ line, check: checkLine(line) }))
    .filter(({ check }) => check.state === 'valid')
    .map(({ line, check }) => ({
      accountId: Number(line.accountId),
      debit: toMoneyString(check.debit ?? ZERO),
      credit: toMoneyString(check.credit ?? ZERO),
      memo: line.memo.trim() === '' ? null : line.memo.trim(),
    }))
}

/**
 * R11: why an entry (or reversal) can't be dated `entryDate`, or undefined when it can. Entries dated on or before the
 * business's lock date are rejected; ISO dates compare correctly as strings. The server checks this too.
 */
export function lockedDateProblem(entryDate: string, lockedThrough: string | null | undefined): string | undefined {
  if (!lockedThrough || !isIsoDate(entryDate) || entryDate > lockedThrough) return undefined
  return `The books are locked through ${formatDate(lockedThrough)}. Use a later date.`
}

/**
 * Dates after today. After the end of next fiscal year (R12, `endMonth` known) it is an error the server would reject
 * too; otherwise a future date is allowed but gets a warning, since it is usually a typo.
 */
export function futureDateProblem(
  entryDate: string,
  todayIso: string,
  endMonth: number | undefined,
): { error: string } | { warning: string } | undefined {
  if (!isIsoDate(entryDate) || entryDate <= todayIso) return undefined
  if (endMonth !== undefined) {
    const latest = latestEntryDate(todayIso, endMonth)
    if (entryDate > latest) {
      return { error: `Entries can be dated up to ${formatDate(latest)}, the end of next fiscal year. Check the year.` }
    }
  }
  return { warning: `This date is in the future (${formatDate(entryDate)}). Check that it is right.` }
}
