import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { reportsApi } from '../../api/endpoints'
import type { IncomeStatement } from '../../api/types'
import { Decimal } from '../../lib/money'
import { compact, fiscalYears, IncomeByYearChart, niceAxis } from './IncomeByYearChart'

afterEach(() => vi.restoreAllMocks())

describe('fiscalYears', () => {
  it('lists the last five fiscal years, oldest first, the current one to date', () => {
    const years = fiscalYears({ start: '2026-07-01', end: '2027-06-30' })
    expect(years.map((y) => [y.label, y.from, y.to])).toEqual([
      ['FY2023', '2022-07-01', '2023-06-30'],
      ['FY2024', '2023-07-01', '2024-06-30'],
      ['FY2025', '2024-07-01', '2025-06-30'],
      ['FY2026', '2025-07-01', '2026-06-30'],
      ['FY2027', '2026-07-01', ''],
    ])
  })
})

describe('niceAxis and compact', () => {
  it('rounds the maximum up to a 1-2-5 step', () => {
    const axis = niceAxis(new Decimal('10150.50'))
    expect(axis.max.toString()).toBe('15000')
    expect(axis.ticks.map(compact)).toEqual(['0', '5k', '10k', '15k'])
    expect(niceAxis(new Decimal(0)).ticks.map(String)).toEqual(['0'])
    expect(compact(new Decimal(1_500_000))).toBe('1.5M')
  })
})

function statement(revenue: string, expenses: string, netIncome: string): IncomeStatement {
  return {
    from: null,
    to: '2026-12-04',
    generatedAt: '2026-12-04T10:00:00Z',
    revenue: { lines: [], total: revenue },
    expenses: { lines: [], total: expenses },
    netIncome,
  }
}

function renderChart(byFrom: Record<string, IncomeStatement>, onSelect = vi.fn()) {
  vi.spyOn(reportsApi, 'incomeStatement').mockImplementation(async (_id, from) =>
    byFrom[from ?? ''] ?? statement('0.00', '0.00', '0.00'),
  )
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <IncomeByYearChart
        businessId={7}
        currentFiscalYear={{ start: '2026-01-01', end: '2026-12-31' }}
        selected={{ from: '2026-01-01', to: '' }}
        onSelect={onSelect}
      />
    </QueryClientProvider>,
  )
  return onSelect
}

describe('IncomeByYearChart', () => {
  it('shows the years from the first with activity, and clicking one selects it', async () => {
    const onSelect = renderChart({
      '2024-01-01': statement('9725.80', '8200.00', '1525.80'),
      '2025-01-01': statement('10000.00', '12000.00', '-2000.00'),
      '2026-01-01': statement('9650.75', '9187.40', '463.35'),
    })

    const fy2024 = await screen.findByRole('button', { name: /^FY2024: revenue 9,725.80, expenses 8,200.00/ })
    expect(screen.queryByRole('button', { name: /^FY2023/ })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /^FY2026/ })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByText('Net (2,000.00)')).toBeInTheDocument()

    const table = within(screen.getByRole('table'))
    expect(table.getAllByRole('row')).toHaveLength(4)
    expect(table.getByRole('rowheader', { name: 'FY2026 (to date)' })).toBeInTheDocument()

    await userEvent.setup().click(fy2024)
    expect(onSelect).toHaveBeenCalledWith({ label: 'FY2024', from: '2024-01-01', to: '2024-12-31' })
  })

  it('stays hidden with fewer than two years of activity', async () => {
    renderChart({ '2026-01-01': statement('100.00', '0.00', '100.00') })
    await vi.waitFor(() => expect(reportsApi.incomeStatement).toHaveBeenCalledTimes(5))
    expect(screen.queryByRole('group', { name: /by fiscal year/ })).not.toBeInTheDocument()
  })
})
