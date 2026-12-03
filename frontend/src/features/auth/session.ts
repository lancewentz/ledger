// Keeps the login token across a page reload in this browser tab only (sessionStorage), so a reload or a link opened
// from the app doesn't log the user out. The token itself lives in memory (api/client.ts); on load the app calls
// /auth/me to check it and refresh the user and businesses (DESIGN.md §8.3). Closing the tab forgets it.

const KEY = 'ledger.session'

export interface StoredSession {
  token: string
  expiresAt: string
}

export function loadSession(now: Date = new Date()): StoredSession | null {
  try {
    const raw = sessionStorage.getItem(KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<StoredSession>
    if (typeof parsed.token !== 'string' || typeof parsed.expiresAt !== 'string') return null
    if (new Date(parsed.expiresAt).getTime() <= now.getTime()) {
      clearSession()
      return null
    }
    return { token: parsed.token, expiresAt: parsed.expiresAt }
  } catch {
    return null
  }
}

export function saveSession(session: StoredSession): void {
  try {
    sessionStorage.setItem(KEY, JSON.stringify(session))
  } catch {
    // Storage blocked: the session still works until the page is reloaded.
  }
}

export function clearSession(): void {
  try {
    sessionStorage.removeItem(KEY)
  } catch {
    // ignore
  }
}
