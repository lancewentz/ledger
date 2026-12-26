import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useMemo, useState } from 'react'
import { Link } from 'react-router'

import { accountsApi, reportsApi } from '../../api/endpoints'
import { ACCOUNT_TYPES, type AccountSummary, type AccountType } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import {
  Amount,
  Badge,
  Button,
  Card,
  Dialog,
  Empty,
  Input,
  Loading,
  PageHeader,
  Table,
  td,
  tdRight,
  th,
  thRight,
} from '../../components/ui'
import { accountTypeLabel } from '../../lib/labels'
import { Decimal } from '../../lib/money'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { AccountFormDialog } from './AccountFormDialog'

const DEBIT_NORMAL: ReadonlySet<AccountType> = new Set(['ASSET', 'EXPENSE'])

/** `/b/:id/accounts`: the chart of accounts grouped by type, with balances; create, edit, (de)activate. */
export function AccountsPage() {
  const business = useBusiness()
  const queryClient = useQueryClient()
  const [showInactive, setShowInactive] = useState(false)
  const [search, setSearch] = useState('')
  const [dialog, setDialog] = useState<{ open: boolean; accountId?: number }>({ open: false })

  const accounts = useQuery({
    queryKey: businessKey(business.id, 'accounts', 'all'),
    queryFn: () => accountsApi.listAll(business.id),
  })
  // Current balances come from today's trial balance (one request instead of one per account), so they follow the
  // computed year end: revenue and expense show the current fiscal year, and the Retained Earnings account includes
  // earlier years' income (DESIGN.md §5.5).
  const trialBalance = useQuery({
    queryKey: businessKey(business.id, 'reports', 'trial-balance', 'today'),
    queryFn: () => reportsApi.trialBalance(business.id),
  })
  const balances = useMemo(() => {
    const map = new Map<number, string>()
    for (const row of trialBalance.data?.accounts ?? []) {
      if (row.accountId === null) continue // the computed "Retained earnings" row
      const net = new Decimal(row.debit).minus(row.credit)
      map.set(row.accountId, (DEBIT_NORMAL.has(row.type) ? net : net.negated()).toFixed(2))
    }
    return map
  }, [trialBalance.data])

  const toggle = useMutation({
    mutationFn: (a: AccountSummary) =>
      a.active ? accountsApi.deactivate(business.id, a.id) : accountsApi.activate(business.id, a.id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: businessKey(business.id, 'accounts') }),
  })

  const groups = useMemo(() => {
    const q = search.trim().toLowerCase()
    const visible = (accounts.data ?? []).filter(
      (a) =>
        (showInactive || a.active) &&
        (q === '' || a.code.toLowerCase().includes(q) || a.name.toLowerCase().includes(q)),
    )
    return ACCOUNT_TYPES.map((type) => ({ type, accounts: visible.filter((a) => a.type === type) })).filter(
      (g) => g.accounts.length > 0,
    )
  }, [accounts.data, showInactive, search])

  const byId = useMemo(() => new Map((accounts.data ?? []).map((a) => [a.id, a])), [accounts.data])

  return (
    <div>
      <PageHeader
        title="Chart of accounts"
        subtitle="Balances as of today. Revenue and expenses show the current fiscal year."
        actions={
          <Button variant="primary" onClick={() => setDialog({ open: true })}>
            New account
          </Button>
        }
      />
      <div className="mb-4 flex flex-wrap items-center gap-4">
        {/* Inputs are full width: the wrapper keeps the box short so the checkbox fits beside it. */}
        <div className="w-full sm:w-72">
          <Input
            aria-label="Search accounts"
            placeholder="Search code or name"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </div>
        <label className="flex items-center gap-2 text-sm text-slate-700">
          <input type="checkbox" checked={showInactive} onChange={(e) => setShowInactive(e.target.checked)} />
          Show inactive accounts
        </label>
      </div>
      <ErrorNotice error={toggle.error} />

      {accounts.isPending ? (
        <Loading />
      ) : accounts.isError ? (
        <ErrorNotice error={accounts.error} />
      ) : accounts.data.length === 0 ? (
        <NoAccountsYet businessId={business.id} isAdmin={business.isAdmin} />
      ) : groups.length === 0 ? (
        <Card>
          <Empty>No accounts match.</Empty>
        </Card>
      ) : (
        <div className="space-y-5">
          {groups.map((g) => (
            <Card key={g.type}>
              <h2 className="border-b border-slate-200 px-3 py-2 text-sm font-semibold text-slate-700">
                {accountTypeLabel[g.type]}
              </h2>
              <Table>
                <thead>
                  <tr>
                    <th className={`${th} w-px whitespace-nowrap`}>Code</th>
                    <th className={th}>Name</th>
                    <th className={thRight}>Balance</th>
                    <th className={`${th} w-56`} />
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {g.accounts.map((a) => (
                    <tr key={a.id} className={a.active ? undefined : 'text-slate-400'}>
                      <td className={`${td} font-mono text-xs whitespace-nowrap`}>{a.code}</td>
                      <td className={td}>
                        <Link to={`/b/${business.id}/accounts/${a.id}`} className="font-medium hover:underline">
                          {a.name}
                        </Link>
                        {a.subtype && (
                          <>
                            {' '}
                            <Badge tone="teal">{a.subtype === 'CASH' ? 'Cash' : 'Draws'}</Badge>
                          </>
                        )}
                        {!a.active && (
                          <>
                            {' '}
                            <Badge>Inactive</Badge>
                          </>
                        )}
                        {a.parentId !== null && byId.get(a.parentId) && (
                          <span className="ml-2 text-xs text-slate-500">under {byId.get(a.parentId)?.name}</span>
                        )}
                        {a.description && <p className="text-xs text-slate-500">{a.description}</p>}
                      </td>
                      <td className={tdRight}>
                        <Amount value={balances.get(a.id) ?? '0.00'} />
                      </td>
                      <td className={`${td} text-right`}>
                        <span className="inline-flex gap-1">
                          <Button variant="ghost" small onClick={() => setDialog({ open: true, accountId: a.id })}>
                            Edit
                          </Button>
                          <Button
                            variant="ghost"
                            small
                            onClick={() => toggle.mutate(a)}
                            busy={toggle.isPending && toggle.variables?.id === a.id}
                          >
                            {a.active ? 'Deactivate' : 'Activate'}
                          </Button>
                        </span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            </Card>
          ))}
        </div>
      )}

      <AccountFormDialog
        open={dialog.open}
        accountId={dialog.accountId}
        accounts={accounts.data ?? []}
        onClose={() => setDialog({ open: false })}
      />
    </div>
  )
}

/**
 * The starter chart (DESIGN.md §5.6) by type, for the confirmation. Mirrors the back end's `account.StarterChart`;
 * keep the two in step.
 */
const STARTER_CHART: ReadonlyArray<[AccountType, string]> = [
  ['ASSET', 'Cash, Accounts Receivable, Equipment'],
  ['LIABILITY', 'Accounts Payable, Loan Payable'],
  ['EQUITY', "Owner's Capital, Owner's Draws, Retained Earnings"],
  ['REVENUE', 'Sales Revenue, Service Revenue'],
  ['EXPENSE', 'Rent, Utilities, Supplies and Wages Expense'],
]

/** A business with no accounts at all: business admins can start from the standard set (§7.2). */
function NoAccountsYet({ businessId, isAdmin }: { businessId: number; isAdmin: boolean }) {
  const queryClient = useQueryClient()
  const [confirming, setConfirming] = useState(false)
  const add = useMutation({
    mutationFn: () => accountsApi.addStarterChart(businessId),
    // The whole business: accounts, the trial balance and the Retained Earnings setting all change.
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: businessKey(businessId) })
      setConfirming(false)
    },
  })
  return (
    <Card>
      <div className="space-y-3 px-4 py-6 text-center text-sm text-slate-600">
        <p>This business has no accounts yet.</p>
        {isAdmin ? (
          <>
            <p>Start with a standard set of common accounts, or create your own with New account.</p>
            <Button variant="primary" onClick={() => setConfirming(true)}>
              Add standard accounts
            </Button>
          </>
        ) : (
          <p>A business admin can set up the chart of accounts.</p>
        )}
      </div>
      <Dialog open={confirming} onClose={() => setConfirming(false)} title="Add standard accounts">
        <div className="space-y-4 text-sm text-slate-700">
          <p>These 14 accounts will be added:</p>
          <dl className="space-y-1">
            {STARTER_CHART.map(([type, names]) => (
              <div key={type} className="flex gap-2">
                <dt className="w-24 shrink-0 font-medium">{accountTypeLabel[type]}</dt>
                <dd>{names}</dd>
              </div>
            ))}
          </dl>
          <p>
            Cash counts as cash on the dashboard, Owner's Draws closes at year end, and Retained Earnings becomes the
            year-end account in Settings. You can rename, deactivate or add accounts afterwards.
          </p>
          <ErrorNotice error={add.error} />
          <div className="flex justify-end gap-2">
            <Button onClick={() => setConfirming(false)}>Cancel</Button>
            <Button variant="primary" busy={add.isPending} onClick={() => add.mutate()}>
              Add accounts
            </Button>
          </div>
        </div>
      </Dialog>
    </Card>
  )
}
