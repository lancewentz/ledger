import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'

import { membersApi } from '../../api/endpoints'
import type { Member, MembershipRole } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import { Button, Card, Dialog, Loading, Notice, PageHeader } from '../../components/ui'
import { roleLabel } from '../../lib/labels'
import { useAuth, useSession } from '../auth/AuthContext'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'
import { InviteForm, MemberTable } from './MemberParts'

type Action =
  | { kind: 'role'; member: Member; role: MembershipRole }
  | { kind: 'deactivate' | 'activate' | 'resend'; member: Member }

/** `/b/:id/members`: everyone sees the list; business admins can invite, change roles, remove and resend (§7.5). */
export function MembersPage() {
  const business = useBusiness()
  const { user } = useSession()
  const { refresh } = useAuth()
  const queryClient = useQueryClient()
  const [inviting, setInviting] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)

  const members = useQuery({
    queryKey: businessKey(business.id, 'members'),
    queryFn: () => membersApi.list(business.id),
  })

  const act = useMutation({
    mutationFn: (a: Action) => {
      switch (a.kind) {
        case 'role':
          return membersApi.changeRole(business.id, a.member.userId, a.role)
        case 'deactivate':
          return membersApi.deactivate(business.id, a.member.userId)
        case 'activate':
          return membersApi.activate(business.id, a.member.userId)
        case 'resend':
          return membersApi.resendInvitation(business.id, a.member.userId)
      }
    },
    onMutate: () => setNotice(null),
    onSuccess: async (_member, a) => {
      if (a.kind === 'resend') setNotice(`A new invitation was sent to ${a.member.email}.`)
      await queryClient.invalidateQueries({ queryKey: businessKey(business.id, 'members') })
      // Changing your own role or removing yourself changes what you can do here.
      if (a.member.userId === user.id) await refresh()
    },
  })

  return (
    <div>
      <PageHeader
        title="Members"
        subtitle={business.isAdmin ? undefined : 'Only business admins can invite or change members.'}
        actions={
          business.isAdmin && (
            <Button variant="primary" onClick={() => setInviting(true)}>
              Invite member
            </Button>
          )
        }
      />
      <div className="mb-4 space-y-2">
        {notice && <Notice tone="success">{notice}</Notice>}
        <ErrorNotice error={act.error} />
      </div>
      <Card>
        {members.isPending ? (
          <Loading />
        ) : members.isError ? (
          <div className="p-3">
            <ErrorNotice error={members.error} />
          </div>
        ) : (
          <MemberTable
            members={members.data}
            actions={
              business.isAdmin
                ? (m) => (
                    <span className="inline-flex items-center gap-1">
                      {m.active && m.userStatus === 'INVITED' && (
                        <Button variant="ghost" small onClick={() => act.mutate({ kind: 'resend', member: m })}>
                          Resend invitation
                        </Button>
                      )}
                      {m.active && (
                        <Button
                          variant="ghost"
                          small
                          onClick={() =>
                            act.mutate({
                              kind: 'role',
                              member: m,
                              role: m.role === 'BUSINESS_ADMIN' ? 'USER' : 'BUSINESS_ADMIN',
                            })
                          }
                        >
                          Make {m.role === 'BUSINESS_ADMIN' ? roleLabel.USER.toLowerCase() : 'admin'}
                        </Button>
                      )}
                      <Button
                        variant="ghost"
                        small
                        onClick={() => act.mutate({ kind: m.active ? 'deactivate' : 'activate', member: m })}
                      >
                        {m.active ? 'Remove' : 'Restore'}
                      </Button>
                    </span>
                  )
                : undefined
            }
          />
        )}
      </Card>

      <Dialog open={inviting} onClose={() => setInviting(false)} title={`Invite to ${business.name}`}>
        <InviteForm
          withRole
          submitLabel="Send invitation"
          note="New people get an email with a link to set their password. People who already use Ledger get a notification."
          send={(v) => membersApi.invite(business.id, v)}
          onDone={() => {
            setInviting(false)
            void queryClient.invalidateQueries({ queryKey: businessKey(business.id, 'members') })
          }}
        />
      </Dialog>
    </div>
  )
}
