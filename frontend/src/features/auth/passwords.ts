import { z } from 'zod'

// Mirrors the back end (AuthService): at least 8 characters and at most 72 bytes (BCrypt's limit).
export const PASSWORD_MIN_CHARS = 8
export const PASSWORD_MAX_BYTES = 72

export const passwordSchema = z
  .string()
  .min(PASSWORD_MIN_CHARS, `Use at least ${PASSWORD_MIN_CHARS} characters.`)
  .refine((p) => new TextEncoder().encode(p).length <= PASSWORD_MAX_BYTES, 'This password is too long.')

export const PASSWORD_HINT = `At least ${PASSWORD_MIN_CHARS} characters.`

/** A new password typed twice. */
export const newPasswordFields = {
  password: passwordSchema,
  confirm: z.string(),
}

export function passwordsMatch(v: { password: string; confirm: string }): boolean {
  return v.password === v.confirm
}
