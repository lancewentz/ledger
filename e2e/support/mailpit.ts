// Reads the emails the app sent from Mailpit's API (https://mailpit.axllent.org/docs/api-v1/).

import { expect, type APIRequestContext } from '@playwright/test'

import { MAILPIT_URL } from './env.ts'

interface SearchResult {
  messages?: { ID: string }[]
}

interface Message {
  Text: string
}

/** The plain-text body of the newest email to `to`. Mail goes out after commit on a background thread, so poll. */
export async function latestEmailTo(request: APIRequestContext, to: string): Promise<string> {
  let id: string | undefined
  await expect
    .poll(
      async () => {
        const res = await request.get(`${MAILPIT_URL}/api/v1/search`, { params: { query: `to:"${to}"` } })
        expect(res.ok()).toBe(true)
        id = ((await res.json()) as SearchResult).messages?.[0]?.ID
        return id
      },
      { message: `an email to ${to} in Mailpit`, timeout: 20_000 },
    )
    .toBeTruthy()
  const res = await request.get(`${MAILPIT_URL}/api/v1/message/${id}`)
  expect(res.ok()).toBe(true)
  return ((await res.json()) as Message).Text
}

/**
 * The app link for `path` in an email body (e.g. '/activate'), as a path plus query string, so the test opens it on
 * its own base URL whatever LEDGER_APP_BASE_URL the back end was given.
 */
export function linkIn(body: string, path: string): string {
  const match = body.match(new RegExp(`https?://\\S+${path}\\?token=\\S+`))
  if (!match) throw new Error(`No ${path} link in the email:\n${body}`)
  const url = new URL(match[0])
  return url.pathname + url.search
}
