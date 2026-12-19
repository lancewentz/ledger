import { describe, expect, it } from 'vitest'

import type { AccountSummary } from '../../api/types'
import {
  blankLine,
  checkLine,
  entryTotals,
  futureDateProblem,
  lineEffect,
  lockedDateProblem,
  toRequestLines,
  type LineInput,
} from './balance'

const line = (accountId: string, debit = '', credit = '', memo = ''): LineInput => ({ accountId, debit, credit, memo })

const acct = (type: AccountSummary['type'], subtype: AccountSummary['subtype'] = null): AccountSummary => ({
  id: 1,
  code: '1000',
  name: 'Account',
  type,
  subtype,
  parentId: null,
  description: null,
  active: true,
})

describe('lineEffect', () => {
  const effect = (account: AccountSummary | undefined, l: LineInput) => {
    const e = lineEffect(account, l)
    return e && { direction: e.direction, amount: e.amount.toFixed(2) }
  }

  it.each([
    ['ASSET', 'increase', 'decrease'],
    ['EXPENSE', 'increase', 'decrease'],
    ['LIABILITY', 'decrease', 'increase'],
    ['EQUITY', 'decrease', 'increase'],
    ['REVENUE', 'decrease', 'increase'],
  ] as const)('%s: a debit %ss it, a credit %ss it', (type, debit, credit) => {
    expect(effect(acct(type), line('1', '1500'))).toEqual({ direction: debit, amount: '1500.00' })
    expect(effect(acct(type), line('1', '', '12.5'))).toEqual({ direction: credit, amount: '12.50' })
  })

  it('treats draws as increasing with a debit', () => {
    expect(effect(acct('EQUITY', 'DRAWS'), line('1', '500'))).toEqual({ direction: 'increase', amount: '500.00' })
    expect(effect(acct('EQUITY', 'DRAWS'), line('1', '', '500'))).toEqual({ direction: 'decrease', amount: '500.00' })
    expect(effect(acct('ASSET', 'CASH'), line('1', '', '500'))).toEqual({ direction: 'decrease', amount: '500.00' })
  })

  it('says nothing until the line is valid and its account known', () => {
    expect(lineEffect(acct('ASSET'), blankLine())).toBeUndefined()
    expect(lineEffect(undefined, line('1', '100'))).toBeUndefined()
    expect(lineEffect(acct('ASSET'), line('1'))).toBeUndefined()
    expect(lineEffect(acct('ASSET'), line('1', '5', '5'))).toBeUndefined()
    expect(lineEffect(acct('ASSET'), line('1', '10.005'))).toBeUndefined()
  })
})

describe('checkLine', () => {
  it('ignores an untouched line', () => {
    expect(checkLine(blankLine()).state).toBe('blank')
  })

  it('accepts an account with exactly one positive amount', () => {
    expect(checkLine(line('1', '100')).state).toBe('valid')
    expect(checkLine(line('1', '', '100.50')).state).toBe('valid')
    expect(checkLine(line('1', '0', '5')).state).toBe('valid')
  })

  it('rejects both sides, neither side, no account and bad amounts', () => {
    expect(checkLine(line('1', '5', '5'))).toMatchObject({ state: 'invalid', problem: expect.stringContaining('not both') })
    expect(checkLine(line('1'))).toMatchObject({ state: 'invalid', problem: 'Enter a debit or a credit.' })
    expect(checkLine(line('1', '0.00'))).toMatchObject({ state: 'invalid', problem: 'Enter a debit or a credit.' })
    expect(checkLine(line('', '5'))).toMatchObject({ state: 'invalid', problem: 'Choose an account.' })
    expect(checkLine(line('1', '10.005'))).toMatchObject({ state: 'invalid', debit: null })
    expect(checkLine(line('', '', '', 'just a memo')).state).toBe('invalid')
  })
})

