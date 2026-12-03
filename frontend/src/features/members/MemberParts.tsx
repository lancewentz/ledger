import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import type { Member, MembershipRole } from '../../api/types'
import { applyFieldErrors, ErrorNotice } from '../../components/errors'
import { Badge, Button, Empty, SelectField, Table, td, TextField, th } from '../../components/ui'
import { roleLabel, userStatusLabel } from '../../lib/labels'

export function MemberTable({ members, actions }: { members: readonly Member[]; actions?: (m: Member) => ReactNode }) {
  if (members.length === 0) return <Empty>No members.</Empty>
  return (
    <Table>
      <thead className="border-b border-slate-200">
        <tr>
          <th className={th}>Name</th>
          <th className={th}>Email</th>
          <th className={th}>Role</th>
          <th className={th}>Status</th>
          {actions && <th className={th} />}
        </tr>
      </thead>
      <tbody className="divide-y divide-slate-100">
        {members.map((m) => (
          <tr key={m.userId} className={m.active ? undefined : 'text-slate-400'}>
            <td className={`${td} font-medium`}>{m.displayName}</td>
            <td className={td}>{m.email}</td>
            <td className={td}>
              <Badge tone={m.role === 'BUSINESS_ADMIN' ? 'teal' : 'slate'}>{roleLabel[m.role]}</Badge>
            </td>
            <td className={td}>
              <MemberStatus member={m} />
            </td>
            {actions && <td className={`${td} text-right whitespace-nowrap`}>{actions(m)}</td>}
          </tr>
        ))}
      </tbody>
    </Table>
  )
}

function MemberStatus({ member }: { member: Member }) {
  if (!member.active) return <Badge>Removed</Badge>
  if (member.userStatus === 'INVITED') return <Badge tone="amber">{userStatusLabel.INVITED}</Badge>
  if (member.userStatus === 'DEACTIVATED') return <Badge tone="red">User deactivated</Badge>
  return <Badge tone="green">{userStatusLabel.ACTIVE}</Badge>
}

const inviteSchema = z.object({
  email: z.email('Enter a valid email address.').max(254, 'At most 254 characters.'),
  displayName: z.string().trim().min(1, 'Enter a name.').max(100, 'At most 100 characters.'),
  role: z.enum(['USER', 'BUSINESS_ADMIN']),
})
type InviteValues = z.infer<typeof inviteSchema>
export interface Invitee {
  email: string
  displayName: string
  role: MembershipRole
}
const INVITE_FIELDS = ['email', 'displayName', 'role'] as const

/**
 * Email + name (+ role when `withRole`) for inviting someone. New emails get an activation link; existing users get
 * a notification (§7.5).
 */
export function InviteForm({
  withRole,
  submitLabel,
  send,
  onDone,
  note,
}: {
  withRole?: boolean
  submitLabel: string
  send: (invitee: Invitee) => Promise<unknown>
  onDone: () => void
  note?: ReactNode
}) {
  const { register, handleSubmit, formState, setError } = useForm<InviteValues>({
    resolver: zodResolver(inviteSchema),
    defaultValues: { email: '', displayName: '', role: 'USER' },
  })
  const invite = useMutation({
    mutationFn: send,
    onSuccess: onDone,
    onError: (error) => {
      if (isApiError(error, 'email-in-use') || isApiError(error, 'already-member'))
        setError('email', { type: 'server', message: error.problem.detail ?? 'This email is already in use.' })
      else applyFieldErrors(error, setError, INVITE_FIELDS)
    },
  })
  const onField =
    isApiError(invite.error, 'email-in-use') ||
    isApiError(invite.error, 'already-member') ||
    (isApiError(invite.error, 400) && invite.error.fieldErrors.length > 0)
  return (
    <form
      onSubmit={handleSubmit((v) =>
        invite.mutate({ email: v.email.trim(), displayName: v.displayName.trim(), role: v.role }),
      )}
      className="space-y-4"
      noValidate
    >
      {note && <p className="text-sm text-slate-600">{note}</p>}
      {!onField && <ErrorNotice error={invite.error} />}
      <TextField label="Email" type="email" autoFocus error={formState.errors.email?.message} {...register('email')} />
      <TextField label="Name" error={formState.errors.displayName?.message} {...register('displayName')} />
      {withRole && (
        <SelectField label="Role" {...register('role')}>
          <option value="USER">{roleLabel.USER}: does the bookkeeping</option>
          <option value="BUSINESS_ADMIN">{roleLabel.BUSINESS_ADMIN}: also manages members</option>
        </SelectField>
      )}
      <div className="flex justify-end gap-2">
        <Button onClick={onDone}>Cancel</Button>
        <Button type="submit" variant="primary" busy={invite.isPending}>
          {submitLabel}
        </Button>
      </div>
    </form>
  )
}
