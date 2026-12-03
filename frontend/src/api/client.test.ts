import { afterEach, describe, expect, it, vi } from 'vitest'

import { ApiError, isApiError, request, setToken, setUnauthorizedHandler, withQuery } from './client'

function respond(status: number, body?: unknown, contentType = 'application/problem+json') {
  return vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': contentType } }),
  )
}

afterEach(() => {
  vi.restoreAllMocks()
  setToken(null)
  setUnauthorizedHandler(null)
})

describe('request', () => {
  it('sends the bearer token and JSON body to /api/v1', async () => {
    const fetchMock = respond(200, { ok: true }, 'application/json')
    setToken('abc')

    const result = await request<{ ok: boolean }>('/things', { method: 'POST', body: { amount: '10.00' } })

    expect(result).toEqual({ ok: true })
    const [url, init] = fetchMock.mock.calls[0] ?? []
    expect(url).toBe('/api/v1/things')
    expect(init?.method).toBe('POST')
    expect(init?.body).toBe('{"amount":"10.00"}')
    expect((init?.headers as Record<string, string> | undefined)?.Authorization).toBe('Bearer abc')
  })

  it('turns Problem Details into an ApiError with the slug and field errors', async () => {
    respond(400, {
      type: 'https://ledger.example/problems/validation-error',
      title: 'Validation failed',
      status: 400,
      detail: 'The request has 1 invalid field(s).',
      errors: [{ field: 'code', message: 'must not be blank' }],
    })

    const error = await request('/accounts').catch((e: unknown) => e)

    expect(isApiError(error, 400)).toBe(true)
    expect(isApiError(error, 'validation-error')).toBe(true)
    expect((error as ApiError).fieldErrors).toEqual([{ field: 'code', message: 'must not be blank' }])
    expect((error as ApiError).message).toBe('The request has 1 invalid field(s).')
  })

  it('returns nothing for 202 and 204', async () => {
    respond(202)
    await expect(request('/auth/forgot-password', { method: 'POST', body: {} })).resolves.toBeUndefined()
  })

  it('ends the session on 401 only when the current token was sent', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)

    respond(401, { title: 'Authentication required' })
    await request('/auth/login', { method: 'POST', body: {} }).catch(() => undefined)
    expect(handler).not.toHaveBeenCalled() // no token: a failed login, not an ended session

    setToken('current')
    await request('/auth/me').catch(() => undefined)
    expect(handler).toHaveBeenCalledTimes(1)
  })

  it('reports a network failure as an ApiError with status 0', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'))
    const error = await request('/x').catch((e: unknown) => e)
    expect(isApiError(error, 0)).toBe(true)
  })
})

describe('withQuery', () => {
  it('skips empty values', () => {
    expect(withQuery('/a', { from: '2026-01-01', to: undefined, q: '', page: 0, active: false })).toBe(
      '/a?from=2026-01-01&page=0&active=false',
    )
    expect(withQuery('/a', {})).toBe('/a')
  })
})
