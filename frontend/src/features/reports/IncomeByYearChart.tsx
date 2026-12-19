import { useQueries } from '@tanstack/react-query'
import { useState, type KeyboardEvent } from 'react'

import { reportsApi } from '../../api/endpoints'
import type { FiscalYear } from '../../api/types'
import { cx, stickyTh } from '../../components/ui'
import { addDays, formatDate } from '../../lib/dates'
import { Decimal, formatMoney, isNegative, ZERO } from '../../lib/money'
import { businessKey } from '../business/queryKeys'

/** How many fiscal years the chart covers, the current one included. */
export const CHART_YEARS = 5

// Validated with the dataviz palette checks (light surface): teal for revenue, orange for expenses.
const REVENUE = '#0d9488'
const EXPENSES = '#f47230'

export interface YearRange {
  label: string
  from: string
  /** Blank for the current fiscal year: to date, the same query the page makes by default. */
  to: string
}

/** The last `count` fiscal years, oldest first, named by the calendar year they end in. */
export function fiscalYears(current: FiscalYear, count: number = CHART_YEARS): YearRange[] {
  const years: YearRange[] = []
  let start = current.start
  let endYear = Number(current.end.slice(0, 4))
  for (let i = 0; i < count; i++) {
    const to = i === 0 ? '' : addDays(years[0]!.from, -1)
    years.unshift({ label: `FY${endYear}`, from: start, to })
    start = `${Number(start.slice(0, 4)) - 1}${start.slice(4)}`
    endYear -= 1
  }
  return years
}

interface YearTotals extends YearRange {
  revenue: Decimal
  expenses: Decimal
  netIncome: string
}

/**
 * Revenue and expenses per fiscal year, from the income statement endpoint (one request per year, sharing the page's
 * query keys). Shown only when at least two years have activity; clicking a year selects it on the page.
 */
