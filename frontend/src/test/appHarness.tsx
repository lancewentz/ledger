import { QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { vi } from 'vitest'

import { routes } from '../App'
import type { LoginResponse, MeResponse } from '../api/types'
import { AuthProvider } from '../features/auth/AuthContext'
import { createQueryClient } from '../queryClient'

type Handler = (init: RequestInit | undefined, url: URL) => { status: number; body?: unknown }

/** Mocks fetch with handlers keyed by "METHOD /path" (path without /api/v1 and without the query string). */
export function mockApi(handlers: Record<string, Handler | { status: number; body?: unknown }>) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = new URL(String(input), 'http://localhost')
    const key = `${init?.method ?? 'GET'} ${url.pathname.replace(/^\/api\/v1/, '')}`
    const handler = handlers[key]
    if (!handler) return new Response(JSON.stringify({ title: `No mock for ${key}` }), { status: 404 })
    const { status, body } = typeof handler === 'function' ? handler(init, url) : handler
    return new Response(body === undefined ? null : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' },
    })
  })
}

export function renderApp(path: string) {
  const queryClient = createQueryClient({ retry: false })
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(
    <QueryClientProvider client={queryClient}>
      <AuthProvider>
        <RouterProvider router={router} />
      </AuthProvider>
    </QueryClientProvider>,
  )
  return router
}

export const demoMe: MeResponse = {
  user: {
    id: 1,
    email: 'demo@ledger.local',
    displayName: 'Demo User',
    systemAdmin: false,
    hasPassword: true,
    googleConnected: false,
  },
  businesses: [{ id: 7, name: 'Demo Company', status: 'ACTIVE', role: 'BUSINESS_ADMIN' }],
}

export function loginResponse(me: MeResponse = demoMe): LoginResponse {
  return { ...me, token: 'token-1', expiresAt: new Date(Date.now() + 3_600_000).toISOString() }
}

export function storeSession(token = 'stored-token') {
  sessionStorage.setItem(
    'ledger.session',
    JSON.stringify({ token, expiresAt: new Date(Date.now() + 3_600_000).toISOString() }),
  )
}

const emptySection = { lines: [], total: '0.00' }

/** Responses for the dashboard of business 7. */
export const dashboardApi = {
  'GET /businesses/7/reports/trial-balance': {
    status: 200,
    body: {
      asOf: '2026-11-20',
      generatedAt: '2026-11-20T10:00:00Z',
      accounts: [
        { accountId: 1, code: '1000', name: 'Cash', type: 'ASSET', subtype: 'CASH', debit: '12000.00', credit: '0.00' },
        // Named like a bank but not marked as cash, so the dashboard leaves it out.
        { accountId: 2, code: '1050', name: 'Bank deposit (escrow)', type: 'ASSET', subtype: null, debit: '500.00', credit: '0.00' },
        { accountId: 9, code: '3000', name: "Owner's Capital", type: 'EQUITY', subtype: null, debit: '0.00', credit: '12500.00' },
      ],
      totalDebits: '12500.00',
      totalCredits: '12500.00',
      balanced: true,
    },
  },
  'GET /businesses/7/reports/income-statement': {
    status: 200,
    body: {
      from: '2026-11-01',
      to: '2026-11-20',
      generatedAt: '2026-11-20T10:00:00Z',
      revenue: { lines: [], total: '2000.00' },
      expenses: emptySection,
      netIncome: '2000.00',
    },
  },
  'GET /businesses/7/journal-entries': {
    status: 200,
    body: {
      content: [
        {
          id: 3,
          entryNumber: 3,
          entryDate: '2026-11-02',
          description: 'Consulting invoice',
          reference: null,
          reversesEntryId: null,
          total: '2000.00',
        },
      ],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
    },
  },
}
