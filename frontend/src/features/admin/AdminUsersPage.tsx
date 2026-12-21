import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useSearchParams } from 'react-router'

import { adminApi } from '../../api/endpoints'
import type { UserSummary } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import {
  Badge,
  Button,
  Card,
  Dialog,
  Empty,
  Input,
  Loading,
  Notice,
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
import { userStatusLabel } from '../../lib/labels'
import { useSession } from '../auth/AuthContext'
import { InviteForm } from '../members/MemberParts'

type Action = { kind: 'deactivate' | 'activate' | 'resend'; user: UserSummary }

/** `/admin/users`: all users; deactivate/reactivate globally; resend invitations; invite a system admin. */
export function AdminUsersPage() {
  const me = useSession().user
  const queryClient = useQueryClient()
  const [params, setParams] = useSearchParams()
  const [q, setQ] = useState(params.get('q') ?? '')
  const [inviting, setInviting] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)
  const filter = {
    q: params.get('q') ?? undefined,
    status: params.get('status') ?? undefined,
    systemAdmin: params.get('systemAdmin') === 'true' ? true : undefined,
    sort: params.get('sort') ?? undefined,
    page: Number(params.get('page') ?? 0),
    size: 20,
  }
  const users = useQuery({
    queryKey: ['admin', 'users', filter],
    queryFn: () => adminApi.users(filter),
    placeholderData: keepPreviousData,
  })
  const act = useMutation({
    mutationFn: (a: Action) =>
      a.kind === 'deactivate'
        ? adminApi.deactivateUser(a.user.id)
        : a.kind === 'activate'
          ? adminApi.activateUser(a.user.id)
          : adminApi.resendUserInvitation(a.user.id),
    onMutate: () => setNotice(null),
    onSuccess: async (_u, a) => {
      if (a.kind === 'resend') setNotice(`A new invitation was sent to ${a.user.email}.`)
      await queryClient.invalidateQueries({ queryKey: ['admin'] })
    },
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

  return (
    <div>
      <PageHeader
        title="Users"
        actions={
          <Button variant="primary" onClick={() => setInviting(true)}>
            Invite system admin
          </Button>
        }
      />
      <form
        className="mb-4 flex flex-wrap items-center gap-3"
        onSubmit={(e) => {
          e.preventDefault()
          update({ q: q.trim() })
        }}
      >
        {/* Inputs are full width, so the wrappers set the sizes: search box with its button, then the filters. */}
        <div className="flex w-full gap-2 sm:w-auto">
          <div className="flex-1 sm:w-72 sm:flex-none">
            <Input aria-label="Search users" placeholder="Search email or name" value={q} onChange={(e) => setQ(e.target.value)} />
          </div>
          <Button type="submit">Search</Button>
        </div>
        <div className="w-40">
          <Select aria-label="Status" value={filter.status ?? ''} onChange={(e) => update({ status: e.target.value })}>
            <option value="">Any status</option>
            <option value="ACTIVE">Active</option>
            <option value="INVITED">Invited</option>
            <option value="DEACTIVATED">Deactivated</option>
          </Select>
        </div>
        <label className="flex items-center gap-2 text-sm text-slate-700">
          <input
            type="checkbox"
            checked={filter.systemAdmin === true}
            onChange={(e) => update({ systemAdmin: e.target.checked ? 'true' : '' })}
          />
          System admins only
        </label>
        <div className="w-56">
          {/* Users who never logged in count as the oldest login. */}
          <Select aria-label="Sort" value={filter.sort ?? ''} onChange={(e) => update({ sort: e.target.value })}>
            <option value="">Email</option>
            <option value="lastLoginAt,desc">Last login, newest first</option>
            <option value="lastLoginAt">Last login, oldest first</option>
          </Select>
        </div>
      </form>
      <div className="mb-4 space-y-2">
        {notice && <Notice tone="success">{notice}</Notice>}
        <ErrorNotice error={act.error} />
      </div>
      <Card>
        {users.isPending ? (
          <Loading />
        ) : users.isError ? (
          <div className="p-3">
            <ErrorNotice error={users.error} />
          </div>
        ) : users.data.content.length === 0 ? (
          <Empty>No users found.</Empty>
        ) : (
          <>
            <Table>
              <thead>
                <tr>
                  <th className={th}>Name</th>
                  <th className={th}>Email</th>
                  <th className={th}>Status</th>
                  <th className={thRight}>Businesses</th>
                  <th className={th}>Last login</th>
                  <th className={th} />
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {users.data.content.map((u) => (
                  <tr key={u.id} className={u.status === 'DEACTIVATED' ? 'text-slate-400' : undefined}>
                    <td className={`${td} font-medium`}>
                      {u.displayName} {u.systemAdmin && <Badge tone="teal">System admin</Badge>}{' '}
                    {u.googleConnected && <Badge>Google</Badge>}
                    </td>
                    <td className={td}>{u.email}</td>
                    <td className={td}>
                      <Badge tone={u.status === 'ACTIVE' ? 'green' : u.status === 'INVITED' ? 'amber' : 'red'}>
                        {userStatusLabel[u.status]}
                      </Badge>
                    </td>
                    <td className={tdRight}>{u.systemAdmin ? '—' : u.businessCount}</td>
                    <td className={`${td} whitespace-nowrap text-slate-500`}>
                      {u.lastLoginAt ? formatInstant(u.lastLoginAt) : 'Never'}
                    </td>
                    <td className={`${td} text-right whitespace-nowrap`}>
                      {u.status === 'INVITED' && (
                        <Button variant="ghost" small onClick={() => act.mutate({ kind: 'resend', user: u })}>
                          Resend invitation
                        </Button>
                      )}
                      {u.id !== me.id &&
                        (u.status === 'DEACTIVATED' ? (
                          <Button variant="ghost" small onClick={() => act.mutate({ kind: 'activate', user: u })}>
                            Reactivate
                          </Button>
                        ) : (
                          <Button variant="ghost" small onClick={() => act.mutate({ kind: 'deactivate', user: u })}>
                            Deactivate
                          </Button>
                        ))}
                    </td>
                  </tr>
                ))}
              </tbody>
            </Table>
            <Pagination
              page={users.data.page}
              totalPages={users.data.totalPages}
              totalElements={users.data.totalElements}
              onPage={(p) => update({ page: String(p) })}
            />
          </>
        )}
      </Card>
      <Dialog open={inviting} onClose={() => setInviting(false)} title="Invite a system admin">
        <InviteForm
          submitLabel="Send invitation"
          note="System admins onboard and manage businesses and users, but can't see any business's books or be a member of one."
          send={(v) => adminApi.inviteSystemAdmin({ email: v.email, displayName: v.displayName })}
          onDone={() => {
            setInviting(false)
            void queryClient.invalidateQueries({ queryKey: ['admin'] })
          }}
        />
      </Dialog>
    </div>
  )
}
