import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { authApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Button, Card, Notice, PageHeader, TextField } from '../../components/ui'
import { useAuth, useSession } from './AuthContext'
import { PASSWORD_HINT, passwordSchema } from './passwords'

const nameSchema = z.object({
  displayName: z.string().trim().min(1, 'Enter your name.').max(100, 'At most 100 characters.'),
})
type NameValues = z.infer<typeof nameSchema>

const passwordFormSchema = z
  .object({ currentPassword: z.string().min(1, 'Enter your current password.'), password: passwordSchema, confirm: z.string() })
  .refine((v) => v.password === v.confirm, { path: ['confirm'], message: "The passwords don't match." })
type PasswordValues = z.infer<typeof passwordFormSchema>

/** `/account`: own display name and password. */
export function MyAccountPage() {
  const { user } = useSession()
  return (
    <div className="mx-auto max-w-xl space-y-6">
      <PageHeader title="Your account" subtitle={user.email} />
      <NameForm initial={user.displayName} />
      <PasswordForm />
    </div>
  )
}

function NameForm({ initial }: { initial: string }) {
  const { refresh } = useAuth()
  const { register, handleSubmit, formState, reset } = useForm<NameValues>({
    resolver: zodResolver(nameSchema),
    defaultValues: { displayName: initial },
  })
  const save = useMutation({
    mutationFn: (v: NameValues) => authApi.updateMe(v.displayName),
    onSuccess: async (me) => {
      reset({ displayName: me.user.displayName })
      await refresh()
    },
  })
  return (
    <Card className="p-5">
      <h2 className="mb-3 font-semibold text-slate-900">Name</h2>
      <form onSubmit={handleSubmit((v) => save.mutate(v))} className="space-y-4" noValidate>
        {save.isSuccess && !formState.isDirty && <Notice tone="success">Saved.</Notice>}
        <ErrorNotice error={save.error} />
        <TextField label="Display name" error={formState.errors.displayName?.message} {...register('displayName')} />
        <Button type="submit" variant="primary" busy={save.isPending} disabled={!formState.isDirty}>
          Save
        </Button>
      </form>
    </Card>
  )
}

function PasswordForm() {
  const { replaceToken } = useAuth()
  const { register, handleSubmit, formState, reset, setError } = useForm<PasswordValues>({
    resolver: zodResolver(passwordFormSchema),
    defaultValues: { currentPassword: '', password: '', confirm: '' },
  })
  const change = useMutation({
    mutationFn: (v: PasswordValues) => authApi.changePassword(v.currentPassword, v.password),
    onSuccess: (token) => {
      // The change invalidated every earlier token, this tab's included; keep working with the new one.
      replaceToken(token)
      reset()
    },
    onError: (error) => {
      if (isApiError(error, 'wrong-password'))
        setError('currentPassword', { type: 'server', message: 'The current password is wrong.' })
      else if (isApiError(error, 'invalid-password'))
        setError('password', { type: 'server', message: error.problem.detail ?? 'This password is not allowed.' })
    },
  })
  const handled = isApiError(change.error, 'wrong-password') || isApiError(change.error, 'invalid-password')
  return (
    <Card className="p-5">
      <h2 className="mb-3 font-semibold text-slate-900">Change password</h2>
      <form onSubmit={handleSubmit((v) => change.mutate(v))} className="space-y-4" noValidate>
        {change.isSuccess && (
          <Notice tone="success">Password changed. Other devices signed in to your account have been signed out.</Notice>
        )}
        {!handled && <ErrorNotice error={change.error} />}
        <TextField
          label="Current password"
          type="password"
          autoComplete="current-password"
          error={formState.errors.currentPassword?.message}
          {...register('currentPassword')}
        />
        <TextField
          label="New password"
          type="password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={formState.errors.password?.message}
          {...register('password')}
        />
        <TextField
          label="Repeat the new password"
          type="password"
          autoComplete="new-password"
          error={formState.errors.confirm?.message}
          {...register('confirm')}
        />
        <Button type="submit" variant="primary" busy={change.isPending}>
          Change password
        </Button>
      </form>
    </Card>
  )
}
