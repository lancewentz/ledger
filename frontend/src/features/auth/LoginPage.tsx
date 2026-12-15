import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link, Navigate, useLocation } from 'react-router'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { authApi } from '../../api/endpoints'
import { errorMessage } from '../../components/errors'
import { Button, Notice, PasswordField, TextField } from '../../components/ui'
import { useAuth, type SessionEndReason } from './AuthContext'
import { AuthCard } from './AuthCard'
import { GoogleButton, OrDivider, useGoogleProvider } from './GoogleButton'

const schema = z.object({
  email: z.string().trim().min(1, 'Enter your email.'),
  password: z.string().min(1, 'Enter your password.'),
})
type Values = z.infer<typeof schema>

interface LocationState {
  from?: string
  /** Set when a session expired: `from` is only for that user, not for someone else signing in. */
  forUser?: number
  ended?: SessionEndReason
  message?: string
}

export function LoginPage() {
  const { state, signIn } = useAuth()
  const location = useLocation()
  const locationState = (location.state ?? {}) as LocationState
  const { register, handleSubmit, formState } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { email: '', password: '' },
  })
  const login = useMutation({
    mutationFn: (v: Values) => authApi.login(v.email, v.password),
    onSuccess: signIn,
  })
  const google = useGoogleProvider()

  if (state.status === 'authenticated') {
    const { from, forUser } = locationState
    const back = from && (forUser === undefined || forUser === state.user.id) ? from : '/'
    return <Navigate to={back} replace />
  }

  const ended = state.status === 'anonymous' ? (state.ended ?? locationState.ended) : undefined

  return (
    <AuthCard title="Sign in">
      <form onSubmit={handleSubmit((v) => login.mutate(v))} className="space-y-4" noValidate>
        {locationState.message && <Notice tone="success">{locationState.message}</Notice>}
        {ended === 'expired' && !login.error && <Notice>Your session has ended. Please sign in again.</Notice>}
        {login.error && (
          <Notice tone="error">
            {isApiError(login.error, 401) ? 'Wrong email or password.' : errorMessage(login.error)}
          </Notice>
        )}
        <TextField
          label="Email"
          type="email"
          autoComplete="username"
          autoFocus
          error={formState.errors.email?.message}
          {...register('email')}
        />
        <PasswordField
          label="Password"
          autoComplete="current-password"
          error={formState.errors.password?.message}
          {...register('password')}
        />
        <Button type="submit" variant="primary" className="w-full" busy={login.isPending}>
          Sign in
        </Button>
        <p className="text-center text-sm">
          <Link to="/forgot-password" className="text-teal-700 hover:underline">
            Forgot password?
          </Link>
        </p>
      </form>
      {google && (
        <div className="mt-4 space-y-4">
          <OrDivider />
          <GoogleButton provider={google} intent={{ kind: 'login' }} className="w-full">
            Sign in with Google
          </GoogleButton>
        </div>
      )}
    </AuthCard>
  )
}
