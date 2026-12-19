import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'

import { accountsApi, settingsApi } from '../../api/endpoints'
import type { AccountSummary, BusinessSettings } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import { Button, Card, Loading, Notice, PageHeader, SelectField, TextField } from '../../components/ui'
import { addDays, fiscalYearStart, formatDate, formatInstant, isIsoDate, MONTHS, today } from '../../lib/dates'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { useSettings } from './useSettings'

/**
 * `/b/:id/settings` (DESIGN.md §5.5, §8.1): fiscal year-end month, Retained Earnings account and lock date. Every member
 * sees them; business admins can change them.
 */
export function SettingsPage() {
  const business = useBusiness()
  const settings = useSettings(business.id)
  // Kept here, not in the form: the form remounts with the saved values once they are read back.
  const [saved, setSaved] = useState(false)
  const equityAccounts = useQuery({
    queryKey: businessKey(business.id, 'accounts', 'equity'),
    queryFn: () => accountsApi.listAll(business.id, { type: 'EQUITY' }),
    enabled: business.isAdmin,
  })

  return (
    <div>
      <PageHeader
        title="Settings"
        subtitle={business.isAdmin ? 'Fiscal year and year end.' : 'Fiscal year and year end. Only business admins can change these.'}
      />
      {saved && (
        <div className="mb-4 max-w-5xl">
          <Notice tone="success">Settings saved.</Notice>
        </div>
      )}
      {settings.isPending ? (
        <Loading />
      ) : settings.isError ? (
        <ErrorNotice error={settings.error} />
      ) : (
        <div className="grid max-w-5xl gap-5 lg:grid-cols-[1fr_1.4fr]">
          <Summary settings={settings.data} />
          {business.isAdmin &&
            (equityAccounts.isPending ? (
              <Loading />
            ) : equityAccounts.isError ? (
              <ErrorNotice error={equityAccounts.error} />
            ) : (
              // Remounts with the saved values after each save.
              <SettingsForm
                key={settings.dataUpdatedAt}
                settings={settings.data}
                accounts={equityAccounts.data}
                onSaved={setSaved}
              />
            ))}
        </div>
      )}
    </div>
  )
}

function Summary({ settings: s }: { settings: BusinessSettings }) {
  const fy = s.currentFiscalYear
  return (
    <Card className="p-4">
      <dl className="space-y-3 text-sm">
        <div>
          <dt className="text-slate-500">Fiscal year</dt>
          <dd className="font-medium text-slate-900">Ends on the last day of {MONTHS[s.fiscalYearEndMonth - 1]}</dd>
        </div>
        <div>
          <dt className="text-slate-500">Current fiscal year</dt>
          <dd className="font-medium text-slate-900">
            FY{fy.end.slice(0, 4)}: {formatDate(fy.start)} to {formatDate(fy.end)}
          </dd>
        </div>
        <div>
          <dt className="text-slate-500">Retained Earnings account</dt>
          <dd className="font-medium text-slate-900">
            {s.retainedEarningsAccount ? (
              <>
                <span className="font-mono text-xs whitespace-nowrap text-slate-500">{s.retainedEarningsAccount.code}</span>{' '}
                {s.retainedEarningsAccount.name}
              </>
            ) : (
              'None: reports show a computed "Retained earnings" line'
            )}
          </dd>
        </div>
        <div>
          <dt className="text-slate-500">Lock date</dt>
          <dd className="font-medium text-slate-900">
            {s.lockedThrough ? `Locked through ${formatDate(s.lockedThrough)}` : 'Not locked'}
          </dd>
          {s.lockedThroughChangedAt && (
            <dd className="text-xs text-slate-500">
              Changed {formatInstant(s.lockedThroughChangedAt)}
              {s.lockedThroughChangedBy && ` by ${s.lockedThroughChangedBy.displayName}`}
            </dd>
          )}
        </div>
      </dl>
    </Card>
  )
}

function SettingsForm({
  settings,
  accounts,
  onSaved,
}: {
  settings: BusinessSettings
  accounts: readonly AccountSummary[]
  onSaved: (saved: boolean) => void
}) {
  const business = useBusiness()
  const queryClient = useQueryClient()
  const [month, setMonth] = useState(String(settings.fiscalYearEndMonth))
  const [accountId, setAccountId] = useState(settings.retainedEarningsAccount ? String(settings.retainedEarningsAccount.id) : '')
  const [lockedThrough, setLockedThrough] = useState(settings.lockedThrough ?? '')

  const save = useMutation({
    mutationFn: () =>
      settingsApi.update(business.id, {
        fiscalYearEndMonth: Number(month),
        retainedEarningsAccountId: accountId === '' ? null : Number(accountId),
        lockedThrough: lockedThrough === '' ? null : lockedThrough,
      }),
    onMutate: () => onSaved(false),
    onSuccess: async () => {
      onSaved(true)
      // Reports split equity by these settings, and the journal checks the lock date: refresh the whole business.
      await queryClient.invalidateQueries({ queryKey: businessKey(business.id) })
    },
  })

  const lockError =
    lockedThrough === ''
      ? undefined
      : !isIsoDate(lockedThrough)
        ? 'Enter a date.'
        : lockedThrough > today()
          ? "The lock date can't be after today."
          : undefined
  const endOfLastFiscalYear = addDays(fiscalYearStart(today(), Number(month)), -1)
  const resplits =
    Number(month) !== settings.fiscalYearEndMonth ||
    accountId !== (settings.retainedEarningsAccount ? String(settings.retainedEarningsAccount.id) : '')

  function submit(e: FormEvent) {
    e.preventDefault()
    if (!lockError) save.mutate()
  }

  return (
    <Card className="p-4">
      <form onSubmit={submit} noValidate className="space-y-4">
        <ErrorNotice error={save.error} />

        <SelectField label="Fiscal year-end month" value={month} onChange={(e) => setMonth(e.target.value)}>
          {MONTHS.map((name, i) => (
            <option key={name} value={i + 1}>
              {name}
            </option>
          ))}
        </SelectField>

        <SelectField
          label="Retained Earnings account"
          hint="An equity account. Without one, reports show earlier years' income on a computed line."
          value={accountId}
          onChange={(e) => setAccountId(e.target.value)}
        >
          <option value="">None</option>
          {accounts.map((a) => (
            <option key={a.id} value={a.id}>
              {a.code} {a.name}
              {a.active ? '' : ' (inactive)'}
            </option>
          ))}
        </SelectField>

        {resplits && (
          <Notice tone="info">
            Changing the year-end month or the Retained Earnings account changes how every report splits equity
            between retained earnings and current year net income, including reports for past dates. Totals don't
            change.
          </Notice>
        )}

        <div className="space-y-2">
          <TextField
            label="Locked through"
            type="date"
            max={today()}
            hint="Entries dated on or before this date can't be posted or reversed. Blank = not locked."
            error={lockError}
            value={lockedThrough}
            onChange={(e) => setLockedThrough(e.target.value)}
            className="w-44"
          />
          <div className="flex flex-wrap gap-2">
            <Button variant="ghost" onClick={() => setLockedThrough(endOfLastFiscalYear)}>
              Lock through end of last fiscal year ({formatDate(endOfLastFiscalYear)})
            </Button>
            {lockedThrough !== '' && (
              <Button variant="ghost" onClick={() => setLockedThrough('')}>
                Unlock
              </Button>
            )}
          </div>
        </div>

        <Button type="submit" variant="primary" busy={save.isPending} disabled={!!lockError}>
          Save settings
        </Button>
      </form>
    </Card>
  )
}
