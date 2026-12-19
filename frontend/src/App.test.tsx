import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { getToken, setToken } from './api/client'
import { dashboardApi, demoMe, loginResponse, mockApi, renderApp, storeSession } from './test/appHarness'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

describe('signing in', () => {
  it('sends a signed-out visitor to the login page and back to where they were going', async () => {
    const fetchMock = mockApi({
      'POST /auth/login': (init) => {
        const body = JSON.parse(String(init?.body)) as { password: string }
        return body.password === 'demo1234'
          ? { status: 200, body: loginResponse() }
          : { status: 401, body: { title: 'Authentication required' } }
      },
      ...dashboardApi,
    })
    const router = renderApp('/b/7')
    const user = userEvent.setup()

    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    await user.type(screen.getByLabelText('Email'), 'demo@ledger.local')
    await user.type(screen.getByLabelText('Password'), 'wrong')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Wrong email or password.')).toBeInTheDocument()

    await user.clear(screen.getByLabelText('Password'))
    await user.type(screen.getByLabelText('Password'), 'demo1234')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('heading', { name: 'Demo Company' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/b/7')
    expect(await screen.findByText('12,000.00')).toBeInTheDocument() // cash: the CASH account only
    // Rendered twice: the phone list and the wider-screen table (CSS shows one).
    expect(await screen.findAllByText('Consulting invoice')).toHaveLength(2)
    expect(getToken()).toBe('token-1')
    // Every business call carried the token.
    const businessCall = fetchMock.mock.calls.find(([url]) => String(url).includes('/businesses/7/'))
    expect(businessCall).toBeDefined()
    expect((businessCall![1]?.headers as Record<string, string> | undefined)?.Authorization).toBe('Bearer token-1')
  })

  it('restores the tab session on reload by checking /auth/me', async () => {
    storeSession('stored-token')
    mockApi({ 'GET /auth/me': { status: 200, body: demoMe }, ...dashboardApi })
    renderApp('/')
    // One business: straight to it.
    expect(await screen.findByRole('heading', { name: 'Demo Company' })).toBeInTheDocument()
    expect(getToken()).toBe('stored-token')
  })

  it('drops a stored token that the server no longer accepts', async () => {
    storeSession('revoked')
    mockApi({ 'GET /auth/me': { status: 401, body: { title: 'Authentication required' } } })
    renderApp('/')
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(sessionStorage.getItem('ledger.session')).toBeNull()
  })

  it('signs out when a request is rejected with 401 mid-session', async () => {
    storeSession()
    mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      ...dashboardApi,
      'GET /businesses/7/journal-entries': { status: 401, body: { title: 'Authentication required' } },
    })
    renderApp('/b/7')
    expect(await screen.findByText('Your session has ended. Please sign in again.')).toBeInTheDocument()
    expect(getToken()).toBeNull()
  })

  it('does not send the next user to the page someone signed out from', async () => {
    storeSession()
    const admin = { user: { ...demoMe.user, id: 2, systemAdmin: true }, businesses: [] }
    mockApi({
      'GET /auth/me': { status: 200, body: admin },
      'GET /admin/businesses': { status: 200, body: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } },
      'POST /auth/login': { status: 200, body: loginResponse() },
      ...dashboardApi,
    })
    const router = renderApp('/admin/businesses')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    await user.type(screen.getByLabelText('Email'), 'demo@ledger.local')
    await user.type(screen.getByLabelText('Password'), 'demo1234')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('heading', { name: 'Demo Company' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/b/7')
  })

  it('after an expired session, sends only the same user back to where they were', async () => {
    storeSession()
    const admin = { user: { ...demoMe.user, id: 2, systemAdmin: true }, businesses: [] }
    mockApi({
      'GET /auth/me': { status: 200, body: admin },
      'GET /admin/users': { status: 401, body: { title: 'Authentication required' } },
      'POST /auth/login': { status: 200, body: loginResponse() },
      ...dashboardApi,
    })
    const router = renderApp('/admin/users')
    const user = userEvent.setup()

    expect(await screen.findByText('Your session has ended. Please sign in again.')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Email'), 'demo@ledger.local')
    await user.type(screen.getByLabelText('Password'), 'demo1234')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('heading', { name: 'Demo Company' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/b/7')
  })
})

describe('routing by role and business', () => {
  it('shows a picker for a user with several businesses', async () => {
    storeSession()
    mockApi({
      'GET /auth/me': {
        status: 200,
        body: {
          ...demoMe,
          businesses: [
            ...demoMe.businesses,
            { id: 8, name: 'Second Company', status: 'SUSPENDED', role: 'USER' },
          ],
        },
      },
    })
    renderApp('/')
    expect(await screen.findByRole('heading', { name: 'Choose a business' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Demo Company/ })).toHaveAttribute('href', '/b/7')
    expect(screen.getByRole('link', { name: /Second Company/ })).toHaveTextContent('Suspended')
  })

  it('shows the suspended page instead of a suspended business', async () => {
    storeSession()
    mockApi({
      'GET /auth/me': {
        status: 200,
        body: { ...demoMe, businesses: [{ id: 7, name: 'Demo Company', status: 'SUSPENDED', role: 'USER' }] },
      },
    })
    renderApp('/b/7/accounts')
    expect(await screen.findByRole('heading', { name: 'This business is suspended' })).toBeInTheDocument()
  })

  it('switches to the suspended page when the server says business-suspended', async () => {
    storeSession()
    let suspended = false
    mockApi({
      'GET /auth/me': () => ({
        status: 200,
        body: suspended
          ? { ...demoMe, businesses: [{ ...demoMe.businesses[0], status: 'SUSPENDED' }] }
          : demoMe,
      }),
      'GET /businesses/7/members': () => {
        suspended = true
        return {
          status: 403,
          body: { type: 'https://ledger.example/problems/business-suspended', title: 'Business suspended' },
        }
      },
    })
    renderApp('/b/7/members')
    expect(await screen.findByRole('heading', { name: 'This business is suspended' })).toBeInTheDocument()
  })

  it("says not found for a business the user isn't a member of", async () => {
    storeSession()
    mockApi({ 'GET /auth/me': { status: 200, body: demoMe } })
    renderApp('/b/99')
    expect(await screen.findByText("This business doesn't exist, or you aren't a member of it.")).toBeInTheDocument()
  })

  it('sends a system admin to the admin pages and keeps normal users out of them', async () => {
    storeSession()
    const admin = { user: { ...demoMe.user, id: 2, systemAdmin: true }, businesses: [] }
    mockApi({
      'GET /auth/me': { status: 200, body: admin },
      'GET /admin/businesses': {
        status: 200,
        body: {
          content: [
            { id: 7, name: 'Demo Company', status: 'ACTIVE', memberCount: 3, createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-01T00:00:00Z' },
          ],
          page: 0,
          size: 20,
          totalElements: 1,
          totalPages: 1,
        },
      },
    })
    const router = renderApp('/')
    expect(await screen.findByRole('heading', { name: 'Businesses' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin/businesses')
    expect(await screen.findByRole('link', { name: 'Demo Company' })).toHaveAttribute('href', '/admin/businesses/7')

    // The admin pages have the same tab bar as a business's pages, with the current one highlighted.
    const tabs = screen.getByRole('navigation', { name: 'System admin' })
    expect(within(tabs).getByRole('link', { name: 'Businesses' })).toHaveAttribute('aria-current', 'page')
    expect(within(tabs).getByRole('link', { name: 'Users' })).toHaveAttribute('href', '/admin/users')
  })

  it('does not show admin pages to a normal user', async () => {
    storeSession()
    mockApi({ 'GET /auth/me': { status: 200, body: demoMe } })
    renderApp('/admin/users')
    expect(await screen.findByRole('heading', { name: 'Not found' })).toBeInTheDocument()
  })
})
