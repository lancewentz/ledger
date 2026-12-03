import { useQuery } from '@tanstack/react-query'
import { Link, useParams, useSearchParams } from 'react-router'

import { isApiError } from '../../api/client'
import { accountsApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { NotFoundPage } from '../../components/NotFound'
import { Amount, Card, Empty, Loading, PageHeader, Table, td, tdRight, th, thRight } from '../../components/ui'
import { formatDate } from '../../lib/dates'
import { accountTypeSingular } from '../../lib/labels'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { DateRange } from '../reports/DateControls'

/** `/b/:id/accounts/:accountId`: the account's general ledger with a date range and running balance. */
export function AccountLedgerPage() {
  const business = useBusiness()
  const { accountId } = useParams()
  const id = Number(accountId)
  const [params, setParams] = useSearchParams()
  const from = params.get('from') ?? undefined
  const to = params.get('to') ?? undefined

  const ledger = useQuery({
    queryKey: businessKey(business.id, 'accounts', 'ledger', id, from, to),
    queryFn: () => accountsApi.ledger(business.id, id, from, to),
    enabled: Number.isInteger(id),
  })

  if (!Number.isInteger(id) || isApiError(ledger.error, 404)) return <NotFoundPage message="This account doesn't exist." />

  const l = ledger.data
  return (
    <div>
      <PageHeader
        title={l ? `${l.code} · ${l.name}` : 'Account ledger'}
        subtitle={l ? `${accountTypeSingular[l.type]} account · general ledger` : undefined}
        actions={
          <Link to={`/b/${business.id}/accounts`} className="text-sm text-slate-600 hover:underline">
            All accounts
          </Link>
        }
      />
      <DateRange
        from={from ?? ''}
        to={to ?? ''}
        onChange={(range) => {
          const next = new URLSearchParams()
          if (range.from) next.set('from', range.from)
          if (range.to) next.set('to', range.to)
          setParams(next)
        }}
        fromHint="Blank = from the beginning"
        toHint="Blank = today"
      />
      {ledger.isPending ? (
        <Loading />
      ) : ledger.isError ? (
        <ErrorNotice error={ledger.error} />
      ) : (
        <Card>
          <Table>
            <thead className="border-b border-slate-200">
              <tr>
                <th className={th}>Date</th>
                <th className={thRight}>Entry</th>
                <th className={th}>Description</th>
                <th className={thRight}>Debit</th>
                <th className={thRight}>Credit</th>
                <th className={thRight}>Balance</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              <tr className="bg-slate-50 font-medium">
                <td className={td} colSpan={5}>
                  Opening balance{l?.from ? ` on ${formatDate(l.from)}` : ''}
                </td>
                <td className={tdRight}>
                  <Amount value={ledger.data.openingBalance} />
                </td>
              </tr>
              {ledger.data.lines.length === 0 && (
                <tr>
                  <td colSpan={6}>
                    <Empty>No postings in this period.</Empty>
                  </td>
                </tr>
              )}
              {ledger.data.lines.map((line) => (
                <tr key={`${line.entryId}-${line.lineNumber}`}>
                  <td className={`${td} whitespace-nowrap`}>{formatDate(line.entryDate)}</td>
                  <td className={tdRight}>
                    <Link to={`/b/${business.id}/journal/${line.entryId}`} className="text-teal-700 hover:underline">
                      {line.entryNumber}
                    </Link>
                  </td>
                  <td className={td}>
                    {line.description}
                    {line.memo && <span className="block text-xs text-slate-500">{line.memo}</span>}
                  </td>
                  <td className={tdRight}>
                    <Amount value={line.debit} blankZero />
                  </td>
                  <td className={tdRight}>
                    <Amount value={line.credit} blankZero />
                  </td>
                  <td className={tdRight}>
                    <Amount value={line.balance} />
                  </td>
                </tr>
              ))}
            </tbody>
            <tfoot className="border-t-2 border-slate-200 bg-slate-50 font-semibold">
              <tr>
                <td className={td} colSpan={3}>
                  Closing balance on {formatDate(ledger.data.to)}
                </td>
                <td className={tdRight}>
                  <Amount value={ledger.data.totalDebits} />
                </td>
                <td className={tdRight}>
                  <Amount value={ledger.data.totalCredits} />
                </td>
                <td className={tdRight}>
                  <Amount value={ledger.data.closingBalance} />
                </td>
              </tr>
            </tfoot>
          </Table>
        </Card>
      )}
    </div>
  )
}
