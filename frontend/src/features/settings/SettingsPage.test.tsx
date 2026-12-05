import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import type { BusinessSettings, MeResponse } from '../../api/types'
import { addDays, fiscalYearStart, today } from '../../lib/dates'
import { demoMe, mockApi, renderApp, storeSession } from '../../test/appHarness'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const settings: BusinessSettings = {
  fiscalYearEndMonth: 6,
  retainedEarningsAccount: { id: 39, code: '3900', name: 'Retained Earnings' },
  lockedThrough: '2026-06-30',
  lockedThroughChangedAt: '2026-07-15T09:30:00Z',
  lockedThroughChangedBy: { id: 1, displayName: 'Demo User' },
  currentFiscalYear: { start: '2026-07-01', end: '2027-06-30' },
}

const equityAccounts = {
  status: 200,
  body: {
    content: [
      { id: 30, code: '3000', name: "Owner's Capital", type: 'EQUITY', parentId: null, description: null, active: true },
      { id: 39, code: '3900', name: 'Retained Earnings', type: 'EQUITY', parentId: null, description: null, active: true },
    ],
    page: 0,
    size: 100,
    totalElements: 2,
    totalPages: 1,
  },
}

const asUser: MeResponse = { ...demoMe, businesses: [{ ...demoMe.businesses[0]!, role: 'USER' }] }

describe('settings page', () => {
  it('shows the year-end settings read-only to a user', async () => {
    storeSession()
    mockApi({ 'GET /auth/me': { status: 200, body: asUser }, 'GET /businesses/7/settings': { status: 200, body: settings } })
    renderApp('/b/7/settings')

    expect(await screen.findByText('Ends on the last day of June')).toBeInTheDocument()
    expect(screen.getByText('FY2027: Jul 1, 2026 to Jun 30, 2027')).toBeInTheDocument()
    expect(screen.getByText('Locked through Jun 30, 2026')).toBeInTheDocument()
    expect(screen.getByText(/by Demo User/)).toBeInTheDocument()
    expect(screen.getByText(/Only business admins can change these/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save settings' })).not.toBeInTheDocument()
  })

  it('lets a business admin change them, with the lock shortcut and the re-split warning', async () => {
    storeSession()
    let saved: unknown
    mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      'GET /businesses/7/settings': { status: 200, body: settings },
      'GET /businesses/7/accounts': equityAccounts,
      'PUT /businesses/7/settings': (init) => {
        saved = JSON.parse(String(init?.body))
        return { status: 200, body: { ...settings, fiscalYearEndMonth: 12 } }
      },
    })
    renderApp('/b/7/settings')
    const user = userEvent.setup()

    const month = await screen.findByLabelText('Fiscal year-end month')
    expect(month).toHaveValue('6')
    expect(screen.getByLabelText('Retained Earnings account')).toHaveValue('39')
    expect(screen.queryByText(/changes how every report splits equity/)).not.toBeInTheDocument()

    await user.selectOptions(month, '12')
    expect(screen.getByText(/changes how every report splits equity/)).toBeInTheDocument()

    const lastYearEnd = addDays(fiscalYearStart(today(), 12), -1)
    await user.click(screen.getByRole('button', { name: /Lock through end of last fiscal year/ }))
    expect(screen.getByLabelText('Locked through')).toHaveValue(lastYearEnd)

    await user.click(screen.getByRole('button', { name: 'Save settings' }))
    expect(await screen.findByText('Settings saved.')).toBeInTheDocument()
    expect(saved).toEqual({ fiscalYearEndMonth: 12, retainedEarningsAccountId: 39, lockedThrough: lastYearEnd })
  })

  it('refuses a lock date in the future before asking the server', async () => {
    storeSession()
    const fetchMock = mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      'GET /businesses/7/settings': { status: 200, body: settings },
      'GET /businesses/7/accounts': equityAccounts,
    })
    renderApp('/b/7/settings')
    const user = userEvent.setup()

    const lock = await screen.findByLabelText('Locked through')
    await user.clear(lock)
    await user.type(lock, addDays(today(), 1))

    expect(within(lock.parentElement!).getByRole('alert')).toHaveTextContent("can't be after today")
    expect(screen.getByRole('button', { name: 'Save settings' })).toBeDisabled()
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(false)
  })

  it('shows the income statement for the fiscal year to date by default', async () => {
    storeSession()
    const fetchMock = mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      'GET /businesses/7/settings': { status: 200, body: settings },
      'GET /businesses/7/reports/income-statement': (_init, url) => ({
        status: 200,
        body: {
          from: url.searchParams.get('from'),
          to: '2026-11-20',
          generatedAt: '2026-11-20T10:00:00Z',
          revenue: { lines: [], total: '0.00' },
          expenses: { lines: [], total: '0.00' },
          netIncome: '0.00',
        },
      }),
    })
    renderApp('/b/7/reports/income-statement')

    expect(await screen.findByText('Jul 1, 2026 to Nov 20, 2026')).toBeInTheDocument()
    // The by-year chart asks for past fiscal years (with a `to`); the statement itself is one call without one.
    const reportCalls = fetchMock.mock.calls.filter(
      ([url]) => String(url).includes('income-statement') && !String(url).includes('to='),
    )
    expect(reportCalls).toHaveLength(1)
    expect(String(reportCalls[0]![0])).toContain('from=2026-07-01')
  })
})
