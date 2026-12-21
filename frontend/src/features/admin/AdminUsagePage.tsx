import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'

import { adminApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import {
  Badge,
  Button,
  Card,
  cx,
  Empty,
  Input,
  Loading,
  PageHeader,
  Pagination,
  Select,
  Table,
  td,
  tdRight,
  th,
  thRight,
} from '../../components/ui'
import { formatInstant } from '../../lib/dates'
import { businessStatusLabel } from '../../lib/labels'

const count = new Intl.NumberFormat('en-US')

/** `?sort=` choices for the business table; '' is the server's default, least recently posted first. */
const sortOptions = [
  { value: '', label: 'Least recently posted' },
  { value: 'lastPostedAt,desc', label: 'Most recently posted' },
  { value: 'entriesLast30Days,desc', label: 'Most entries, 30 days' },
  { value: 'totalEntries,desc', label: 'Most entries, all time' },
  { value: 'name', label: 'Name' },
]

/**
 * `/admin/usage`: who uses the installation (DESIGN.md §8.1, v1.4). Counts and timestamps only; a system admin never
 * sees a business's books. "Last 30 days" is fixed for now.
 */
export function AdminUsagePage() {
  const [params, setParams] = useSearchParams()
  const [q, setQ] = useState(params.get('q') ?? '')
  const filter = {
    q: params.get('q') ?? undefined,
    status: params.get('status') ?? undefined,
    sort: params.get('sort') ?? undefined,
    page: Number(params.get('page') ?? 0),
    size: 20,
  }
  const summary = useQuery({ queryKey: ['admin', 'usage'], queryFn: () => adminApi.usage() })
  const businesses = useQuery({
    queryKey: ['admin', 'usage', 'businesses', filter],
    queryFn: () => adminApi.usageBusinesses(filter),
    placeholderData: keepPreviousData,
  })

  function update(changes: Record<string, string>) {
    const next = new URLSearchParams(params)
    for (const [k, v] of Object.entries(changes)) {
      if (v) next.set(k, v)
      else next.delete(k)
    }
    if (!('page' in changes)) next.delete('page')
    setParams(next)
  }

  const s = summary.data
  return (
    <div>
      <PageHeader title="Usage" subtitle="Last 30 days unless noted. System admins aren't counted as users." />
      {summary.isError ? (
        <div className="mb-6">
          <ErrorNotice error={summary.error} />
        </div>
      ) : (
        <div className="mb-6 grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-4 lg:grid-cols-5">
          <Tile label="Users logged in, 7 days" value={s?.usersLoggedInLast7Days} hint={s && `of ${count.format(s.activeUsers)} active users`} />
          <Tile label="Users logged in, 30 days" value={s?.usersLoggedInLast30Days} hint={s && `of ${count.format(s.activeUsers)} active users`} />
          <Tile
            label="Invitations pending"
            value={s?.invitedUsers}
            hint="Not accepted yet"
            to="/admin/users?status=INVITED"
          />
          <Tile
            label="Businesses posting"
            value={s?.businessesPostedLast30Days}
            hint={s && `of ${count.format(s.activeBusinesses)} active businesses`}
          />
          <Tile label="Entries posted" value={s?.entriesPostedLast30Days} hint="Reversals included" wide />
        </div>
      )}
      <h2 className="mb-3 text-lg font-semibold text-slate-900">Business activity</h2>
      <form
        className="mb-4 flex flex-wrap items-center gap-3"
        onSubmit={(e) => {
          e.preventDefault()
          update({ q: q.trim() })
        }}
      >
        <div className="flex w-full gap-2 sm:w-auto">
          <div className="flex-1 sm:w-72 sm:flex-none">
            <Input aria-label="Search businesses" placeholder="Search by name" value={q} onChange={(e) => setQ(e.target.value)} />
          </div>
          <Button type="submit">Search</Button>
        </div>
        <div className="w-40">
          <Select aria-label="Status" value={filter.status ?? ''} onChange={(e) => update({ status: e.target.value })}>
            <option value="">Any status</option>
            <option value="ACTIVE">Active</option>
            <option value="SUSPENDED">Suspended</option>
          </Select>
        </div>
        <div className="w-56">
          <Select aria-label="Sort" value={filter.sort ?? ''} onChange={(e) => update({ sort: e.target.value })}>
            {sortOptions.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
          </Select>
        </div>
      </form>
      <Card>
        {businesses.isPending ? (
          <Loading />
        ) : businesses.isError ? (
          <div className="p-3">
            <ErrorNotice error={businesses.error} />
          </div>
        ) : businesses.data.content.length === 0 ? (
          <Empty>No businesses found.</Empty>
        ) : (
          <>
            <Table>
              <thead>
                <tr>
                  <th className={th}>Business</th>
                  <th className={th}>Status</th>
                  <th className={thRight}>Members</th>
                  <th className={thRight}>Entries, 30 days</th>
                  <th className={thRight}>Entries, all time</th>
                  <th className={th}>Last posted</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {businesses.data.content.map((b) => (
                  <tr key={b.id} className="hover:bg-slate-50">
                    <td className={td}>
                      <Link to={`/admin/businesses/${b.id}`} className="font-medium text-teal-700 hover:underline">
                        {b.name}
                      </Link>
                    </td>
                    <td className={td}>
                      <Badge tone={b.status === 'ACTIVE' ? 'green' : 'red'}>{businessStatusLabel[b.status]}</Badge>
                    </td>
                    <td className={tdRight}>{count.format(b.memberCount)}</td>
                    <td className={tdRight}>{count.format(b.entriesLast30Days)}</td>
                    <td className={tdRight}>{count.format(b.totalEntries)}</td>
                    <td className={cx(td, 'whitespace-nowrap text-slate-500')}>
                      {b.lastPostedAt ? formatInstant(b.lastPostedAt) : 'Never'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </Table>
            <Pagination
              page={businesses.data.page}
              totalPages={businesses.data.totalPages}
              totalElements={businesses.data.totalElements}
              onPage={(p) => update({ page: String(p) })}
            />
          </>
        )}
      </Card>
    </div>
  )
}

/** One number with a label, like the dashboard's tiles; a link when `to` is given. */
function Tile({
  label,
  value,
  hint,
  to,
  wide,
}: {
  label: string
  value: number | undefined
  hint?: string
  to?: string
  /** Spans both columns on a phone (the odd one out of five). */
  wide?: boolean
}) {
  const body = (
    <>
      <p className="truncate text-xs text-slate-500 sm:text-sm">{label}</p>
      <p className="mt-0.5 truncate text-lg font-semibold text-slate-900 tabular-nums sm:mt-1 sm:text-2xl">
        {value === undefined ? '…' : count.format(value)}
      </p>
      {hint && <p className="mt-0.5 truncate text-xs text-slate-500 sm:mt-1">{hint}</p>}
    </>
  )
  const className = cx(
    'block min-w-0 rounded-lg bg-white p-3 shadow-sm ring-1 ring-slate-200 sm:p-4',
    to && 'hover:ring-teal-300',
    wide && 'col-span-2 sm:col-span-1',
  )
  return to ? (
    <Link to={to} className={className}>
      {body}
    </Link>
  ) : (
    <div className={className}>{body}</div>
  )
}
