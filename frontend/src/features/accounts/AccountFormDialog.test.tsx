import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import type { AccountSummary } from '../../api/types'
import { dashboardApi, demoMe, mockApi, renderApp, storeSession } from '../../test/appHarness'
import { subtypeFor } from './AccountFormDialog'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const accounts: AccountSummary[] = [
  { id: 1, code: '1000', name: 'Cash', type: 'ASSET', subtype: 'CASH', parentId: null, description: null, active: true },
  { id: 9, code: '3000', name: "Owner's Capital", type: 'EQUITY', subtype: null, parentId: null, description: null, active: true },
]

describe('subtypeFor', () => {
  it('gives cash for assets, draws for equity, and nothing for other types or when unticked', () => {
    expect(subtypeFor('ASSET', true)).toBe('CASH')
    expect(subtypeFor('EQUITY', true)).toBe('DRAWS')
    expect(subtypeFor('EXPENSE', true)).toBeNull()
    expect(subtypeFor('ASSET', false)).toBeNull()
  })
})

describe('account form', () => {
  it('offers the subtype that fits the type and sends it', async () => {
    storeSession()
    let created: unknown
    mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      'GET /businesses/7/accounts': {
        status: 200,
        body: { content: accounts, page: 0, size: 100, totalElements: 2, totalPages: 1 },
      },
      'GET /businesses/7/reports/trial-balance': dashboardApi['GET /businesses/7/reports/trial-balance'],
      'POST /businesses/7/accounts': (init) => {
        created = JSON.parse(String(init?.body))
        return { status: 201, body: { ...accounts[1], id: 10, code: '3100', subtype: 'DRAWS', hasPostings: false } }
      },
    })
    renderApp('/b/7/accounts')
    const user = userEvent.setup()

    expect(await screen.findByText('Cash', { selector: 'span' })).toBeInTheDocument() // the badge on 1000
    await user.click(screen.getByRole('button', { name: 'New account' }))
    const dialog = within(await screen.findByRole('dialog'))
    expect(dialog.getByRole('checkbox', { name: 'Cash or bank account' })).not.toBeChecked()

    await user.selectOptions(dialog.getByLabelText('Type'), 'EXPENSE')
    expect(dialog.queryByRole('checkbox')).not.toBeInTheDocument()

    await user.selectOptions(dialog.getByLabelText('Type'), 'EQUITY')
    await user.click(dialog.getByRole('checkbox', { name: "Owner's draws or dividends" }))
    await user.type(dialog.getByLabelText('Code'), '3100')
    await user.type(dialog.getByLabelText('Name'), "Owner's Draws")
    await user.click(dialog.getByRole('button', { name: 'Create account' }))

    await vi.waitFor(() => expect(created).toMatchObject({ code: '3100', type: 'EQUITY', subtype: 'DRAWS' }))
  })
})
