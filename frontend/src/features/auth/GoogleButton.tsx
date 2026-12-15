import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'

import { authApi } from '../../api/endpoints'
import type { GoogleProvider } from '../../api/types'
import { Button } from '../../components/ui'
import { googleRedirect, startGoogle, type GoogleIntent } from './google'

/** Google sign-in settings from the API; null while loading, when it's off, or when the call fails. */
export function useGoogleProvider(): GoogleProvider | null {
  const providers = useQuery({
    queryKey: ['auth', 'providers'],
    queryFn: authApi.providers,
    staleTime: Infinity,
    retry: false,
  })
  return providers.data?.google ?? null
}

/**
 * Sends the browser to Google. `intent` may be a function, so a form can check its fields first and return null to
 * stay on the page.
 */
export function GoogleButton({
  provider,
  intent,
  children,
  className,
}: {
  provider: GoogleProvider
  intent: GoogleIntent | (() => Promise<GoogleIntent | null>)
  children: string
  className?: string
}) {
  const [busy, setBusy] = useState(false)
  async function go() {
    setBusy(true)
    try {
      const resolved = typeof intent === 'function' ? await intent() : intent
      if (!resolved) return
      googleRedirect.go(await startGoogle(provider, resolved))
    } finally {
      setBusy(false)
    }
  }
  return (
    <Button type="button" className={className} busy={busy} onClick={() => void go()}>
      <GoogleMark />
      {children}
    </Button>
  )
}

/** Google's "G", as its brand guidelines ask for on sign-in buttons. */
function GoogleMark() {
  return (
    <svg viewBox="0 0 48 48" className="mr-2 h-4 w-4" aria-hidden="true">
      <path
        fill="#EA4335"
        d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"
      />
      <path
        fill="#4285F4"
        d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"
      />
      <path
        fill="#FBBC05"
        d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"
      />
      <path
        fill="#34A853"
        d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
      />
    </svg>
  )
}

/** "or" between a password form and the Google button. */
export function OrDivider() {
  return (
    <div className="flex items-center gap-3 text-xs text-slate-500" aria-hidden="true">
      <span className="h-px flex-1 bg-slate-200" />
      or
      <span className="h-px flex-1 bg-slate-200" />
    </div>
  )
}
