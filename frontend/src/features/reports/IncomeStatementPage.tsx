import { useQuery } from '@tanstack/react-query'
import { useSearchParams } from 'react-router'

import { reportsApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Card, Loading, PageHeader, Table } from '../../components/ui'
import { firstOfMonth, firstOfYear, formatDate, today } from '../../lib/dates'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { DateRange } from './DateControls'
import { GeneratedAt, SectionRows, TotalRow } from './ReportParts'

export function IncomeStatementPage() {
  const business = useBusiness()
  const [params, setParams] = useSearchParams()
  const from = params.get('from') ?? ''
  const to = params.get('to') ?? ''
  const report = useQuery({
    queryKey: businessKey(business.id, 'reports', 'income-statement', from, to),
    queryFn: () => reportsApi.incomeStatement(business.id, from || undefined, to || undefined),
  })
  const r = report.data

  return (
    <div>
      <PageHeader
        title="Income statement"
        subtitle={r ? `${r.from ? formatDate(r.from) : 'All time'} to ${formatDate(r.to)}` : undefined}
      />
      <DateRange
        from={from}
        to={to}
        fromHint="Blank = all time"
        toHint="Blank = today"
        presets={[
          { label: 'This month', from: firstOfMonth(), to: today() },
          { label: 'This year', from: firstOfYear(), to: today() },
        ]}
        onChange={(range) => {
          const next = new URLSearchParams()
          if (range.from) next.set('from', range.from)
          if (range.to) next.set('to', range.to)
          setParams(next)
        }}
      />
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
