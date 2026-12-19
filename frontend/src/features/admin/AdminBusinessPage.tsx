import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useLocation, useParams } from 'react-router'

import { isApiError } from '../../api/client'
import { adminApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { NotFoundPage } from '../../components/NotFound'
import { Badge, Button, Card, Dialog, Input, Loading, Notice, PageHeader } from '../../components/ui'
import { formatInstant } from '../../lib/dates'
import { businessStatusLabel } from '../../lib/labels'
import { InviteForm, MemberTable } from '../members/MemberParts'

/** `/admin/businesses/:id`: rename, suspend/reactivate, members, add a business admin (lockout repair). */
export function AdminBusinessPage() {
  const { id: idParam } = useParams()
  const id = Number(idParam)
  const location = useLocation()
  const onboarded = (location.state as { onboarded?: boolean } | null)?.onboarded
  const queryClient = useQueryClient()
  const [renaming, setRenaming] = useState(false)
  const [addingAdmin, setAddingAdmin] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)

  const business = useQuery({
    queryKey: ['admin', 'business', id],
    queryFn: () => adminApi.business(id),
    enabled: Number.isInteger(id),
  })
  const members = useQuery({
    queryKey: ['admin', 'business', id, 'members'],
    queryFn: () => adminApi.members(id),
    enabled: Number.isInteger(id),
  })
  const refreshAll = () => queryClient.invalidateQueries({ queryKey: ['admin'] })

  const status = useMutation({
    mutationFn: (suspend: boolean) => (suspend ? adminApi.suspend(id) : adminApi.reactivate(id)),
    onMutate: () => setNotice(null),
    onSuccess: refreshAll,
  })
  const resend = useMutation({
    mutationFn: (userId: number) => adminApi.resendMemberInvitation(id, userId),
    onMutate: () => setNotice(null),
    onSuccess: (m) => setNotice(`A new invitation was sent to ${m.email}.`),
  })

  if (!Number.isInteger(id) || isApiError(business.error, 404)) return <NotFoundPage message="This business doesn't exist." />
  if (business.isPending) return <Loading />
  if (business.isError) return <ErrorNotice error={business.error} />
  const b = business.data
  const suspended = b.status === 'SUSPENDED'

  return (
    <div className="space-y-5">
      <PageHeader
        title={
          <span className="flex items-center gap-2">
            {b.name}
            <Badge tone={suspended ? 'red' : 'green'}>{businessStatusLabel[b.status]}</Badge>
          </span>
        }
        subtitle={`Created ${formatInstant(b.createdAt)} · ${b.memberCount} member${b.memberCount === 1 ? '' : 's'}`}
        actions={
          <>
            <Link to="/admin/businesses" className="text-sm text-slate-600 hover:underline">
              All businesses
            </Link>
            <Button onClick={() => setRenaming(true)}>Rename</Button>
            <Button
              variant={suspended ? 'secondary' : 'danger'}
              busy={status.isPending}
              onClick={() => status.mutate(!suspended)}
            >
              {suspended ? 'Reactivate' : 'Suspend'}
            </Button>
          </>
        }
      />
      {onboarded && <Notice tone="success">{b.name} was onboarded and its first admin was emailed.</Notice>}
      {notice && <Notice tone="success">{notice}</Notice>}
      <ErrorNotice error={status.error ?? resend.error} />
      {suspended && <Notice>Members can't open this business's books while it is suspended.</Notice>}

      <Card>
        <div className="flex items-center justify-between border-b border-slate-200 px-3 py-2">
          <h2 className="text-sm font-semibold text-slate-700">Members</h2>
          <Button variant="ghost" onClick={() => setAddingAdmin(true)}>
            + Add business admin
          </Button>
        </div>
        {members.isPending ? (
          <Loading />
        ) : members.isError ? (
          <div className="p-3">
            <ErrorNotice error={members.error} />
          </div>
        ) : (
          <MemberTable
            members={members.data}
            actions={(m) =>
              m.active && m.userStatus === 'INVITED' ? (
                <Button variant="ghost" small onClick={() => resend.mutate(m.userId)}>
                  Resend invitation
                </Button>
              ) : null
            }
          />
        )}
      </Card>
      <p className="text-xs text-slate-500">
        System administrators manage businesses and their admins but never see a business's books.
      </p>

      <Dialog open={renaming} onClose={() => setRenaming(false)} title="Rename business">
        <RenameForm id={id} current={b.name} onDone={() => setRenaming(false)} />
      </Dialog>
      <Dialog open={addingAdmin} onClose={() => setAddingAdmin(false)} title={`Add a business admin to ${b.name}`}>
        <InviteForm
          submitLabel="Add admin"
          note="Use this when a business has lost access. An existing member is promoted (and restored if removed); a new email gets an invitation."
          send={(v) => adminApi.addAdmin(id, { email: v.email, displayName: v.displayName })}
          onDone={() => {
            setAddingAdmin(false)
            void refreshAll()
          }}
        />
      </Dialog>
    </div>
  )
}

function RenameForm({ id, current, onDone }: { id: number; current: string; onDone: () => void }) {
  const queryClient = useQueryClient()
  const [name, setName] = useState(current)
  const rename = useMutation({
    mutationFn: () => adminApi.rename(id, name.trim()),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['admin'] })
      onDone()
    },
  })
  return (
    <form
      className="space-y-4"
      onSubmit={(e) => {
        e.preventDefault()
        rename.mutate()
      }}
    >
      <ErrorNotice error={rename.error} />
      <Input aria-label="Business name" value={name} maxLength={100} onChange={(e) => setName(e.target.value)} autoFocus />
      <div className="flex justify-end gap-2">
        <Button onClick={onDone}>Cancel</Button>
        <Button type="submit" variant="primary" busy={rename.isPending} disabled={name.trim() === '' || name.trim() === current}>
          Save
        </Button>
      </div>
    </form>
  )
}
