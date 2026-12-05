import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { accountsApi } from '../../api/endpoints'
import { ACCOUNT_TYPES, type Account, type AccountSubtype, type AccountSummary, type AccountType } from '../../api/types'
import { applyFieldErrors, ErrorNotice } from '../../components/errors'
import { Button, Dialog, Loading, SelectField, TextAreaField, TextField } from '../../components/ui'
import { accountTypeSingular } from '../../lib/labels'
import { businessKey } from '../business/queryKeys'
import { useBusiness } from '../business/useBusiness'

// Mirrors AccountRequest's validation on the back end.
const schema = z.object({
  code: z
    .string()
    .trim()
    .min(1, 'Enter a code.')
    .max(20, 'At most 20 characters.')
    .regex(/^[A-Za-z0-9][A-Za-z0-9._-]*$/, "Letters, digits, '.', '_' or '-', starting with a letter or digit."),
  name: z.string().trim().min(1, 'Enter a name.').max(100, 'At most 100 characters.'),
  type: z.enum(ACCOUNT_TYPES as [AccountType, ...AccountType[]]),
  special: z.boolean(),
  parentId: z.string(),
  description: z.string().max(500, 'At most 500 characters.'),
})
type Values = z.infer<typeof schema>
const FIELDS = ['code', 'name', 'type', 'parentId', 'description'] as const

/** The one subtype each account type can have (§5.1), with the checkbox that sets it. */
const SUBTYPES: Partial<Record<AccountType, { subtype: AccountSubtype; label: string; hint: string }>> = {
  ASSET: {
    subtype: 'CASH',
    label: 'Cash or bank account',
    hint: "Counts toward the dashboard's cash balance.",
  },
  EQUITY: {
    subtype: 'DRAWS',
    label: "Owner's draws or dividends",
    hint: "Each fiscal year starts at zero: earlier years' draws come off retained earnings.",
  },
}

/** The subtype to send: the checkbox only counts for a type that has one. */
export function subtypeFor(type: AccountType, special: boolean): AccountSubtype | null {
  return special ? (SUBTYPES[type]?.subtype ?? null) : null
}

/** Create an account (accountId undefined) or edit one. Code and type are locked once the account has postings. */
export function AccountFormDialog({
  open,
  accountId,
  accounts,
  onClose,
}: {
  open: boolean
  accountId?: number
  accounts: readonly AccountSummary[]
  onClose: () => void
}) {
  const business = useBusiness()
  const editing = accountId !== undefined
  const existing = useQuery({
    queryKey: businessKey(business.id, 'accounts', 'one', accountId),
    queryFn: () => accountsApi.get(business.id, accountId as number),
    enabled: open && editing,
  })
  return (
    <Dialog open={open} onClose={onClose} title={editing ? 'Edit account' : 'New account'}>
      {editing && existing.isPending ? (
        <Loading />
      ) : editing && existing.isError ? (
        <ErrorNotice error={existing.error} />
      ) : (
        <AccountForm key={accountId ?? 'new'} account={existing.data} accounts={accounts} onDone={onClose} />
      )}
    </Dialog>
  )
}

function AccountForm({
  account,
  accounts,
  onDone,
}: {
  account?: Account
  accounts: readonly AccountSummary[]
  onDone: () => void
}) {
  const business = useBusiness()
  const queryClient = useQueryClient()
  const locked = account?.hasPostings ?? false
  const { register, handleSubmit, formState, setError, control, setValue } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: {
      code: account?.code ?? '',
      name: account?.name ?? '',
      type: account?.type ?? 'ASSET',
      special: account?.subtype != null,
      parentId: account?.parentId != null ? String(account.parentId) : '',
      description: account?.description ?? '',
    },
  })
  const type = useWatch({ control, name: 'type' })
  const parentId = useWatch({ control, name: 'parentId' })
  const special = SUBTYPES[type]
  // A parent must have the same type as its child.
  const parents = accounts.filter((a) => a.type === type && a.id !== account?.id)
  useEffect(() => {
    if (parentId && !parents.some((p) => String(p.id) === parentId)) setValue('parentId', '')
  }, [parentId, parents, setValue])

  const save = useMutation({
    mutationFn: (v: Values) => {
      const body = {
        code: v.code.trim(),
        name: v.name.trim(),
        type: v.type,
        subtype: subtypeFor(v.type, v.special),
        parentId: v.parentId === '' ? null : Number(v.parentId),
        description: v.description.trim() === '' ? null : v.description.trim(),
      }
      return account ? accountsApi.update(business.id, account.id, body) : accountsApi.create(business.id, body)
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: businessKey(business.id) })
      onDone()
    },
    onError: (error) => {
      if (isApiError(error, 'duplicate-account-code'))
        setError('code', { type: 'server', message: 'Another account already uses this code.' })
      else applyFieldErrors(error, setError, FIELDS)
    },
  })
  const shownElsewhere =
    isApiError(save.error, 'duplicate-account-code') || (isApiError(save.error, 400) && save.error.fieldErrors.length > 0)

  return (
    <form onSubmit={handleSubmit((v) => save.mutate(v))} className="space-y-4" noValidate>
      {!shownElsewhere && <ErrorNotice error={save.error} />}
      <div className="grid gap-4 sm:grid-cols-[8rem_1fr]">
        <TextField
          label="Code"
          disabled={locked}
          autoFocus={!account}
          error={formState.errors.code?.message}
          {...register('code')}
        />
        <TextField label="Name" error={formState.errors.name?.message} {...register('name')} />
      </div>
      <SelectField
        label="Type"
        disabled={locked}
        hint={locked ? 'Code and type are locked because the account has postings.' : undefined}
        error={formState.errors.type?.message}
        {...register('type')}
      >
        {ACCOUNT_TYPES.map((t) => (
          <option key={t} value={t}>
            {accountTypeSingular[t]}
          </option>
        ))}
      </SelectField>
      {special && (
        <div className="flex items-start gap-2 text-sm">
          <input id="account-special" type="checkbox" className="mt-1" aria-describedby="account-special-hint" {...register('special')} />
          <div>
            <label htmlFor="account-special" className="font-medium text-slate-700">
              {special.label}
            </label>
            <p id="account-special-hint" className="text-xs text-slate-500">
              {special.hint}
            </p>
          </div>
        </div>
      )}
      <SelectField label="Parent account (optional)" error={formState.errors.parentId?.message} {...register('parentId')}>
        <option value="">None</option>
        {parents.map((p) => (
          <option key={p.id} value={p.id}>
            {p.code} · {p.name}
          </option>
        ))}
      </SelectField>
      <TextAreaField label="Description (optional)" rows={2} error={formState.errors.description?.message} {...register('description')} />
      <div className="flex justify-end gap-2">
        <Button onClick={onDone}>Cancel</Button>
        <Button type="submit" variant="primary" busy={save.isPending}>
          {account ? 'Save' : 'Create account'}
        </Button>
      </div>
    </form>
  )
}
