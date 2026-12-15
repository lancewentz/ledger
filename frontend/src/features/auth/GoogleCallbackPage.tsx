import { useMutation } from '@tanstack/react-query'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router'

import { isApiError } from '../../api/client'
import { authApi } from '../../api/endpoints'
import type { GoogleCode } from '../../api/types'
import { errorMessage } from '../../components/errors'
import { Button, Loading, Notice, PasswordField } from '../../components/ui'
import { useAuth } from './AuthContext'
import { AuthCard } from './AuthCard'
import { clearGoogle, readGoogleCallback, type GoogleIntent } from './google'

/**
 * `/auth/google/callback`: where Google sends the browser back (DESIGN.md §8.1, v1.3). Checks `state` against the start
 * kept in this tab, removes the code from the address bar, and finishes what the user was doing: signing in, accepting
 * an invitation, or connecting Google to their account (which asks for the current password here, so it never has to
 * survive the trip to Google).
 */
export function GoogleCallbackPage() {
  const location = useLocation()
  const navigate = useNavigate()
  // Read once: the address bar is cleaned right after, and the start is cleared when the page is done with it.
  const [callback] = useState(() => readGoogleCallback(new URLSearchParams(location.search)))

  useEffect(() => {
    if (location.search) navigate(location.pathname, { replace: true })
  }, [location.pathname, location.search, navigate])

  if (!callback.ok) {
    clearGoogle()
    return (
      <AuthCard title={callback.reason === 'cancelled' ? 'Google sign-in cancelled' : "Google sign-in didn't finish"}>
        <Notice tone={callback.reason === 'cancelled' ? 'info' : 'error'}>
          {callback.reason === 'cancelled'
            ? 'Nothing was changed.'
            : 'This sign-in was started in another tab, took too long, or was already used. Please start again.'}
        </Notice>
        <BackLink intent={callback.intent} />
      </AuthCard>
    )
  }
  if (callback.intent.kind === 'connect') return <ConnectGoogle google={callback.google} />
  return <SignInWithGoogle intent={callback.intent} google={callback.google} />
}

/** Signing in, or accepting an invitation: runs at once. */
function SignInWithGoogle({
  intent,
  google,
}: {
  intent: Exclude<GoogleIntent, { kind: 'connect' }>
  google: GoogleCode
}) {
  const navigate = useNavigate()
  const { signIn } = useAuth()
  const finish = useMutation({
    mutationFn: () =>
      intent.kind === 'activate'
        ? authApi.activateWithGoogle(intent.token, intent.displayName, google)
        : authApi.googleLogin(google),
    onSuccess: (session) => {
      signIn(session)
      navigate('/', { replace: true })
    },
    onSettled: () => clearGoogle(),
  })
  const started = useRef(false)
  useEffect(() => {
    // Once only: a code works once, and development mode runs effects twice.
    if (started.current) return
    started.current = true
    finish.mutate()
  }, [finish])

  if (!finish.error) {
    return (
      <AuthCard title="Signing in with Google">
        <Loading label="Finishing sign-in…" />
      </AuthCard>
    )
  }
  return (
    <AuthCard title="Google sign-in didn't work">
      <Notice tone="error">{problemText(finish.error)}</Notice>
      <BackLink intent={intent} />
    </AuthCard>
  )
}

/** Connecting Google from My account: needs the current password (A10). */
function ConnectGoogle({ google }: { google: GoogleCode }) {
  const navigate = useNavigate()
  const { state, refresh } = useAuth()
  const [password, setPassword] = useState('')
  const [missing, setMissing] = useState(false)
  const connect = useMutation({
    mutationFn: () => authApi.connectGoogle(google, password),
    onSuccess: async () => {
      clearGoogle()
      await refresh()
      navigate('/account', { replace: true, state: { notice: 'Google is connected. You can now sign in with it.' } })
    },
    onError: (error) => {
      // A wrong password can be retried with the same code; anything else ends this attempt.
      if (!isApiError(error, 'wrong-password')) clearGoogle()
    },
  })

  if (state.status === 'loading') {
    return (
      <AuthCard title="Connect Google">
        <Loading />
      </AuthCard>
    )
  }
  if (state.status !== 'authenticated') {
    clearGoogle()
    return (
      <AuthCard title="Connect Google">
        <Notice tone="error">Your session has ended. Sign in, then connect Google from your account page.</Notice>
        <BackLink intent={{ kind: 'login' }} />
      </AuthCard>
    )
  }

  const retryable = !connect.error || isApiError(connect.error, 'wrong-password')
  function submit(e: FormEvent) {
    e.preventDefault()
    if (!password) {
      setMissing(true)
      return
    }
    connect.mutate()
  }
  return (
    <AuthCard title="Connect Google">
      {retryable ? (
        <form onSubmit={submit} className="space-y-4" noValidate>
          <p className="text-sm text-slate-600">
            Enter your Ledger password to connect this Google account to{' '}
            <span className="font-medium text-slate-900">{state.user.email}</span>.
          </p>
          <PasswordField
            label="Current password"
            autoComplete="current-password"
            autoFocus
            value={password}
            onChange={(e) => {
              setPassword(e.target.value)
              setMissing(false)
            }}
            error={
              missing
                ? 'Enter your current password.'
                : isApiError(connect.error, 'wrong-password')
                  ? 'The current password is wrong.'
                  : undefined
            }
          />
          <Button type="submit" variant="primary" className="w-full" busy={connect.isPending}>
            Connect Google
          </Button>
          <p className="text-center text-sm">
            <Link to="/account" className="text-teal-700 hover:underline" onClick={() => clearGoogle()}>
              Cancel
            </Link>
          </p>
        </form>
      ) : (
        <>
          <Notice tone="error">{problemText(connect.error)}</Notice>
          <BackLink intent={{ kind: 'connect' }} />
        </>
      )}
    </AuthCard>
  )
}

function problemText(error: unknown): string {
  if (isApiError(error, 'google-sign-in-failed')) return 'Google sign-in could not be completed. Please try again.'
  if (isApiError(error, 'invalid-credentials')) return 'This account cannot sign in. Ask an administrator.'
  if (isApiError(error, 'invalid-token'))
    return 'The invitation is invalid, has expired, or has already been used. If you have already activated your account, sign in.'
  // google-not-linked and google-already-linked explain themselves.
  return errorMessage(error)
}

function BackLink({ intent }: { intent?: GoogleIntent }) {
  const target =
    intent?.kind === 'activate'
      ? { to: `/activate?token=${encodeURIComponent(intent.token)}`, label: 'Back to the invitation' }
      : intent?.kind === 'connect'
        ? { to: '/account', label: 'Back to your account' }
        : { to: '/login', label: 'Back to sign in' }
  return (
    <p className="mt-4 text-sm">
      <Link to={target.to} className="text-teal-700 hover:underline">
        {target.label}
      </Link>
    </p>
  )
}
