import { useQuery } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router'

import { reportsApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Amount, Card, Empty, Loading, PageHeader, Table, td, tdRight, th, thRight } from '../../components/ui'
import { formatDate } from '../../lib/dates'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { AsOfDate } from './DateControls'
import { BalancedBadge, GeneratedAt } from './ReportParts'

export function TrialBalancePage() {
  const business = useBusiness()
  const [params, setParams] = useSearchParams()
  const asOf = params.get('asOf') ?? ''
  const report = useQuery({
    queryKey: businessKey(business.id, 'reports', 'trial-balance', asOf),
    queryFn: () => reportsApi.trialBalance(business.id, asOf || undefined),
  })
  const r = report.data

  return (
    <div>
      <PageHeader
        title="Trial balance"
        subtitle={r ? `As of ${formatDate(r.asOf)}` : undefined}
        actions={r && <BalancedBadge balanced={r.balanced} />}
      />
      <AsOfDate value={asOf} onChange={(v) => setParams(v ? { asOf: v } : {})} />
      {report.isPending ? (
        <Loading />
      ) : report.isError ? (
        <ErrorNotice error={report.error} />
      ) : (
        <Card className="max-w-3xl">
          <Table>
            <thead className="border-b border-slate-200">
              <tr>
                <th className={`${th} w-24`}>Code</th>
                <th className={th}>Account</th>
                <th className={thRight}>Debit</th>
                <th className={thRight}>Credit</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {report.data.accounts.length === 0 && (
                <tr>
                  <td colSpan={4}>
                    <Empty>No balances on this date.</Empty>
                  </td>
                </tr>
              )}
              {report.data.accounts.map((row) => (
                <tr key={row.accountId ?? row.name}>
                  <td className={`${td} font-mono text-xs`}>{row.code}</td>
                  <td className={td}>
                    {row.accountId !== null ? (
                      <Link to={`/b/${business.id}/accounts/${row.accountId}`} className="hover:underline">
                        {row.name}
                      </Link>
                    ) : (
                      // Computed: earlier fiscal years' income, when the business has no Retained Earnings account.
                      <span className="italic">{row.name}</span>
                    )}
                  </td>
                  <td className={tdRight}>
                    <Amount value={row.debit} blankZero />
                  </td>
                  <td className={tdRight}>
                    <Amount value={row.credit} blankZero />
                  </td>
                </tr>
              ))}
            </tbody>
            <tfoot className="border-t-4 border-double border-slate-300 bg-slate-50 font-semibold">
              <tr>
                <td className={td} colSpan={2}>
                  Total
                </td>
                <td className={tdRight} data-testid="tb-total-debits">
                  <Amount value={report.data.totalDebits} />
                </td>
                <td className={tdRight} data-testid="tb-total-credits">
                  <Amount value={report.data.totalCredits} />
                </td>
              </tr>
            </tfoot>
          </Table>
        </Card>
      )}
      {r && (
        <GeneratedAt at={r.generatedAt}>
          . Revenue and expenses cover the current fiscal year; earlier years' income is in retained earnings.
        </GeneratedAt>
      )}
    </div>
  )
}
