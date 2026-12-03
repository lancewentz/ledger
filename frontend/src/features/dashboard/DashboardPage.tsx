import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'

import { journalApi, reportsApi } from '../../api/endpoints'
import type { TrialBalanceRow } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import { Amount, ButtonLink, Card, cx, Empty, Loading, PageHeader, Table, td, tdRight, th, thRight } from '../../components/ui'
import { firstOfMonth, formatDate, today } from '../../lib/dates'
import { Decimal, formatMoney, sum } from '../../lib/money'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'

/** Cash means asset accounts whose name says cash, bank, checking or savings. */
const CASH_NAME = /\b(cash|bank|checking|savings)\b/i

export function cashBalance(rows: readonly TrialBalanceRow[]): Decimal {
  return sum(
    rows
      .filter((r) => r.type === 'ASSET' && CASH_NAME.test(r.name))
      .map((r) => new Decimal(r.debit).minus(r.credit)),
  )
}

/** `/b/:id`: cash balance, month-to-date revenue and expenses, and the 10 most recent entries (§8.1). */
export function DashboardPage() {
  const business = useBusiness()
  const monthStart = firstOfMonth()
  const now = today()

  const trialBalance = useQuery({
    queryKey: businessKey(business.id, 'reports', 'trial-balance', 'today'),
    queryFn: () => reportsApi.trialBalance(business.id),
  })
  const month = useQuery({
    queryKey: businessKey(business.id, 'reports', 'income-statement', monthStart, now),
    queryFn: () => reportsApi.incomeStatement(business.id, monthStart, now),
  })
  const recent = useQuery({
    queryKey: businessKey(business.id, 'journal', 'list', { size: 10 }),
    queryFn: () => journalApi.list(business.id, { size: 10 }),
  })

  return (
    <div className="space-y-4 sm:space-y-6">
      <PageHeader
        title={business.name}
        actions={
          <ButtonLink to={`/b/${business.id}/journal/new`} variant="primary">
            New entry
          </ButtonLink>
        }
      />

      {/* Phone: cash across the top, revenue and expenses side by side below it. */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-4">
        <Stat
          wide
          label="Cash"
          hint="Asset accounts named cash or bank"
          value={trialBalance.data ? formatMoney(cashBalance(trialBalance.data.accounts)) : undefined}
          error={trialBalance.error}
          to={`/b/${business.id}/reports/balance-sheet`}
        />
        <Stat
          label="Revenue this month"
          hint={`Since ${formatDate(monthStart)}`}
          value={month.data ? formatMoney(month.data.revenue.total) : undefined}
          error={month.error}
          to={`/b/${business.id}/reports/income-statement?from=${monthStart}&to=${now}`}
        />
        <Stat
          label="Expenses this month"
          hint={month.data ? `Net income ${formatMoney(month.data.netIncome, { parens: true })}` : undefined}
          value={month.data ? formatMoney(month.data.expenses.total) : undefined}
          error={month.error}
          to={`/b/${business.id}/reports/income-statement?from=${monthStart}&to=${now}`}
        />
      </div>

      <Card>
        <div className="flex items-center justify-between border-b border-slate-200 px-3 py-2">
          <h2 className="text-sm font-semibold text-slate-700">Recent entries</h2>
          <Link to={`/b/${business.id}/journal`} className="text-sm text-teal-700 hover:underline">
            View all
          </Link>
        </div>
        {recent.isPending ? (
          <Loading />
        ) : recent.isError ? (
          <div className="p-3">
            <ErrorNotice error={recent.error} />
          </div>
        ) : recent.data.content.length === 0 ? (
          <Empty>No entries yet.</Empty>
        ) : (
          <>
            {/* Phone: one tappable row per entry instead of a four-column table. */}
            <ul className="divide-y divide-slate-100 sm:hidden">
              {recent.data.content.map((e) => (
                <li key={e.id}>
                  <Link
                    to={`/b/${business.id}/journal/${e.id}`}
                    className="flex items-center justify-between gap-3 px-3 py-2.5 active:bg-slate-50"
                  >
                    <span className="min-w-0">
                      <span className="block truncate text-sm font-medium text-slate-900">{e.description}</span>
                      <span className="block text-xs text-slate-500">
                        #{e.entryNumber} · {formatDate(e.entryDate)}
                      </span>
                    </span>
                    <span className="shrink-0 text-sm font-medium">
                      <Amount value={e.total} />
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
            <div className="hidden sm:block">
              <Table>
                <thead>
                  <tr>
                    <th className={thRight}>#</th>
                    <th className={th}>Date</th>
                    <th className={th}>Description</th>
                    <th className={thRight}>Amount</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {recent.data.content.map((e) => (
                    <tr key={e.id}>
                      <td className={tdRight}>
                        <Link to={`/b/${business.id}/journal/${e.id}`} className="text-teal-700 hover:underline">
                          {e.entryNumber}
                        </Link>
                      </td>
                      <td className={`${td} whitespace-nowrap`}>{formatDate(e.entryDate)}</td>
                      <td className={td}>{e.description}</td>
                      <td className={tdRight}>
                        <Amount value={e.total} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            </div>
          </>
        )}
      </Card>
    </div>
  )
}

function Stat({
  label,
  value,
  hint,
  error,
  to,
  wide,
}: {
  label: string
  value?: string
  hint?: string
  error: unknown
  to: string
  /** Spans both columns on a phone. */
  wide?: boolean
}) {
  return (
    <Link
      to={to}
      className={cx(
        'block min-w-0 rounded-lg bg-white p-3 shadow-sm ring-1 ring-slate-200 hover:ring-teal-300 sm:p-4',
        wide && 'col-span-2 sm:col-span-1',
      )}
    >
      <p className="truncate text-xs text-slate-500 sm:text-sm">{label}</p>
      {error ? (
        <ErrorNotice error={error} />
      ) : (
        <p
          className={cx(
            'mt-0.5 truncate font-semibold text-slate-900 tabular-nums sm:mt-1 sm:text-2xl',
            wide ? 'text-2xl' : 'text-lg',
          )}
        >
          {value ?? '…'}
        </p>
      )}
      {hint && <p className="mt-0.5 truncate text-xs text-slate-500 sm:mt-1">{hint}</p>}
    </Link>
  )
}
