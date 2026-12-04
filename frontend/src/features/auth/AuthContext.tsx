import { useQueryClient } from '@tanstack/react-query'
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'

import { setToken, setUnauthorizedHandler } from '../../api/client'
import { authApi } from '../../api/endpoints'
import type { MeResponse, MyBusiness, TokenResponse, User } from '../../api/types'
import { clearSession, loadSession, saveSession } from './session'

export type SessionEndReason = 'logout' | 'expired'

type AuthState =
  | { status: 'loading' }
  /** `userId` is who was signed in when the session ended, so only they are sent back to where they were. */
  | { status: 'anonymous'; ended?: SessionEndReason; userId?: number }
  | { status: 'authenticated'; user: User; businesses: MyBusiness[]; expiresAt: string }

interface AuthContextValue {
  state: AuthState
  /** Starts a session from a login or activation response. */
  signIn: (session: MeResponse & TokenResponse) => void
  /** Swaps in a new token, e.g. after a password change invalidated the old one. */
  replaceToken: (token: TokenResponse) => void
  /** Re-reads the user and their businesses, after a change that may affect them. */
  refresh: () => Promise<void>
  signOut: (reason?: SessionEndReason) => void
}

const AuthContext = createContext<AuthContextValue | null>(null)

/** setTimeout can't wait longer than about 24.8 days. */
const MAX_TIMER_MS = 2_147_483_647

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  // With no stored session there is nothing to check, so start signed out rather than loading.
  const [state, setState] = useState<AuthState>(() => (loadSession() ? { status: 'loading' } : { status: 'anonymous' }))
  const expiryTimer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)

  const signOut = useCallback(
    (reason: SessionEndReason = 'logout') => {
      clearTimeout(expiryTimer.current)
      setToken(null)
      clearSession()
      queryClient.clear()
      setState((s) => ({
        status: 'anonymous',
        ended: reason,
        userId: s.status === 'authenticated' ? s.user.id : undefined,
      }))
    },
    [queryClient],
  )

  const startTimer = useCallback(
    (expiresAt: string) => {
      clearTimeout(expiryTimer.current)
      const ms = Math.min(new Date(expiresAt).getTime() - Date.now(), MAX_TIMER_MS)
      expiryTimer.current = setTimeout(() => signOut('expired'), Math.max(ms, 0))
    },
    [signOut],
  )

  const signIn = useCallback(
    (session: MeResponse & TokenResponse) => {
      setToken(session.token)
      saveSession({ token: session.token, expiresAt: session.expiresAt })
      queryClient.clear()
      startTimer(session.expiresAt)
      setState({
        status: 'authenticated',
        user: session.user,
        businesses: session.businesses,
        expiresAt: session.expiresAt,
      })
    },
    [queryClient, startTimer],
  )

  const replaceToken = useCallback(
    (token: TokenResponse) => {
      setToken(token.token)
      saveSession(token)
      startTimer(token.expiresAt)
      setState((s) => (s.status === 'authenticated' ? { ...s, expiresAt: token.expiresAt } : s))
    },
    [startTimer],
  )

  const refresh = useCallback(async () => {
    const me = await authApi.me()
    setState((s) => (s.status === 'authenticated' ? { ...s, user: me.user, businesses: me.businesses } : s))
  }, [])

  // Any 401 on an authenticated request ends the session (expired, password changed elsewhere, deactivated).
  useEffect(() => {
    setUnauthorizedHandler(() => signOut('expired'))
    return () => setUnauthorizedHandler(null)
  }, [signOut])

  // On page load: restore the tab's token, if any, and check it with /auth/me.
  useEffect(() => {
    const stored = loadSession()
    if (!stored) return // the initial state is already anonymous
    setToken(stored.token)
    let cancelled = false
    authApi
      .me()
      .then((me) => {
        if (cancelled) return
        startTimer(stored.expiresAt)
        setState({ status: 'authenticated', user: me.user, businesses: me.businesses, expiresAt: stored.expiresAt })
      })
      .catch(() => {
        if (cancelled) return
        setToken(null)
        clearSession()
        setState({ status: 'anonymous' })
      })
    return () => {
      cancelled = true
    }
  }, [startTimer])

  useEffect(() => () => clearTimeout(expiryTimer.current), [])

  const value = useMemo(
    () => ({ state, signIn, replaceToken, refresh, signOut }),
    [state, signIn, replaceToken, refresh, signOut],
  )
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider')
  return ctx
}

/** The signed-in user; only for pages behind RequireAuth. */
export function useSession(): { user: User; businesses: MyBusiness[] } {
  const { state } = useAuth()
  if (state.status !== 'authenticated') throw new Error('useSession needs a signed-in user')
  return { user: state.user, businesses: state.businesses }
}
