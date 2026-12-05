import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import { dashboardApi, loginResponse, mockApi, renderApp } from '../../test/appHarness'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const invalidToken = {
  status: 422,
  body: { type: 'https://ledger.example/problems/invalid-token', title: 'Invalid or expired link' },
}

describe('activation page', () => {
  it('checks the link first and pre-fills the name the inviter typed', async () => {
    let sent: unknown
    mockApi({
      'POST /auth/activate/check': (init) => {
        expect(JSON.parse(String(init?.body))).toEqual({ token: 'abc' })
        return { status: 200, body: { email: 'ivy@example.com', displayName: 'Ivy Invitee' } }
      },
      'POST /auth/activate': (init) => {
        sent = JSON.parse(String(init?.body))
        return { status: 200, body: loginResponse() }
      },
      ...dashboardApi,
    })
    renderApp('/activate?token=abc')
    const user = userEvent.setup()

    const name = await screen.findByLabelText('Your name')
    expect(name).toHaveValue('Ivy Invitee')
    expect(screen.getByText('ivy@example.com')).toBeInTheDocument()

    await user.clear(name)
    await user.type(name, 'Ivy Chosen')
    await user.type(screen.getByLabelText('Password', { exact: true }), 'a long passphrase')
    await user.type(screen.getByLabelText('Repeat the password'), 'a long passphrase')
    await user.click(screen.getByRole('button', { name: 'Activate account' }))

    await vi.waitFor(() =>
      expect(sent).toEqual({ token: 'abc', displayName: 'Ivy Chosen', password: 'a long passphrase' }),
    )
  })

  it('says a used link does not work before showing any form, and offers sign-in', async () => {
    mockApi({ 'POST /auth/activate/check': invalidToken })
    renderApp('/activate?token=used')

    expect(await screen.findByRole('heading', { name: "This invitation doesn't work" })).toBeInTheDocument()
    expect(screen.queryByLabelText('Your name')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Sign in' })).toHaveAttribute('href', '/login')
  })

  it('still shows the form when the check fails for another reason', async () => {
    mockApi({ 'POST /auth/activate/check': { status: 500, body: { title: 'Server error' } } })
    renderApp('/activate?token=abc')

    expect(await screen.findByLabelText('Your name')).toHaveValue('')
  })
})

describe('reset password page', () => {
  it('checks the link first and names the account', async () => {
    mockApi({ 'POST /auth/reset-password/check': { status: 200, body: { email: 'demo@ledger.local', displayName: 'Demo' } } })
    renderApp('/reset-password?token=abc')

    expect(await screen.findByLabelText('New password')).toBeInTheDocument()
    expect(screen.getByText('demo@ledger.local')).toBeInTheDocument()
  })

  it('says a used link does not work before showing the form', async () => {
    mockApi({ 'POST /auth/reset-password/check': invalidToken })
    renderApp('/reset-password?token=used')

    expect(await screen.findByRole('heading', { name: "This link doesn't work" })).toBeInTheDocument()
    expect(screen.queryByLabelText('New password')).not.toBeInTheDocument()
  })
})