describe('entryTotals', () => {
  it('starts empty and not postable', () => {
    const t = entryTotals([blankLine(), blankLine()])
    expect(t.debits.toFixed(2)).toBe('0.00')
    expect(t.balanced).toBe(true)
    expect(t.canPost).toBe(false)
  })

  it('can post a balanced entry with two valid lines', () => {
    const t = entryTotals([line('12', '1500.00'), line('1', '', '1500')])
    expect(t).toMatchObject({ validLines: 2, invalidLines: 0, balanced: true, canPost: true })
    expect(t.difference.isZero()).toBe(true)
  })

  it('shows the difference while out of balance', () => {
    const t = entryTotals([line('12', '1500'), line('1', '', '1400')])
    expect(t.difference.toFixed(2)).toBe('100.00')
    expect(t.balanced).toBe(false)
    expect(t.canPost).toBe(false)
  })

  it('sums exactly, with no floating point drift', () => {
    const t = entryTotals([line('1', '0.10'), line('2', '0.20'), line('3', '', '0.30')])
    expect(t.debits.toFixed(2)).toBe('0.30')
    expect(t.canPost).toBe(true)
  })

  it('needs at least two lines (R1)', () => {
    expect(entryTotals([line('1', '5'), blankLine()]).canPost).toBe(false)
  })

  it('blocks posting while any line is half filled, even if the totals match', () => {
    const t = entryTotals([line('1', '5'), line('2', '', '5'), line('', '', '', 'memo')])
    expect(t.balanced).toBe(true)
    expect(t.invalidLines).toBe(1)
    expect(t.canPost).toBe(false)
  })

  it('ignores blank rows', () => {
    expect(entryTotals([line('1', '5'), blankLine(), line('2', '', '5'), blankLine()]).canPost).toBe(true)
  })
})

describe('toRequestLines', () => {
  it('drops blank rows and sends two-decimal strings and trimmed memos', () => {
    expect(toRequestLines([line('12', '1,500'), blankLine(), line('1', '', '1500', '  rent  ')])).toEqual([
      { accountId: 12, debit: '1500.00', credit: '0.00', memo: null },
      { accountId: 1, debit: '0.00', credit: '1500.00', memo: 'rent' },
    ])
  })
})

describe('lockedDateProblem (R11)', () => {
  it('rejects a date on or before the lock date', () => {
    expect(lockedDateProblem('2025-12-31', '2025-12-31')).toBe(
      'The books are locked through Dec 31, 2025. Use a later date.',
    )
    expect(lockedDateProblem('2024-06-01', '2025-12-31')).toBeDefined()
  })

  it('allows the day after, and anything when nothing is locked', () => {
    expect(lockedDateProblem('2026-01-01', '2025-12-31')).toBeUndefined()
    expect(lockedDateProblem('2020-01-01', null)).toBeUndefined()
    expect(lockedDateProblem('2020-01-01', undefined)).toBeUndefined()
  })

  it('leaves an unfinished date to the date validation', () => {
    expect(lockedDateProblem('', '2025-12-31')).toBeUndefined()
    expect(lockedDateProblem('2025-02-30', '2025-12-31')).toBeUndefined()
  })
})

describe('futureDateProblem', () => {
  const today = '2026-11-23'

  it('says nothing about today, past dates or an unfinished date', () => {
    expect(futureDateProblem(today, today, 12)).toBeUndefined()
    expect(futureDateProblem('2020-01-01', today, 12)).toBeUndefined()
    expect(futureDateProblem('2026-1', today, 12)).toBeUndefined()
  })

  it('warns about a future date up to the end of next fiscal year (R12)', () => {
    expect(futureDateProblem('2026-11-24', today, 12)).toEqual({
      warning: 'This date is in the future (Nov 24, 2026). Check that it is right.',
    })
    expect(futureDateProblem('2027-12-31', today, 12)).toHaveProperty('warning')
  })

  it('rejects a date after the end of next fiscal year', () => {
    expect(futureDateProblem('2028-01-01', today, 12)).toEqual({
      error: 'Entries can be dated up to Dec 31, 2027, the end of next fiscal year. Check the year.',
    })
    // Without the settings it can only warn; the server still rejects it.
    expect(futureDateProblem('2062-01-01', today, undefined)).toHaveProperty('warning')
  })
})
