import { useQuery } from '@tanstack/react-query'
import { useSearchParams } from 'react-router'

import { reportsApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Card, Loading, PageHeader, Table } from '../../components/ui'
import { addDays, firstOfMonth, formatDate, today } from '../../lib/dates'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { useSettings } from '../settings/useSettings'
import { DateRange } from './DateControls'
import { IncomeByYearChart } from './IncomeByYearChart'
import { GeneratedAt, SectionRows, TotalRow } from './ReportParts'

/**
 * `/b/:id/reports/income-statement`. Without a `from` in the URL it shows the fiscal year to date (DESIGN.md §7.4); an
 * empty `from` means all time.
 */
export function IncomeStatementPage() {
  const business = useBusiness()
  const settings = useSettings(business.id)
  const [params, setParams] = useSearchParams()
  const fiscalYear = settings.data?.currentFiscalYear
  const fromParam = params.get('from')
  const from = fromParam ?? fiscalYear?.start ?? ''
  const to = params.get('to') ?? ''
  const report = useQuery({
    queryKey: businessKey(business.id, 'reports', 'income-statement', from, to),
    queryFn: () => reportsApi.incomeStatement(business.id, from || undefined, to || undefined),
    // Wait for the fiscal year when it decides the default range.
    enabled: fromParam !== null || !settings.isPending,
  })
  const r = report.data
  const presets = [{ label: 'This month', from: firstOfMonth(), to: today() }]
  if (fiscalYear) {
    const lastStart = `${Number(fiscalYear.start.slice(0, 4)) - 1}${fiscalYear.start.slice(4)}`
    presets.push(
      { label: 'This fiscal year', from: fiscalYear.start, to: today() },
      { label: 'Last fiscal year', from: lastStart, to: addDays(fiscalYear.start, -1) },
    )
  }
  presets.push({ label: 'All time', from: '', to: '' })

  return (
    <div>
      <PageHeader
        title="Income statement"
        subtitle={r ? `${r.from ? formatDate(r.from) : 'All time'} to ${formatDate(r.to)}` : undefined}
      />
      <DateRange
        key={`${from}|${to}`}
        from={from}
        to={to}
        fromHint="Blank = all time"
        toHint="Blank = today"
        presets={presets}
        onChange={(range) => {
          // 'from' is always set, even blank (all time), so the fiscal-year default applies only to a bare URL.
          const next = new URLSearchParams({ from: range.from })
          if (range.to) next.set('to', range.to)
          setParams(next)
        }}
      />
      {fiscalYear && (
        <IncomeByYearChart
          businessId={business.id}
          currentFiscalYear={fiscalYear}
          selected={{ from, to }}
          onSelect={(year) => setParams(year.to ? { from: year.from, to: year.to } : { from: year.from })}
        />
      )}
      {report.isPending ? (
        <Loading />
      ) : report.isError ? (
        <ErrorNotice error={report.error} />
      ) : (
        <Card className="max-w-2xl">
          <Table>
            <tbody>
              <SectionRows title="Revenue" section={report.data.revenue} businessId={business.id} totalLabel="Total revenue" />
              <SectionRows
                title="Expenses"
                section={report.data.expenses}
                businessId={business.id}
                totalLabel="Total expenses"
              />
              <TotalRow label="Net income" value={report.data.netIncome} strong />
            </tbody>
          </Table>
        </Card>
      )}
      {r && <GeneratedAt at={r.generatedAt} />}
    </div>
  )
}
