import type { FieldValues, Path, UseFormSetError } from 'react-hook-form'

import { isApiError } from '../api/client'
import { Notice } from './ui'

/** A readable message for any error thrown by the API client (or anything else). */
export function errorMessage(error: unknown): string {
  if (isApiError(error)) {
    const fields = error.fieldErrors
    if (fields.length > 0) return fields.map((f) => `${f.field}: ${f.message}`).join('; ')
    return error.problem.detail ?? error.problem.title ?? error.message
  }
  if (error instanceof Error) return error.message
  return 'Something went wrong.'
}

export function ErrorNotice({ error }: { error: unknown }) {
  if (!error) return null
  return <Notice tone="error">{errorMessage(error)}</Notice>
}

/**
 * Puts a 400's field errors on the matching form fields and returns true when every error found a field. Fields the
 * form doesn't have are left for the caller to show as a general message.
 */
export function applyFieldErrors<T extends FieldValues>(
  error: unknown,
  setError: UseFormSetError<T>,
  fields: readonly Path<T>[],
): boolean {
  if (!isApiError(error) || error.fieldErrors.length === 0) return false
  let all = true
  for (const fe of error.fieldErrors) {
    const field = fields.find((f) => f === fe.field)
    if (field) setError(field, { type: 'server', message: fe.message })
    else all = false
  }
  return all
}
