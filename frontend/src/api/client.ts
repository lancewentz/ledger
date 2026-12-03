// The one HTTP client for the API (DESIGN.md §8.3). It adds the bearer token, parses JSON and turns error responses
// into ApiError carrying the RFC 9457 Problem Details body.

const BASE = '/api/v1'
const PROBLEM_BASE = 'https://ledger.example/problems/'

export interface FieldError {
  field: string
  message: string
}

export interface ProblemDetail {
  type?: string
  title?: string
  status?: number
  detail?: string
  errors?: FieldError[]
  [extra: string]: unknown
}

export class ApiError extends Error {
  readonly status: number
  readonly problem: ProblemDetail

  constructor(status: number, problem: ProblemDetail) {
    super(problem.detail ?? problem.title ?? `Request failed (${status})`)
    this.name = 'ApiError'
    this.status = status
    this.problem = problem
  }

  /** The problem slug, e.g. "unbalanced-entry" for type https://ledger.example/problems/unbalanced-entry. */
  get slug(): string | undefined {
    const type = this.problem.type
    return type?.startsWith(PROBLEM_BASE) ? type.slice(PROBLEM_BASE.length) : undefined
  }

  get fieldErrors(): FieldError[] {
    return Array.isArray(this.problem.errors) ? this.problem.errors : []
  }
}

/** True when the error is an ApiError, optionally with the given problem slug or HTTP status. */
export function isApiError(error: unknown, slugOrStatus?: string | number): error is ApiError {
  if (!(error instanceof ApiError)) return false
  if (slugOrStatus === undefined) return true
  return typeof slugOrStatus === 'number' ? error.status === slugOrStatus : error.slug === slugOrStatus
}

// ---- Token (held in memory; features/auth/session.ts restores it after a reload)

let token: string | null = null
let onUnauthorized: (() => void) | null = null

export function setToken(value: string | null): void {
  token = value
}

export function getToken(): string | null {
  return token
}

/** Called when an authenticated request gets 401: the token expired, was revoked, or the user was deactivated. */
export function setUnauthorizedHandler(handler: (() => void) | null): void {
  onUnauthorized = handler
}

// ---- Requests

export type Query = Record<string, string | number | boolean | null | undefined>

export function withQuery(path: string, query?: Query): string {
  if (!query) return path
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value))
  }
  const qs = params.toString()
  return qs ? `${path}?${qs}` : path
}

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT'
  body?: unknown
  query?: Query
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json' }
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  const sentToken = token
  if (sentToken) headers.Authorization = `Bearer ${sentToken}`

  let response: Response
  try {
    response = await fetch(BASE + withQuery(path, options.query), {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    })
  } catch {
    throw new ApiError(0, { title: 'Network error', detail: 'Could not reach the server. Check your connection.' })
  }

  if (!response.ok) {
    const problem = await readProblem(response)
    // Only the current token ends the session, so a late reply to an old request can't log out a fresh login.
    if (response.status === 401 && sentToken && sentToken === token) onUnauthorized?.()
    throw new ApiError(response.status, problem)
  }
  if (response.status === 202 || response.status === 204) return undefined as T
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

async function readProblem(response: Response): Promise<ProblemDetail> {
  try {
    const text = await response.text()
    if (text) {
      const parsed: unknown = JSON.parse(text)
      if (parsed && typeof parsed === 'object') return parsed as ProblemDetail
    }
  } catch {
    // Not JSON (for example a proxy's error page): fall through to a generic problem.
  }
  return { status: response.status, title: response.statusText || `HTTP ${response.status}` }
}
