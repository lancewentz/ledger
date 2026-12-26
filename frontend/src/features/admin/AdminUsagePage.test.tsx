import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import type { BusinessActivity, MeResponse, PageResponse, UsageSummary, UserSummary } from '../../api/types'
import { demoMe, mockApi, renderApp, storeSession } from '../../test/appHarness'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const admin: MeResponse = { user: { ...demoMe.user, id: 2, systemAdmin: true }, businesses: [] }

const summary: UsageSummary = {
  activeUsers: 1234,
  usersLoggedInLast7Days: 12,
  usersLoggedInLast30Days: 40,
  invitedUsers: 3,
  activeBusinesses: 9,
  businessesPostedLast30Days: 5,
  entriesPostedLast30Days: 87,
}

function page<T>(content: T[]): PageResponse<T> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 }
}

const activity: BusinessActivity[] = [
  { id: 8, name: 'Idle Co', status: 'SUSPENDED', memberCount: 1, entriesLast30Days: 0, totalEntries: 0, lastPostedAt: null },
  {
    id: 7,
    name: 'Demo Company',
    status: 'ACTIVE',
    memberCount: 3,
    entriesLast30Days: 14,
    totalEntries: 2500,
    lastPostedAt: '2026-12-19T15:30:00Z',
  },
]

describe('AdminUsagePage', () => {
  it('shows the summary and each business with its activity', async () => {
    storeSession()
    mockApi({
      'GET /auth/me': { status: 200, body: admin },
      'GET /admin/usage': { status: 200, body: summary },
      'GET /admin/usage/businesses': { status: 200, body: page(activity) },
    })
    renderApp('/admin/usage')

    expect(await screen.findByRole('heading', { name: 'Usage' })).toBeInTheDocument()
    const tabs = screen.getByRole('navigation', { name: 'System admin' })
    expect(within(tabs).getByRole('link', { name: 'Usage' })).toHaveAttribute('aria-current', 'page')

    expect(await screen.findByText('Users logged in, 7 days')).toBeInTheDocument()
    // The tiles show their labels while the summary loads ("…"), so wait for the number itself.
    expect(await screen.findByText('12')).toBeInTheDocument()
    expect(screen.getAllByText('of 1,234 active users')).toHaveLength(2)
    expect(screen.getByText('of 9 active businesses')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Invitations pending/ })).toHaveAttribute('href', '/admin/users?status=INVITED')

    const idle = (await screen.findByRole('link', { name: 'Idle Co' })).closest('tr')!
    expect(within(idle).getByText('Never')).toBeInTheDocument()
    expect(within(idle).getByText('Suspended')).toBeInTheDocument()
    const demo = screen.getByRole('link', { name: 'Demo Company' })
    expect(demo).toHaveAttribute('href', '/admin/businesses/7')
    expect(within(demo.closest('tr')!).getByText('2,500')).toBeInTheDocument()
  })

  it('asks the server to sort and filter the business table', async () => {
    storeSession()
    const urls: URL[] = []
    mockApi({
      'GET /auth/me': { status: 200, body: admin },
      'GET /admin/usage': { status: 200, body: summary },
      'GET /admin/usage/businesses': (_init, url) => {
        urls.push(url)
        return { status: 200, body: page(activity) }
      },
    })
    renderApp('/admin/usage')
    await screen.findByRole('link', { name: 'Demo Company' })
    // Default: the server's order, least recently posted first.
    expect(urls.at(-1)?.searchParams.get('sort')).toBeNull()

    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Sort' }), 'Most entries, all time')
    await vi.waitFor(() => expect(urls.at(-1)?.searchParams.get('sort')).toBe('totalEntries,desc'))
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'Suspended')
    await vi.waitFor(() => expect(urls.at(-1)?.searchParams.get('status')).toBe('SUSPENDED'))
    expect(urls.at(-1)?.searchParams.get('sort')).toBe('totalEntries,desc')
  })

  it('shows an error instead of the tiles when the summary fails', async () => {
    storeSession()
    mockApi({
      'GET /auth/me': { status: 200, body: admin },
      'GET /admin/usage': { status: 500, body: { title: 'Something went wrong' } },
      'GET /admin/usage/businesses': { status: 200, body: page([]) },
    })
    renderApp('/admin/usage')
    expect(await screen.findByText('Something went wrong')).toBeInTheDocument()
    expect(await screen.findByText('No businesses found.')).toBeInTheDocument()
  })
})

describe('AdminUsersPage last login', () => {
  it('shows when each user last logged in, or Never, and sorts by it', async () => {
    storeSession()
    const users: UserSummary[] = [
      {
        id: 5,
        email: 'active@example.com',
        displayName: 'Active Ann',
        status: 'ACTIVE',
        systemAdmin: false,
        businessCount: 1,
        googleConnected: false,
        lastLoginAt: '2026-12-19T15:30:00Z',
      },
      {
        id: 6,
        email: 'new@example.com',
        displayName: 'New Ned',
        status: 'INVITED',
        systemAdmin: false,
        businessCount: 1,
        googleConnected: false,
        lastLoginAt: null,
      },
    ]
    const urls: URL[] = []
    mockApi({
      'GET /auth/me': { status: 200, body: admin },
      'GET /admin/users': (_init, url) => {
        urls.push(url)
        return { status: 200, body: page(users) }
      },
    })
    renderApp('/admin/users')

    expect(await screen.findByRole('columnheader', { name: 'Last login' })).toBeInTheDocument()
    const ned = screen.getByText('New Ned').closest('tr')!
    expect(within(ned).getByText('Never')).toBeInTheDocument()
    const ann = screen.getByText('Active Ann').closest('tr')!
    expect(within(ann).queryByText('Never')).not.toBeInTheDocument()
    expect(within(ann).getByText(/2026/)).toBeInTheDocument()

    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Sort' }), 'Last login, newest first')
    await vi.waitFor(() => expect(urls.at(-1)?.searchParams.get('sort')).toBe('lastLoginAt,desc'))
  })
})
