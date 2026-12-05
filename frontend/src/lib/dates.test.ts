import { describe, expect, it } from 'vitest'

import { addDays, fiscalYearStart, formatDate, isIsoDate, latestEntryDate } from './dates'

describe('fiscalYearStart', () => {
  it('matches the examples in DESIGN.md §5.5', () => {
    expect(fiscalYearStart('2027-03-15', 6)).toBe('2026-07-01')
    expect(fiscalYearStart('2027-07-01', 6)).toBe('2027-07-01')
  })

  it('starts a calendar year on January 1', () => {
    expect(fiscalYearStart('2026-01-01', 12)).toBe('2026-01-01')
    expect(fiscalYearStart('2026-12-31', 12)).toBe('2026-01-01')
  })

  it('works for every year-end month on both sides of the start', () => {
    for (let endMonth = 1; endMonth <= 12; endMonth++) {
      const startMonth = String((endMonth % 12) + 1).padStart(2, '0')
      const start = `2027-${startMonth}-01`
      expect(fiscalYearStart(start, endMonth)).toBe(start)
      expect(fiscalYearStart(addDays(start, -1), endMonth)).toBe(`2026-${startMonth}-01`)
    }
  })

  it('handles leap days', () => {
    expect(fiscalYearStart('2028-02-29', 2)).toBe('2027-03-01')
    expect(fiscalYearStart('2028-03-01', 2)).toBe('2028-03-01')
  })
})

describe('addDays', () => {
  it('crosses month, year and leap-day boundaries', () => {
    expect(addDays('2027-01-01', -1)).toBe('2026-12-31')
    expect(addDays('2028-03-01', -1)).toBe('2028-02-29')
    expect(addDays('2027-03-01', -1)).toBe('2027-02-28')
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01')
  })
})

describe('isIsoDate and formatDate', () => {
  it('accept real dates only and format without shifting the day', () => {
    expect(isIsoDate('2028-02-29')).toBe(true)
    expect(isIsoDate('2027-02-29')).toBe(false)
    expect(formatDate('2026-11-20')).toBe('Nov 20, 2026')
  })
})

describe('latestEntryDate', () => {
  it('is the last day of next fiscal year, as in the back end (R12)', () => {
    expect(latestEntryDate('2026-11-23', 12)).toBe('2027-12-31')
    expect(latestEntryDate('2027-01-01', 12)).toBe('2028-12-31')
    expect(latestEntryDate('2026-11-23', 6)).toBe('2028-06-30')
    expect(latestEntryDate('2026-03-01', 2)).toBe('2028-02-29')
    expect(latestEntryDate('2027-03-01', 2)).toBe('2029-02-28')
  })
})
