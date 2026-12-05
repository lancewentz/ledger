import { screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import type { JournalEntry } from '../../api/types'
import { demoMe, mockApi, renderApp, storeSession } from '../../test/appHarness'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const entry: JournalEntry = {
  id: 33,
  entryNumber: 29,
  entryDate: '2023-01-03',
  description: 'Owner investment',
  reference: null,
  reversesEntryId: null,
  reversedByEntryId: null,
  total: '10000.00',
  createdBy: 5,
  createdByName: 'Pat Bookkeeper',
  createdAt: '2026-12-04T19:00:00Z',
  lines: [
    { lineNumber: 1, accountId: 1, accountCode: '1000', accountName: 'Cash', debit: '10000.00', credit: '0.00', memo: null },
    { lineNumber: 2, accountId: 2, accountCode: '3000', accountName: "Owner's Capital", debit: '0.00', credit: '10000.00', memo: null },
  ],
}

describe('journal entry page', () => {
  it('shows who posted the entry', async () => {
    storeSession()
    mockApi({
      'GET /auth/me': { status: 200, body: demoMe },
      'GET /businesses/7/journal-entries/33': { status: 200, body: entry },
    })
    renderApp('/b/7/journal/33')

    expect(await screen.findByText(/^Jan 3, 2023 · posted .* by Pat Bookkeeper$/)).toBeInTheDocument()
  })
})
