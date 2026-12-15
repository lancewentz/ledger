import { describe, expect, it } from 'vitest'

import type { GoogleProvider } from '../../api/types'
import { authorizationUrl, base64Url, clearGoogle, pkceChallenge, randomToken, readGoogleCallback, startGoogle } from './google'

const provider: GoogleProvider = {
  clientId: 'client-1.apps.googleusercontent.com',
  authorizationUri: 'https://accounts.google.com/o/oauth2/v2/auth',
  redirectUri: 'http://localhost:3000/auth/google/callback',
}

const T0 = Date.parse('2026-12-14T10:00:00Z')

/** Starts a flow and returns the `state` it sent to Google. */
async function start(intent: Parameters<typeof startGoogle>[1] = { kind: 'login' }) {
  const url = new URL(await startGoogle(provider, intent, T0))
  return { url, state: url.searchParams.get('state')! }
}

describe('PKCE and random values', () => {
  it('computes the S256 challenge of the RFC 7636 example', async () => {
    expect(await pkceChallenge('dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk')).toBe(
      'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM',
    )
  })

  it('encodes base64url without padding', () => {
    expect(base64Url(new Uint8Array([251, 255, 191]))).toBe('-_-_')
    expect(base64Url(new Uint8Array([1]))).toBe('AQ')
  })

  it('makes 43-character verifiers that differ every time', () => {
    const a = randomToken()
    expect(a).toMatch(/^[A-Za-z0-9_-]{43}$/)
    expect(randomToken()).not.toBe(a)
  })
})

describe('the Google URL', () => {
  it('asks for a code with PKCE, state and nonce, at the redirect URI the server gave', () => {
    const url = new URL(authorizationUrl(provider, { state: 's', nonce: 'n', codeChallenge: 'c' }))
    expect(url.origin + url.pathname).toBe(provider.authorizationUri)
    expect(Object.fromEntries(url.searchParams)).toEqual({
      client_id: provider.clientId,
      redirect_uri: provider.redirectUri,
      response_type: 'code',
      scope: 'openid email profile',
      state: 's',
      nonce: 'n',
      code_challenge: 'c',
      code_challenge_method: 'S256',
      prompt: 'select_account',
    })
  })
})

describe('start and callback', () => {
  it('hands back the code, the verifier behind the challenge, and the nonce sent to Google', async () => {
    const { url, state } = await start({ kind: 'activate', token: 'invite-1', displayName: 'Ivy' })

    const result = readGoogleCallback(new URLSearchParams({ code: 'the-code', state }), T0 + 60_000)

    expect(result.ok).toBe(true)
    if (!result.ok) return
    expect(result.intent).toEqual({ kind: 'activate', token: 'invite-1', displayName: 'Ivy' })
    expect(result.google.code).toBe('the-code')
    expect(result.google.nonce).toBe(url.searchParams.get('nonce'))
    expect(await pkceChallenge(result.google.codeVerifier)).toBe(url.searchParams.get('code_challenge'))
  })

  it('rejects another state (login CSRF)', async () => {
    await start()
    expect(readGoogleCallback(new URLSearchParams({ code: 'c', state: 'forged' }), T0)).toEqual({
      ok: false,
      reason: 'invalid',
      intent: { kind: 'login' },
    })
  })

  it('rejects a callback with no start in this tab, or a start that is too old', async () => {
    expect(readGoogleCallback(new URLSearchParams({ code: 'c', state: 's' }), T0)).toEqual({
      ok: false,
      reason: 'invalid',
    })
    const { state } = await start()
    expect(readGoogleCallback(new URLSearchParams({ code: 'c', state }), T0 + 11 * 60_000).ok).toBe(false)
  })

  it('reports a user who backed out at Google as cancelled', async () => {
    const { state } = await start({ kind: 'connect' })
    expect(readGoogleCallback(new URLSearchParams({ error: 'access_denied', state }), T0)).toEqual({
      ok: false,
      reason: 'cancelled',
      intent: { kind: 'connect' },
    })
  })

  it('ignores a damaged start and forgets it when cleared', async () => {
    sessionStorage.setItem('ledger.google', '{"state": 1}')
    expect(readGoogleCallback(new URLSearchParams({ code: 'c', state: '1' }), T0).ok).toBe(false)

    const { state } = await start()
    clearGoogle()
    expect(readGoogleCallback(new URLSearchParams({ code: 'c', state }), T0).ok).toBe(false)
  })
})
