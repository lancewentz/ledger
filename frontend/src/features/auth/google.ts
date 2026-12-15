// Sign in with Google, browser side (DESIGN.md §5.4, v1.3): the authorization code flow with PKCE. Before leaving for
// Google we keep a random `state`, `nonce` and PKCE verifier in this tab's sessionStorage, with what the user was doing
// (signing in, accepting an invitation, connecting Google). The callback page checks `state` and hands the code,
// verifier and nonce to the API, which does the exchange with the client secret and checks the ID token.
// No Google script is loaded into the app.

import type { GoogleCode, GoogleProvider } from '../../api/types'

/** What the user was doing when they left for Google. */
export type GoogleIntent =
  | { kind: 'login' }
  | { kind: 'activate'; token: string; displayName: string }
  | { kind: 'connect' }

interface PendingGoogle {
  state: string
  nonce: string
  codeVerifier: string
  intent: GoogleIntent
  startedAt: number
}

export type GoogleCallback =
  | { ok: true; intent: GoogleIntent; google: GoogleCode }
  /** `cancelled`: the user backed out at Google. `invalid`: no matching start in this tab, wrong state, or too old. */
  | { ok: false; reason: 'cancelled' | 'invalid'; intent?: GoogleIntent }

const KEY = 'ledger.google'
/** Google's codes live a few minutes; a start older than this is not finished. */
const MAX_AGE_MS = 10 * 60 * 1000

/** Where the browser goes; replaced in tests (jsdom can't navigate). */
export const googleRedirect = {
  go: (url: string) => window.location.assign(url),
}

export function base64Url(bytes: Uint8Array): string {
  let binary = ''
  for (const b of bytes) binary += String.fromCharCode(b)
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

/** 32 random bytes, base64url: 43 characters, a valid PKCE verifier (RFC 7636 §4.1). */
export function randomToken(): string {
  return base64Url(crypto.getRandomValues(new Uint8Array(32)))
}

/** The S256 code challenge for a verifier (RFC 7636 §4.2). */
export async function pkceChallenge(verifier: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))
  return base64Url(new Uint8Array(digest))
}

export function authorizationUrl(
  provider: GoogleProvider,
  params: { state: string; nonce: string; codeChallenge: string },
): string {
  const url = new URL(provider.authorizationUri)
  url.searchParams.set('client_id', provider.clientId)
  url.searchParams.set('redirect_uri', provider.redirectUri)
  url.searchParams.set('response_type', 'code')
  url.searchParams.set('scope', 'openid email profile')
  url.searchParams.set('state', params.state)
  url.searchParams.set('nonce', params.nonce)
  url.searchParams.set('code_challenge', params.codeChallenge)
  url.searchParams.set('code_challenge_method', 'S256')
  url.searchParams.set('prompt', 'select_account')
  return url.toString()
}

/** Remembers a new start in this tab and returns the Google URL to send the browser to. */
export async function startGoogle(
  provider: GoogleProvider,
  intent: GoogleIntent,
  now: number = Date.now(),
  storage: Storage = sessionStorage,
): Promise<string> {
  const pending: PendingGoogle = {
    state: randomToken(),
    nonce: randomToken(),
    codeVerifier: randomToken(),
    intent,
    startedAt: now,
  }
  storage.setItem(KEY, JSON.stringify(pending))
  return authorizationUrl(provider, {
    state: pending.state,
    nonce: pending.nonce,
    codeChallenge: await pkceChallenge(pending.codeVerifier),
  })
}

/**
 * Reads Google's answer on the callback page against the start kept in this tab. Doesn't remove the start (a re-render
 * may read it again); call {@link clearGoogle} once the page has used it.
 */
export function readGoogleCallback(
  search: URLSearchParams,
  now: number = Date.now(),
  storage: Storage = sessionStorage,
): GoogleCallback {
  const pending = loadPending(storage)
  const intent = pending?.intent
  if (search.get('error')) return { ok: false, reason: 'cancelled', intent }
  const code = search.get('code')
  if (!pending || !code || search.get('state') !== pending.state || now - pending.startedAt > MAX_AGE_MS)
    return { ok: false, reason: 'invalid', intent }
  return { ok: true, intent: pending.intent, google: { code, codeVerifier: pending.codeVerifier, nonce: pending.nonce } }
}

export function clearGoogle(storage: Storage = sessionStorage): void {
  try {
    storage.removeItem(KEY)
  } catch {
    // ignore
  }
}

function loadPending(storage: Storage): PendingGoogle | null {
  try {
    const raw = storage.getItem(KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<PendingGoogle>
    if (
      typeof parsed.state !== 'string' ||
      typeof parsed.nonce !== 'string' ||
      typeof parsed.codeVerifier !== 'string' ||
      typeof parsed.startedAt !== 'number' ||
      !isIntent(parsed.intent)
    )
      return null
    return parsed as PendingGoogle
  } catch {
    return null
  }
}

function isIntent(value: unknown): value is GoogleIntent {
  if (typeof value !== 'object' || value === null) return false
  const v = value as Record<string, unknown>
  if (v.kind === 'login' || v.kind === 'connect') return true
  return v.kind === 'activate' && typeof v.token === 'string' && typeof v.displayName === 'string'
}
