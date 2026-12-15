import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { authApi } from '../../api/endpoints'
import type { LinkCheckResponse } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import { Button, Loading, Notice, PasswordField, TextField } from '../../components/ui'
import { useAuth } from './AuthContext'
import { AuthCard } from './AuthCard'
import type { GoogleIntent } from './google'
import { GoogleButton, OrDivider, useGoogleProvider } from './GoogleButton'
import { newPasswordFields, PASSWORD_HINT, passwordsMatch } from './passwords'

const schema = z
  .object({
    displayName: z.string().trim().min(1, 'Enter your name.').max(100, 'At most 100 characters.'),
    ...newPasswordFields,
  })
  .refine(passwordsMatch, { path: ['confirm'], message: "The passwords don't match." })
type Values = z.infer<typeof schema>

/**
 * `/activate?token=`: an invited user sets a name and password, and is signed in. The link is checked first (without
 * using it up), so a used or expired link says so before anyone fills in the form, and the name the inviter typed is
 * pre-filled.
 */
export function ActivatePage() {
  const [params] = useSearchParams()
  const token = params.get('token') ?? ''
  const check = useQuery({
    queryKey: ['link', 'invite', token],
    queryFn: () => authApi.checkInvitation(token),
    enabled: token !== '',
    retry: false,
    gcTime: 0,
  })

  if (!token || isApiError(check.error, 'invalid-token')) return <InvalidInvitation />
  if (check.isPending) {
    return (
      <AuthCard title="Welcome to Ledger">
        <Loading label="Checking your invitation…" />
      </AuthCard>
    )
  }
  // Any other failure (network, server): show the form anyway; activating reports the real problem.
  return <ActivateForm token={token} invitation={check.data} />
}

function ActivateForm({ token, invitation }: { token: string; invitation: LinkCheckResponse | undefined }) {
  const navigate = useNavigate()
  const { signIn } = useAuth()
  const { register, handleSubmit, formState, trigger, getValues } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { displayName: invitation?.displayName ?? '', password: '', confirm: '' },
  })
  const google = useGoogleProvider()
  /** Google instead of a password: only the name has to be valid. */
  async function googleIntent(): Promise<GoogleIntent | null> {
    if (!(await trigger('displayName'))) return null
    return { kind: 'activate', token, displayName: getValues('displayName').trim() }
  }
  const activate = useMutation({
    mutationFn: (v: Values) => authApi.activate(token, v.displayName, v.password),
    onSuccess: (session) => {
      signIn(session)
      navigate('/', { replace: true })
    },
  })

  if (isApiError(activate.error, 'invalid-token')) return <InvalidInvitation />

  return (
    <AuthCard title="Welcome to Ledger">
      <form onSubmit={handleSubmit((v) => activate.mutate(v))} className="space-y-4" noValidate>
        <p className="text-sm text-slate-600">
          {invitation ? (
            <>
              Activate the account for <span className="font-medium text-slate-900">{invitation.email}</span>. Check
              your name and choose a password.
            </>
          ) : (
            'Set your name and a password to activate your account.'
          )}
        </p>
        <ErrorNotice error={activate.error} />
        <TextField
          label="Your name"
          autoComplete="name"
          autoFocus
          error={formState.errors.displayName?.message}
          {...register('displayName')}
        />
        <PasswordField
          label="Password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={formState.errors.password?.message}
          {...register('password')}
        />
        <PasswordField
          label="Repeat the password"
          autoComplete="new-password"
          error={formState.errors.confirm?.message}
          {...register('confirm')}
        />
        <Button type="submit" variant="primary" className="w-full" busy={activate.isPending}>
          Activate account
        </Button>
      </form>
      {google && (
        <div className="mt-4 space-y-4">
          <OrDivider />
          <p className="text-sm text-slate-600">Skip the password and sign in with your Google account instead.</p>
          <GoogleButton provider={google} intent={googleIntent} className="w-full">
            Continue with Google
          </GoogleButton>
        </div>
      )}
    </AuthCard>
  )
}

function InvalidInvitation() {
  return (
    <AuthCard title="This invitation doesn't work">
      <Notice tone="error">
        The link is invalid, has expired, or has already been used. If you've already activated your account, sign in.
        Otherwise ask the person who invited you to send a new one.
      </Notice>
      <p className="mt-4 text-sm">
        <Link to="/login" className="text-teal-700 hover:underline">
          Sign in
        </Link>
      </p>
    </AuthCard>
  )
}
