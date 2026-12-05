import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'

import { isApiError } from '../../api/client'
import { journalApi } from '../../api/endpoints'
import type { JournalEntry } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import { NotFoundPage } from '../../components/NotFound'
import {
  Amount,
  Badge,
  Button,
  Card,
  Dialog,
  Loading,
  Notice,
  PageHeader,
  Table,
  td,
  tdRight,
  TextField,
  th,
  thRight,
} from '../../components/ui'
import { formatDate, formatInstant, isIsoDate, today } from '../../lib/dates'
import { sum } from '../../lib/money'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { useSettings } from '../settings/useSettings'
import { futureDateProblem, lockedDateProblem } from './balance'

/** `/b/:id/journal/:entryId`: one entry with its lines and a Reverse button. */
export function JournalEntryPage() {
  const business = useBusiness()
  const { entryId } = useParams()
  const id = Number(entryId)
  const location = useLocation()
  const posted = (location.state as { posted?: boolean; reversed?: boolean } | null) ?? {}
  const [reversing, setReversing] = useState(false)

  const entry = useQuery({
    queryKey: businessKey(business.id, 'journal', 'entry', id),
    queryFn: () => journalApi.get(business.id, id),
    enabled: Number.isInteger(id),
  })

  if (!Number.isInteger(id) || isApiError(entry.error, 404)) return <NotFoundPage message="This journal entry doesn't exist." />
  if (entry.isPending) return <Loading />
  if (entry.isError) return <ErrorNotice error={entry.error} />
  const e = entry.data

  return (
    <div className="space-y-4">
      <PageHeader
        title={
          <span className="flex items-center gap-2">
            Journal entry #{e.entryNumber}
            {e.reversesEntryId !== null && <Badge tone="amber">Reversal</Badge>}
            {e.reversedByEntryId !== null && <Badge tone="slate">Reversed</Badge>}
          </span>
        }
        subtitle={`${formatDate(e.entryDate)} · posted ${formatInstant(e.createdAt)}${e.createdByName ? ` by ${e.createdByName}` : ''}`}
        actions={
          <>
            <Link to={`/b/${business.id}/journal`} className="text-sm text-slate-600 hover:underline">
              All entries
            </Link>
            <Button variant="danger" onClick={() => setReversing(true)} disabled={e.reversedByEntryId !== null}>
              Reverse
            </Button>
          </>
        }
      />

      {posted.posted && <Notice tone="success">Entry #{e.entryNumber} was posted.</Notice>}
      {posted.reversed && <Notice tone="success">Entry #{e.entryNumber} reverses the original entry.</Notice>}

      <Card className="p-4">
        <dl className="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-[8rem_1fr]">
          <dt className="text-slate-500">Description</dt>
          <dd className="text-slate-900">{e.description}</dd>
          {e.reference && (
            <>
              <dt className="text-slate-500">Reference</dt>
              <dd className="text-slate-900">{e.reference}</dd>
            </>
          )}
          {e.reversesEntryId !== null && (
            <>
              <dt className="text-slate-500">Reverses</dt>
              <dd>
                <Link to={`/b/${business.id}/journal/${e.reversesEntryId}`} className="text-teal-700 hover:underline">
                  the original entry
                </Link>
              </dd>
            </>
          )}
          {e.reversedByEntryId !== null && (
            <>
              <dt className="text-slate-500">Reversed by</dt>
              <dd>
                <Link to={`/b/${business.id}/journal/${e.reversedByEntryId}`} className="text-teal-700 hover:underline">
                  the reversing entry
                </Link>
              </dd>
            </>
          )}
        </dl>
      </Card>

      <Card>
        <Table>
          <thead className="border-b border-slate-200">
            <tr>
              <th className={thRight}>#</th>
              <th className={th}>Account</th>
              <th className={th}>Memo</th>
              <th className={thRight}>Debit</th>
              <th className={thRight}>Credit</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {e.lines.map((l) => (
              <tr key={l.lineNumber}>
                <td className={`${tdRight} text-slate-400`}>{l.lineNumber}</td>
                <td className={td}>
                  <Link to={`/b/${business.id}/accounts/${l.accountId}`} className="hover:underline">
                    <span className="font-mono text-xs text-slate-500">{l.accountCode}</span> {l.accountName}
                  </Link>
                </td>
                <td className={`${td} text-slate-500`}>{l.memo}</td>
                <td className={tdRight}>
                  <Amount value={l.debit} blankZero />
                </td>
                <td className={tdRight}>
                  <Amount value={l.credit} blankZero />
                </td>
              </tr>
            ))}
          </tbody>
          <tfoot className="border-t-2 border-slate-200 bg-slate-50 font-semibold">
            <tr>
              <td className={td} colSpan={3}>
                Total
              </td>
              <td className={tdRight}>
                <Amount value={sum(e.lines.map((l) => l.debit)).toFixed(2)} />
              </td>
              <td className={tdRight}>
                <Amount value={sum(e.lines.map((l) => l.credit)).toFixed(2)} />
              </td>
            </tr>
          </tfoot>
        </Table>
      </Card>

      <ReverseDialog entry={e} open={reversing} onClose={() => setReversing(false)} />
    </div>
  )
}

function ReverseDialog({ entry, open, onClose }: { entry: JournalEntry; open: boolean; onClose: () => void }) {
  const business = useBusiness()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [date, setDate] = useState(today())
  const [description, setDescription] = useState('')
  const settings = useSettings(business.id)
  const future = futureDateProblem(date, today(), settings.data?.fiscalYearEndMonth)
  const dateError =
    lockedDateProblem(date, settings.data?.lockedThrough) ?? (future && 'error' in future ? future.error : undefined)
  const reverse = useMutation({
    mutationFn: () =>
      journalApi.reverse(business.id, entry.id, {
        entryDate: date,
        description: description.trim() === '' ? undefined : description.trim(),
      }),
    onSuccess: async (reversal) => {
      await queryClient.invalidateQueries({ queryKey: businessKey(business.id) })
      onClose()
      navigate(`/b/${business.id}/journal/${reversal.id}`, { state: { reversed: true } })
    },
  })
  return (
    <Dialog open={open} onClose={onClose} title={`Reverse entry #${entry.entryNumber}`}>
      <form
        className="space-y-4"
        onSubmit={(ev) => {
          ev.preventDefault()
          reverse.mutate()
        }}
      >
        <p className="text-sm text-slate-600">
          This posts a new entry with every debit and credit swapped, so the two cancel out. The original stays in the
          journal.
        </p>
        <ErrorNotice error={reverse.error} />
        <TextField
          label="Date"
          type="date"
          value={date}
          onChange={(ev) => setDate(ev.target.value)}
          error={dateError}
          hint={future && 'warning' in future ? future.warning : undefined}
          required
        />
        <TextField
          label="Description (optional)"
          placeholder={`Reversal of entry #${entry.entryNumber}`}
          maxLength={500}
          value={description}
          onChange={(ev) => setDescription(ev.target.value)}
        />
        <div className="flex justify-end gap-2">
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="danger" busy={reverse.isPending} disabled={!isIsoDate(date) || !!dateError}>
            Post reversal
          </Button>
        </div>
      </form>
    </Dialog>
  )
}
