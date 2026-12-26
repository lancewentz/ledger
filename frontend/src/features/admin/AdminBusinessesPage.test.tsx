import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { setToken } from '../../api/client'
import type { Business, BusinessCreateRequest, MeResponse } from '../../api/types'
import { demoMe, mockApi, renderApp, storeSession } from '../../test/appHarness'

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
})

const admin: MeResponse = { user: { ...demoMe.user, id: 2, systemAdmin: true }, businesses: [] }

const created: Business = {
  id: 12,
  name: 'Acme',
  status: 'ACTIVE',
  memberCount: 1,
  createdAt: '2026-12-26T10:00:00Z',
  updatedAt: '2026-12-26T10:00:00Z',
}

async function onboard(untickStarterChart: boolean) {
  storeSession()
  let sent: BusinessCreateRequest | undefined
  mockApi({
    'GET /auth/me': { status: 200, body: admin },
    'GET /admin/businesses': { status: 200, body: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } },
    'POST /admin/businesses': (init) => {
      sent = JSON.parse(String(init?.body)) as BusinessCreateRequest
      return { status: 201, body: created }
    },
  })
  renderApp('/admin/businesses')
  const user = userEvent.setup()

  await user.click(await screen.findByRole('button', { name: 'Onboard business' }))
  const dialog = within(await screen.findByRole('dialog'))
  const starterChart = dialog.getByRole('checkbox', { name: /Start with a standard chart of accounts/ })
  expect(starterChart).toBeChecked()
  if (untickStarterChart) await user.click(starterChart)
  await user.type(dialog.getByLabelText('Business name'), 'Acme')
  await user.type(dialog.getByLabelText('Admin email'), 'owner@acme.test')
  await user.type(dialog.getByLabelText('Admin name'), 'Olive Owner')
  await user.click(dialog.getByRole('button', { name: 'Onboard' }))
  await vi.waitFor(() => expect(sent).toBeDefined())
  return sent
}

describe('onboarding form', () => {
  it('sends the starter chart, ticked by default', async () => {
    expect(await onboard(false)).toEqual({
      name: 'Acme',
      admin: { email: 'owner@acme.test', displayName: 'Olive Owner' },
      starterChart: true,
    })
  })

  it('sends false when the starter chart is unticked', async () => {
    expect((await onboard(true))?.starterChart).toBe(false)
  })
})