export function IncomeByYearChart({
  businessId,
  currentFiscalYear,
  selected,
  onSelect,
}: {
  businessId: number
  currentFiscalYear: FiscalYear
  selected: { from: string; to: string }
  onSelect: (year: YearRange) => void
}) {
  const years = fiscalYears(currentFiscalYear)
  const results = useQueries({
    queries: years.map((y) => ({
      queryKey: businessKey(businessId, 'reports', 'income-statement', y.from, y.to),
      queryFn: () => reportsApi.incomeStatement(businessId, y.from, y.to || undefined),
    })),
  })
  const [hover, setHover] = useState<number | null>(null)

  if (results.some((r) => !r.data)) return null
  const all: YearTotals[] = years.map((y, i) => {
    const data = results[i]!.data!
    return { ...y, revenue: new Decimal(data.revenue.total), expenses: new Decimal(data.expenses.total), netIncome: data.netIncome }
  })
  // Leave out the years before the first one with any activity.
  const first = all.findIndex((y) => !y.revenue.isZero() || !y.expenses.isZero())
  const shown = first < 0 ? [] : all.slice(first)
  if (shown.length < 2) return null

  const axis = niceAxis(Decimal.max(...shown.flatMap((y) => [y.revenue, y.expenses]), ZERO))
  const width = 640
  const height = 200
  const left = 48
  const top = 12
  const plotW = width - left - 8
  const plotH = height - top - 44
  const groupW = plotW / shown.length
  const barW = Math.min(28, (groupW - 24) / 2)
  const y = (v: Decimal) => top + plotH - barHeight(v, axis.max, plotH)
  const isSelected = (yr: YearRange) => yr.from === selected.from && yr.to === selected.to

  const activate = (yr: YearRange) => (e: KeyboardEvent) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault()
      onSelect(range(yr))
    }
  }
  const hovered = hover === null ? undefined : shown[hover]

  return (
    <section aria-labelledby="by-year-title" className="mb-6 max-w-2xl rounded-lg bg-white p-4 ring-1 ring-slate-200">
      <div className="mb-2 flex flex-wrap items-baseline justify-between gap-2">
        <h2 id="by-year-title" className="text-sm font-semibold text-slate-800">
          Revenue and expenses by fiscal year
        </h2>
        <ul className="flex gap-4 text-xs text-slate-600" aria-label="Legend">
          <li className="flex items-center gap-1.5">
            <span className="size-2.5 rounded-sm" style={{ background: REVENUE }} aria-hidden="true" />
            Revenue
          </li>
          <li className="flex items-center gap-1.5">
            <span className="size-2.5 rounded-sm" style={{ background: EXPENSES }} aria-hidden="true" />
            Expenses
          </li>
        </ul>
      </div>
      <div className="relative">
        <svg viewBox={`0 0 ${width} ${height}`} className="w-full" role="group" aria-label="Revenue and expenses by fiscal year">
          {axis.ticks.map((t) => (
            <g key={t.toString()}>
              <line x1={left} x2={width - 8} y1={y(t)} y2={y(t)} stroke={t.isZero() ? '#94a3b8' : '#e2e8f0'} />
              <text x={left - 6} y={y(t)} dy="0.32em" textAnchor="end" className="fill-slate-500 text-[11px]">
                {compact(t)}
              </text>
            </g>
          ))}
          {shown.map((yr, i) => {
            const x0 = left + i * groupW
            const cx0 = x0 + groupW / 2
            const chosen = isSelected(yr)
            return (
              <g
                key={yr.label}
                role="button"
                tabIndex={0}
                aria-pressed={chosen}
                aria-label={`${yr.label}: revenue ${formatMoney(yr.revenue)}, expenses ${formatMoney(yr.expenses)}, net income ${formatMoney(yr.netIncome)}. Show this year.`}
                className="cursor-pointer outline-none [&:focus-visible>rect:first-child]:stroke-teal-600"
                onClick={() => onSelect(range(yr))}
                onKeyDown={activate(yr)}
                onMouseEnter={() => setHover(i)}
                onMouseLeave={() => setHover(null)}
                onFocus={() => setHover(i)}
                onBlur={() => setHover(null)}
              >
                <rect
                  x={x0 + 2}
                  y={top}
                  width={groupW - 4}
                  height={height - top}
                  rx={6}
                  className={cx(chosen ? 'fill-teal-50' : hover === i ? 'fill-slate-50' : 'fill-transparent')}
                  strokeWidth={2}
                />
                <path d={bar(cx0 - barW - 1, y(yr.revenue), barW, top + plotH)} fill={REVENUE} />
                <path d={bar(cx0 + 1, y(yr.expenses), barW, top + plotH)} fill={EXPENSES} />
                <text x={cx0} y={top + plotH + 17} textAnchor="middle" className={cx('text-[12px]', chosen ? 'fill-slate-900 font-semibold' : 'fill-slate-700')}>
                  {yr.label}
                  {yr.to === '' ? ' (to date)' : ''}
                </text>
                <text x={cx0} y={top + plotH + 33} textAnchor="middle" className={cx('text-[11px]', isNegative(yr.netIncome) ? 'fill-red-700' : 'fill-slate-500')}>
                  Net {formatMoney(yr.netIncome, { parens: true })}
                </text>
              </g>
            )
          })}
        </svg>
        {hovered && hover !== null && (
          <div
            role="presentation"
            className="pointer-events-none absolute top-0 z-10 -translate-x-1/2 rounded-md bg-slate-900 px-2.5 py-1.5 text-xs whitespace-nowrap text-white shadow"
            style={{ left: `${((left + (hover + 0.5) * groupW) / width) * 100}%` }}
          >
            <div className="font-semibold">
              {hovered.label}: {formatDate(hovered.from)} to {hovered.to ? formatDate(hovered.to) : 'today'}
            </div>
            <div>Revenue {formatMoney(hovered.revenue)}</div>
            <div>Expenses {formatMoney(hovered.expenses)}</div>
            <div>Net income {formatMoney(hovered.netIncome, { parens: true })}</div>
          </div>
        )}
      </div>
      <details className="mt-2 text-sm">
        <summary className="cursor-pointer text-teal-700 hover:underline">Show as table</summary>
        <table className="mt-2 w-full text-right tabular-nums">
          <thead className="text-xs text-slate-500">
            <tr>
              <th className={cx(stickyTh, 'py-1 text-left font-medium')}>Fiscal year</th>
              <th className={cx(stickyTh, 'py-1 font-medium')}>Revenue</th>
              <th className={cx(stickyTh, 'py-1 font-medium')}>Expenses</th>
              <th className={cx(stickyTh, 'py-1 font-medium')}>Net income</th>
            </tr>
          </thead>
          <tbody>
            {shown.map((yr) => (
              <tr key={yr.label} className="border-t border-slate-100">
                <th scope="row" className="py-1 text-left font-normal">
                  {yr.label}
                  {yr.to === '' ? ' (to date)' : ''}
                </th>
                <td className="py-1">{formatMoney(yr.revenue)}</td>
                <td className="py-1">{formatMoney(yr.expenses)}</td>
                <td className="py-1">{formatMoney(yr.netIncome, { parens: true })}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </section>
  )
}

/** A bar from the baseline up to `top`, with 4px rounded corners at its top. */
function bar(x: number, top: number, w: number, base: number): string {
  const h = base - top
  if (h <= 0) return ''
  const r = Math.min(4, h, w / 2)
  return `M${x},${base}V${top + r}Q${x},${top} ${x + r},${top}H${x + w - r}Q${x + w},${top} ${x + w},${top + r}V${base}Z`
}

/** Pixel height of an amount. Only this ratio becomes a JS number; amounts stay Decimal. */
function barHeight(value: Decimal, max: Decimal, plotH: number): number {
  if (max.isZero() || value.lte(0)) return 0
  return value.div(max).times(plotH).toNumber()
}

/** A round axis maximum (1, 2 or 5 times a power of ten) and its ticks, from zero. */
export function niceAxis(maxValue: Decimal): { max: Decimal; ticks: Decimal[] } {
  if (maxValue.lte(0)) return { max: new Decimal(1), ticks: [ZERO] }
  const raw = maxValue.div(4)
  const power = new Decimal(10).pow(raw.abs().log(10).floor())
  const step = [1, 2, 5, 10].map((m) => power.times(m)).find((s) => s.gte(raw))!
  const max = maxValue.div(step).ceil().times(step)
  const ticks: Decimal[] = []
  for (let t = ZERO; t.lte(max); t = t.plus(step)) ticks.push(t)
  return { max, ticks }
}

/** Short axis label: 12000 → "12k", 1500000 → "1.5M". */
export function compact(value: Decimal): string {
  const trim = (d: Decimal) => d.toDecimalPlaces(1).toString()
  if (value.abs().gte(1_000_000)) return `${trim(value.div(1_000_000))}M`
  if (value.abs().gte(1_000)) return `${trim(value.div(1_000))}k`
  return value.toString()
}

const range = ({ label, from, to }: YearRange): YearRange => ({ label, from, to })
