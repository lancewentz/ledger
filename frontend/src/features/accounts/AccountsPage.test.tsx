import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import type { AccountSummary, MeResponse } from '../../api/types'
import { demoMe, mockApi, renderApp, storeSession } from '../../test/appHarness'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const emptyTrialBalance = {
  status: 200,
  body: { asOf: '2026-12-26', generatedAt: '2026-12-26T10:00:00Z', accounts: [], totalDebits: '0.00', totalCredits: '0.00' },
}

const starter: AccountSummary[] = [
  { id: 1, code: '1000', name: 'Cash', type: 'ASSET', subtype: 'CASH', parentId: null, description: null, active: true },
  { id: 14, code: '5300', name: 'Wages Expense', type: 'EXPENSE', subtype: null, parentId: null, description: null, active: true },
]

function page(content: AccountSummary[]) {
  return { status: 200, body: { content, page: 0, size: 100, totalElements: content.length, totalPages: 1 } }
}

describe('accounts page with no accounts', () => {
  it('lets a business admin add the standard accounts after confirming', async () => {
    storeSession()
    let added = false
    mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      'GET /businesses/7/accounts': () => page(added ? starter : []),
      'GET /businesses/7/reports/trial-balance': emptyTrialBalance,
      'POST /businesses/7/accounts/starter-chart': () => {
        added = true
        return { status: 201, body: starter }
      },
    })
    renderApp('/b/7/accounts')
    const user = userEvent.setup()

    expect(await screen.findByText('This business has no accounts yet.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Add standard accounts' }))
    const dialog = within(await screen.findByRole('dialog'))
    expect(dialog.getByText('These 14 accounts will be added:')).toBeInTheDocument()
    expect(dialog.getByText("Owner's Capital, Owner's Draws, Retained Earnings")).toBeInTheDocument()
    expect(added).toBe(false)

    await user.click(dialog.getByRole('button', { name: 'Add accounts' }))

    expect(await screen.findByRole('link', { name: 'Wages Expense' })).toBeInTheDocument()
    expect(added).toBe(true)
    expect(screen.queryByText('This business has no accounts yet.')).not.toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('shows the conflict when the business got accounts in the meantime', async () => {
    storeSession()
    mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      'GET /businesses/7/accounts': page([]),
      'GET /businesses/7/reports/trial-balance': emptyTrialBalance,
      'POST /businesses/7/accounts/starter-chart': {
        status: 409,
        body: {
          type: 'https://ledger.example/problems/accounts-exist',
          title: 'The business already has accounts',
          status: 409,
          detail: 'The standard accounts can only be added while the business has no accounts.',
        },
      },
    })
    renderApp('/b/7/accounts')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Add standard accounts' }))
    const dialog = within(await screen.findByRole('dialog'))
    await user.click(dialog.getByRole('button', { name: 'Add accounts' }))

    expect(await dialog.findByText(/only be added while the business has no accounts/)).toBeInTheDocument()
  })

  it('tells a user that a business admin sets them up', async () => {
    storeSession()
    const asUser: MeResponse = { ...demoMe, businesses: [{ ...demoMe.businesses[0]!, role: 'USER' }] }
    mockApi({
      'GET /auth/me': { status: 200, body: asUser },
      'GET /businesses/7/accounts': page([]),
      'GET /businesses/7/reports/trial-balance': emptyTrialBalance,
    })
    renderApp('/b/7/accounts')

    expect(await screen.findByText('A business admin can set up the chart of accounts.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add standard accounts' })).not.toBeInTheDocument()
  })
})
