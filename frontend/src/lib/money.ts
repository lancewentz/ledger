// Money on the front end (DESIGN.md §2 rule 2): amounts travel as strings and all arithmetic uses decimal.js, never
// JavaScript number math.

import Decimal from 'decimal.js'

export { Decimal }

export const ZERO = new Decimal(0)

/** Plain amount as typed by a user: digits, optional thousands commas, at most two decimals, no sign. */
const AMOUNT_PATTERN = /^(\d{1,3}(,\d{3})+|\d+)(\.\d{0,2})?$|^\.\d{1,2}$/

/** Largest amount the back end accepts (`NUMERIC` with `x < 1e17`). */
const MAX_AMOUNT = new Decimal('1e17')

/**
 * Parses a typed amount. Blank is zero. Returns null for anything that isn't a plain non-negative amount with at most
 * two decimals: the back end rejects more decimals rather than rounding, so the form does the same.
 */
export function parseAmount(input: string | null | undefined): Decimal | null {
  const text = (input ?? '').trim()
  if (text === '') return ZERO
  if (!AMOUNT_PATTERN.test(text)) return null
  const value = new Decimal(text.replaceAll(',', ''))
  return value.lessThan(MAX_AMOUNT) ? value : null
}

/** The API's money string: always two decimals, e.g. "1500.00". */
export function toMoneyString(value: Decimal): string {
  return value.toFixed(2)
}

function toDecimal(value: Decimal | string | null | undefined): Decimal {
  if (value === null || value === undefined || value === '') return ZERO
  return value instanceof Decimal ? value : new Decimal(value)
}

/**
 * Display format (DESIGN.md §8.3): two decimals and thousands separators. Negative amounts get a minus sign, or
 * parentheses when `parens` is set (reports).
 */
export function formatMoney(value: Decimal | string | null | undefined, options: { parens?: boolean } = {}): string {
  const amount = toDecimal(value)
  const fixed = amount.abs().toFixed(2)
  const [whole = '0', cents = '00'] = fixed.split('.')
  const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  const text = `${grouped}.${cents}`
  if (!amount.isNegative() || amount.isZero()) return text
  return options.parens ? `(${text})` : `-${text}`
}

export function isNegative(value: Decimal | string | null | undefined): boolean {
  const amount = toDecimal(value)
  return amount.isNegative() && !amount.isZero()
}

export function sum(values: Iterable<Decimal | string | null | undefined>): Decimal {
  let total = ZERO
  for (const v of values) total = total.plus(toDecimal(v))
  return total
}
