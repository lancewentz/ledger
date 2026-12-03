import { useQuery } from '@tanstack/react-query'
import { useSearchParams } from 'react-router'

import { reportsApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Card, Loading, PageHeader, Table } from '../../components/ui'
import { formatDate } from '../../lib/dates'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { AsOfDate } from './DateControls'
import { BalancedBadge, GeneratedAt, SectionRows, TotalRow } from './ReportParts'

export function BalanceSheetPage() {
  const business = useBusiness()
  const [params, setParams] = useSearchParams()
  const asOf = params.get('asOf') ?? ''
  const report = useQuery({
    queryKey: businessKey(business.id, 'reports', 'balance-sheet', asOf),
    queryFn: () => reportsApi.balanceSheet(business.id, asOf || undefined),
  })
  const r = report.data

  return (
    <div>
      <PageHeader
        title="Balance sheet"
        subtitle={r ? `As of ${formatDate(r.asOf)}` : undefined}
        actions={r && <BalancedBadge balanced={r.balanced} />}
      />
      <AsOfDate value={asOf} onChange={(v) => setParams(v ? { asOf: v } : {})} />
      {report.isPending ? (
        <Loading />
      ) : report.isError ? (
        <ErrorNotice error={report.error} />
      ) : (
        <div className="grid gap-5 lg:grid-cols-2">
          <Card>
            <Table>
              <tbody>
                <SectionRows title="Assets" section={report.data.assets} businessId={business.id} totalLabel="Total assets" />
              </tbody>
            </Table>
          </Card>
          <Card>
            <Table>
              <tbody>
                <SectionRows
                  title="Liabilities"
                  section={report.data.liabilities}
                  businessId={business.id}
                  totalLabel="Total liabilities"
                />
                <SectionRows
                  title="Equity"
                  section={report.data.equity}
                  businessId={business.id}
                  totalLabel="Total equity"
                />
                <TotalRow label="Total liabilities and equity" value={report.data.totalLiabilitiesAndEquity} strong />
              </tbody>
            </Table>
          </Card>
        </div>
      )}
      {r && (
        <GeneratedAt at={r.generatedAt}>
          . Retained earnings include the income of earlier fiscal years; current year net income is this fiscal year's
          revenue minus expenses to date. Set the fiscal year and Retained Earnings account in Settings.
        </GeneratedAt>
      )}
    </div>
  )
}
