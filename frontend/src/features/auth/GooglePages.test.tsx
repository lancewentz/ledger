import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import type { GoogleProvider, MeResponse } from '../../api/types'
import { dashboardApi, demoMe, loginResponse, mockApi, renderApp, storeSession } from '../../test/appHarness'
import { googleRedirect, startGoogle, type GoogleIntent } from './google'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const provider: GoogleProvider = {
  clientId: 'client-1.apps.googleusercontent.com',
  authorizationUri: 'https://accounts.google.com/o/oauth2/v2/auth',
  redirectUri: 'http://localhost:3000/auth/google/callback',
}
const googleOn = { 'GET /auth/providers': { status: 200, body: { google: provider } } }
const googleOff = { 'GET /auth/providers': { status: 200, body: { google: null } } }

const problem = (status: number, slug: string, detail?: string) => ({
  status,
  body: { type: `https://ledger.example/problems/${slug}`, title: slug, detail },
})

/** Starts a Google flow the way a button would, and returns the callback path Google would send back to. */
async function returnFromGoogle(intent: GoogleIntent, code = 'the-code') {
  const url = new URL(await startGoogle(provider, intent))
  return `/auth/google/callback?code=${code}&state=${url.searchParams.get('state')}`
}

function body(init: RequestInit | undefined) {
  return JSON.parse(String(init?.body)) as Record<string, string>
}

function stubRedirect() {
  return vi.spyOn(googleRedirect, 'go').mockImplementation(() => {})
}

describe('login page', () => {
  it('offers Google when the server has it on, and sends the browser to Google', async () => {
    mockApi(googleOn)
    const go = stubRedirect()
    renderApp('/login')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Sign in with Google' }))

    await vi.waitFor(() => expect(go).toHaveBeenCalledOnce())
    const url = new URL(go.mock.calls[0]![0])
    expect(url.hostname).toBe('accounts.google.com')
    expect(url.searchParams.get('redirect_uri')).toBe(provider.redirectUri)
    expect(url.searchParams.get('code_challenge_method')).toBe('S256')
  })

  it('shows no Google button when it is off', async () => {
    mockApi(googleOff)
    renderApp('/login')
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    await vi.waitFor(() => expect(screen.queryByRole('button', { name: 'Sign in with Google' })).toBeNull())
  })
})

