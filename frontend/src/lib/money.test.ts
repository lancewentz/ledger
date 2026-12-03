import { describe, expect, it } from 'vitest'

import { Decimal, formatMoney, isNegative, parseAmount, sum, toMoneyString } from './money'

describe('formatMoney', () => {
  it('shows two decimals and thousands separators', () => {
    expect(formatMoney('0')).toBe('0.00')
    expect(formatMoney('5')).toBe('5.00')
    expect(formatMoney('1500')).toBe('1,500.00')
    expect(formatMoney('1234567.8')).toBe('1,234,567.80')
    expect(formatMoney('999.99')).toBe('999.99')
    expect(formatMoney('99999999999999999.99')).toBe('99,999,999,999,999,999.99')
  })

  it('puts a minus sign on negatives, or parentheses for reports', () => {
    expect(formatMoney('-1500.5')).toBe('-1,500.50')
    expect(formatMoney('-1500.5', { parens: true })).toBe('(1,500.50)')
    expect(formatMoney('-0.00', { parens: true })).toBe('0.00')
  })

  it('treats null, undefined and blank as zero', () => {
    expect(formatMoney(null)).toBe('0.00')
    expect(formatMoney(undefined)).toBe('0.00')
    expect(formatMoney('')).toBe('0.00')
  })

  it('accepts Decimal values', () => {
    expect(formatMoney(new Decimal('1000.1'))).toBe('1,000.10')
  })
})

describe('parseAmount', () => {
  it('reads plain amounts, with or without thousands commas', () => {
    expect(parseAmount('1500')?.toFixed(2)).toBe('1500.00')
    expect(parseAmount(' 1,500.5 ')?.toFixed(2)).toBe('1500.50')
    expect(parseAmount('.25')?.toFixed(2)).toBe('0.25')
    expect(parseAmount('12.')?.toFixed(2)).toBe('12.00')
  })

  it('treats blank as zero', () => {
    expect(parseAmount('')?.isZero()).toBe(true)
    expect(parseAmount('   ')?.isZero()).toBe(true)
    expect(parseAmount(undefined)?.isZero()).toBe(true)
  })

  it('rejects more than two decimals instead of rounding, like the API', () => {
    expect(parseAmount('10.005')).toBeNull()
  })

  it('rejects signs, letters, bad grouping and amounts at or above 1e17', () => {
    for (const bad of ['-5', '+5', '1e3', 'abc', '1,50', '1,5000', '1.2.3', '100000000000000000']) {
      expect(parseAmount(bad), bad).toBeNull()
    }
    expect(parseAmount('99999999999999999.99')?.toFixed(2)).toBe('99999999999999999.99')
  })
})

describe('decimal math', () => {
  it('has no binary floating point error', () => {
    expect(sum(['0.10', '0.20']).toFixed(2)).toBe('0.30')
    expect(sum(['0.10', '0.20']).equals(new Decimal('0.3'))).toBe(true)
  })

  it('keeps cents exact on very large amounts', () => {
    expect(sum(['90000000000000000.01', '9999999999999999.98']).toFixed(2)).toBe('99999999999999999.99')
  })

  it('formats for the API with exactly two decimals', () => {
    expect(toMoneyString(new Decimal('1500'))).toBe('1500.00')
    expect(toMoneyString(new Decimal('0.5'))).toBe('0.50')
  })

  it('knows negative from zero', () => {
    expect(isNegative('-0.01')).toBe(true)
    expect(isNegative('-0.00')).toBe(false)
    expect(isNegative('3')).toBe(false)
  })
})
