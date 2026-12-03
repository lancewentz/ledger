import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router'

import { accountsApi, journalApi } from '../../api/endpoints'
import { AccountPicker } from '../../components/AccountPicker'
import { ErrorNotice } from '../../components/errors'
import {
  Amount,
  Badge,
  Button,
  ButtonLink,
  Card,
  Empty,
  Field,
  Input,
  Loading,
  PageHeader,
  Pagination,
  Table,
  td,
  tdRight,
  th,
  thRight,
} from '../../components/ui'
import { formatDate } from '../../lib/dates'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'

/** `/b/:id/journal`: entries, newest first, with date, account and text filters kept in the URL. */
export function JournalListPage() {
  const business = useBusiness()
  const [params, setParams] = useSearchParams()
  const filter = {
    from: params.get('from') ?? undefined,
    to: params.get('to') ?? undefined,
    accountId: params.get('accountId') ? Number(params.get('accountId')) : undefined,
    q: params.get('q') ?? undefined,
    page: Number(params.get('page') ?? 0),
    size: 20,
  }

  const entries = useQuery({
    queryKey: businessKey(business.id, 'journal', 'list', filter),
    queryFn: () => journalApi.list(business.id, filter),
    placeholderData: keepPreviousData,
  })
  const accounts = useQuery({
    queryKey: businessKey(business.id, 'accounts', 'all'),
    queryFn: () => accountsApi.listAll(business.id),
  })

  const [draft, setDraft] = useState({
    from: filter.from ?? '',
    to: filter.to ?? '',
    accountId: filter.accountId ? String(filter.accountId) : '',
    q: filter.q ?? '',
  })

  function apply(e: FormEvent) {
    e.preventDefault()
    const next = new URLSearchParams()
    for (const [k, v] of Object.entries(draft)) if (v.trim() !== '') next.set(k, v.trim())
    setParams(next)
  }

  function clear() {
    setDraft({ from: '', to: '', accountId: '', q: '' })
    setParams(new URLSearchParams())
  }

  function goToPage(page: number) {
    const next = new URLSearchParams(params)
    next.set('page', String(page))
    setParams(next)
  }

  return (
    <div>
      <PageHeader
        title="Journal"
        actions={
          <ButtonLink to={`/b/${business.id}/journal/new`} variant="primary">
            New entry
          </ButtonLink>
        }
      />

      <form onSubmit={apply} className="mb-4 grid items-end gap-3 sm:grid-cols-[9.5rem_9.5rem_minmax(12rem,1fr)_minmax(10rem,1fr)_auto]">
        <Field label="From" htmlFor="jf-from">
          <Input id="jf-from" type="date" value={draft.from} onChange={(e) => setDraft({ ...draft, from: e.target.value })} />
        </Field>
        <Field label="To" htmlFor="jf-to">
          <Input id="jf-to" type="date" value={draft.to} onChange={(e) => setDraft({ ...draft, to: e.target.value })} />
        </Field>
        <Field label="Account" htmlFor="jf-account">
          <AccountPicker
            id="jf-account"
            accounts={accounts.data ?? []}
            value={draft.accountId}
            onChange={(accountId) => setDraft({ ...draft, accountId })}
            placeholder="Any account"
          />
        </Field>
        <Field label="Search" htmlFor="jf-q">
          <Input
            id="jf-q"
            placeholder="Description or reference"
            value={draft.q}
            onChange={(e) => setDraft({ ...draft, q: e.target.value })}
          />
        </Field>
        <div className="flex gap-2">
          <Button type="submit">Filter</Button>
          {params.size > 0 && (
            <Button variant="ghost" onClick={clear}>
              Clear
            </Button>
          )}
        </div>
      </form>

      <Card>
        {entries.isPending ? (
          <Loading />
        ) : entries.isError ? (
          <div className="p-4">
            <ErrorNotice error={entries.error} />
          </div>
        ) : entries.data.content.length === 0 ? (
          <Empty>No journal entries{params.size > 0 ? ' match these filters' : ' yet'}.</Empty>
        ) : (
          <>
            <Table>
              <thead className="border-b border-slate-200">
                <tr>
                  <th className={thRight}>#</th>
                  <th className={th}>Date</th>
                  <th className={th}>Description</th>
                  <th className={th}>Reference</th>
                  <th className={thRight}>Amount</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {entries.data.content.map((e) => (
                  <tr key={e.id} className="hover:bg-slate-50">
                    <td className={tdRight}>
                      <Link to={`/b/${business.id}/journal/${e.id}`} className="font-medium text-teal-700 hover:underline">
                        {e.entryNumber}
                      </Link>
                    </td>
                    <td className={`${td} whitespace-nowrap`}>{formatDate(e.entryDate)}</td>
                    <td className={td}>
                      <Link to={`/b/${business.id}/journal/${e.id}`} className="hover:underline">
                        {e.description}
                      </Link>{' '}
                      {e.reversesEntryId !== null && <Badge tone="amber">Reversal</Badge>}
                    </td>
                    <td className={`${td} text-slate-500`}>{e.reference}</td>
                    <td className={tdRight}>
                      <Amount value={e.total} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </Table>
            <Pagination
              page={entries.data.page}
              totalPages={entries.data.totalPages}
              totalElements={entries.data.totalElements}
              onPage={goToPage}
            />
          </>
        )}
      </Card>
    </div>
  )
}