describe('Google callback', () => {
  it('signs in with the code, verifier and nonce, and clears the code from the address bar', async () => {
    let sent: Record<string, string> | undefined
    mockApi({
      'POST /auth/google/login': (init) => {
        sent = body(init)
        return { status: 200, body: loginResponse() }
      },
      ...dashboardApi,
    })
    const router = renderApp(await returnFromGoogle({ kind: 'login' }))

    expect(await screen.findByRole('heading', { name: 'Demo Company' })).toBeInTheDocument()
    expect(sent?.code).toBe('the-code')
    expect(sent?.codeVerifier).toMatch(/^[A-Za-z0-9_-]{43}$/)
    expect(sent?.nonce).toMatch(/^[A-Za-z0-9_-]{43}$/)
    expect(router.state.location.search).toBe('')
    expect(sessionStorage.getItem('ledger.google')).toBeNull()
  })

  it('explains an unlinked Google account and links back to sign in', async () => {
    mockApi({
      'POST /auth/google/login': problem(
        401,
        'google-not-linked',
        'No Ledger account is connected to this Google account. Sign in with your password and connect Google under My account.',
      ),
    })
    renderApp(await returnFromGoogle({ kind: 'login' }))

    expect(await screen.findByText(/No Ledger account is connected to this Google account/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to sign in' })).toHaveAttribute('href', '/login')
  })

  it('refuses a callback whose state does not match this tab', async () => {
    await startGoogle(provider, { kind: 'login' })
    const fetchMock = mockApi({})
    renderApp('/auth/google/callback?code=c&state=forged')

    expect(await screen.findByRole('heading', { name: "Google sign-in didn't finish" })).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalledWith(expect.stringContaining('/auth/google/login'), expect.anything())
  })

  it('says nothing changed when the user cancelled at Google', async () => {
    const url = new URL(await startGoogle(provider, { kind: 'login' }))
    mockApi({})
    renderApp(`/auth/google/callback?error=access_denied&state=${url.searchParams.get('state')}`)
    expect(await screen.findByRole('heading', { name: 'Google sign-in cancelled' })).toBeInTheDocument()
  })

  it('accepts an invitation with Google', async () => {
    let sent: Record<string, string> | undefined
    mockApi({
      'POST /auth/activate/google': (init) => {
        sent = body(init)
        return { status: 200, body: loginResponse() }
      },
      ...dashboardApi,
    })
    renderApp(await returnFromGoogle({ kind: 'activate', token: 'invite-1', displayName: 'Ivy' }))

    expect(await screen.findByRole('heading', { name: 'Demo Company' })).toBeInTheDocument()
    expect(sent).toMatchObject({ token: 'invite-1', displayName: 'Ivy', code: 'the-code' })
  })

  it('connects Google after asking for the current password, which can be retried', async () => {
    storeSession()
    const connected: MeResponse = { ...demoMe, user: { ...demoMe.user, googleConnected: true } }
    let me = demoMe
    const passwords: string[] = []
    mockApi({
      'GET /auth/me': () => ({ status: 200, body: me }),
      'POST /auth/google/connect': (init) => {
        const sent = body(init)
        passwords.push(sent.currentPassword!)
        if (sent.currentPassword !== 'demo1234') return problem(422, 'wrong-password')
        me = connected
        return { status: 200, body: connected }
      },
      ...googleOn,
    })
    const router = renderApp(await returnFromGoogle({ kind: 'connect' }))
    const user = userEvent.setup()

    const password = await screen.findByLabelText('Current password')
    expect(screen.getByText('demo@ledger.local')).toBeInTheDocument()
    await user.type(password, 'wrong')
    await user.click(screen.getByRole('button', { name: 'Connect Google' }))
    expect(await screen.findByText('The current password is wrong.')).toBeInTheDocument()

    await user.clear(password)
    await user.type(password, 'demo1234')
    await user.click(screen.getByRole('button', { name: 'Connect Google' }))

    expect(await screen.findByText('Google is connected. You can now sign in with it.')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/account')
    expect(passwords).toEqual(['wrong', 'demo1234'])
  })
})

describe('activation page', () => {
  it('checks the name, then goes to Google with the invitation remembered', async () => {
    mockApi({
      'POST /auth/activate/check': { status: 200, body: { email: 'ivy@example.com', displayName: '' } },
      ...googleOn,
    })
    const go = stubRedirect()
    renderApp('/activate?token=invite-1')
    const user = userEvent.setup()

    const button = await screen.findByRole('button', { name: 'Continue with Google' })
    await user.click(button)
    expect(await screen.findByText('Enter your name.')).toBeInTheDocument()
    expect(go).not.toHaveBeenCalled()

    await user.type(screen.getByLabelText('Your name'), ' Ivy ')
    await user.click(button)

    await vi.waitFor(() => expect(go).toHaveBeenCalledOnce())
    const stored = JSON.parse(sessionStorage.getItem('ledger.google')!) as { intent: GoogleIntent }
    expect(stored.intent).toEqual({ kind: 'activate', token: 'invite-1', displayName: 'Ivy' })
  })
})

describe('my account', () => {
  it('disconnects Google with the current password and keeps the session with the new token', async () => {
    storeSession()
    let me: MeResponse = { ...demoMe, user: { ...demoMe.user, googleConnected: true } }
    let disconnected = false
    mockApi({
      'GET /auth/me': () => ({ status: 200, body: me }),
      'POST /auth/google/disconnect': (init) => {
        expect(body(init)).toEqual({ currentPassword: 'demo1234' })
        disconnected = true
        me = demoMe
        return { status: 200, body: { token: 'token-2', expiresAt: new Date(Date.now() + 3_600_000).toISOString() } }
      },
      ...googleOn,
    })
    renderApp('/account')
    const user = userEvent.setup()

    const disconnect = await screen.findByRole('button', { name: 'Disconnect Google' })
    // Two "Current password" fields: the change-password form's and this one's (the last).
    const fields = screen.getAllByLabelText('Current password')
    await user.type(fields[fields.length - 1]!, 'demo1234')
    await user.click(disconnect)

    expect(await screen.findByRole('button', { name: 'Connect Google' })).toBeInTheDocument()
    expect(disconnected).toBe(true)
    expect(JSON.parse(sessionStorage.getItem('ledger.session')!)).toMatchObject({ token: 'token-2' })
  })

  it('tells a Google-only user how to set a password and that Google stays connected', async () => {
    storeSession()
    const googleOnly: MeResponse = { ...demoMe, user: { ...demoMe.user, hasPassword: false, googleConnected: true } }
    mockApi({ 'GET /auth/me': { status: 200, body: googleOnly }, ...googleOn })
    renderApp('/account')

    expect(await screen.findByText(/You sign in with Google and have no password/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Forgot password' })).toHaveAttribute('href', '/forgot-password')
    expect(screen.queryByRole('button', { name: 'Change password' })).toBeNull()
    expect(await screen.findByText(/can't be disconnected until you set a password/)).toBeInTheDocument()
  })
})
