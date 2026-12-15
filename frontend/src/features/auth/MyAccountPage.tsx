import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link, useLocation } from 'react-router'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { authApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Button, Card, Notice, PageHeader, PasswordField, TextField } from '../../components/ui'
import { useAuth, useSession } from './AuthContext'
import { GoogleButton, useGoogleProvider } from './GoogleButton'
import { PASSWORD_HINT, passwordSchema } from './passwords'

const nameSchema = z.object({
  displayName: z.string().trim().min(1, 'Enter your name.').max(100, 'At most 100 characters.'),
})
type NameValues = z.infer<typeof nameSchema>

const passwordFormSchema = z
  .object({ currentPassword: z.string().min(1, 'Enter your current password.'), password: passwordSchema, confirm: z.string() })
  .refine((v) => v.password === v.confirm, { path: ['confirm'], message: "The passwords don't match." })
type PasswordValues = z.infer<typeof passwordFormSchema>

/** `/account`: own display name, password, and (v1.3) sign-in methods. */
export function MyAccountPage() {
  const { user } = useSession()
  const notice = (useLocation().state as { notice?: string } | null)?.notice
  return (
    <div className="mx-auto max-w-xl space-y-6">
      <PageHeader title="Your account" subtitle={user.email} />
      {notice && <Notice tone="success">{notice}</Notice>}
      <NameForm initial={user.displayName} />
      {user.hasPassword ? <PasswordForm /> : <NoPassword />}
      <SignInMethods />
    </div>
  )
}

function NoPassword() {
  return (
    <Card className="p-5">
      <h2 className="mb-3 font-semibold text-slate-900">Password</h2>
      <p className="text-sm text-slate-600">
        You sign in with Google and have no password. To set one, use{' '}
        <Link to="/forgot-password" className="text-teal-700 hover:underline">
          Forgot password
        </Link>{' '}
        and follow the link we email you.
      </p>
    </Card>
  )
}

/** Google sign-in: connect with a trip to Google (the password is asked on the way back), disconnect here. */
function SignInMethods() {
  const { user } = useSession()
  const google = useGoogleProvider()
  // Off and never connected: nothing to show.
  if (!google && !user.googleConnected) return null
  return (
    <Card className="p-5">
      <h2 className="mb-3 font-semibold text-slate-900">Sign in with Google</h2>
      {user.googleConnected ? (
        !user.hasPassword ? (
          <p className="text-sm text-slate-600">
            Connected. Google is how you sign in, so it can't be disconnected until you set a password.
          </p>
        ) : google ? (
          <DisconnectGoogle />
        ) : (
          <p className="text-sm text-slate-600">Connected, but Google sign-in is currently turned off on this server.</p>
        )
      ) : (
        google && (
          <div className="space-y-3">
            <p className="text-sm text-slate-600">
              Not connected. Connect a Google account to sign in with it instead of your password. You'll confirm with
              your password when you come back from Google.
            </p>
            <GoogleButton provider={google} intent={{ kind: 'connect' }}>
              Connect Google
            </GoogleButton>
          </div>
        )
      )}
    </Card>
  )
}

const disconnectSchema = z.object({ currentPassword: z.string().min(1, 'Enter your current password.') })
type DisconnectValues = z.infer<typeof disconnectSchema>

function DisconnectGoogle() {
  const { replaceToken, refresh } = useAuth()
  const { register, handleSubmit, formState, setError } = useForm<DisconnectValues>({
    resolver: zodResolver(disconnectSchema),
    defaultValues: { currentPassword: '' },
  })
  const disconnect = useMutation({
    mutationFn: (v: DisconnectValues) => authApi.disconnectGoogle(v.currentPassword),
    onSuccess: async (token) => {
      // Disconnecting signed out every other session; keep this one with the new token.
      replaceToken(token)
      await refresh()
    },
    onError: (error) => {
      if (isApiError(error, 'wrong-password'))
        setError('currentPassword', { type: 'server', message: 'The current password is wrong.' })
    },
  })
  return (
    <form onSubmit={handleSubmit((v) => disconnect.mutate(v))} className="space-y-4" noValidate>
      <p className="text-sm text-slate-600">
        Connected. Disconnecting signs you out on other devices; you'll sign in with your password.
      </p>
      {!isApiError(disconnect.error, 'wrong-password') && <ErrorNotice error={disconnect.error} />}
      <PasswordField
        label="Current password"
        autoComplete="current-password"
        error={formState.errors.currentPassword?.message}
        {...register('currentPassword')}
      />
      <Button type="submit" variant="danger" busy={disconnect.isPending}>
        Disconnect Google
      </Button>
    </form>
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
        <PasswordField
          label="Current password"
          autoComplete="current-password"
          error={formState.errors.currentPassword?.message}
          {...register('currentPassword')}
        />
        <PasswordField
          label="New password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={formState.errors.password?.message}
          {...register('password')}
        />
        <PasswordField
          label="Repeat the new password"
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
