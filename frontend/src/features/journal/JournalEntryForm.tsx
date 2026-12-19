import { zodResolver } from '@hookform/resolvers/zod'
import { Controller, useFieldArray, useForm, useWatch } from 'react-hook-form'
import { z } from 'zod'

import type { AccountSummary, JournalEntryRequest } from '../../api/types'
import { AccountPicker } from '../../components/AccountPicker'
import { errorMessage } from '../../components/errors'
import { Button, cx, Input, Notice, stickyTh, tableScroll, TextField } from '../../components/ui'
import { isIsoDate, today } from '../../lib/dates'
import { formatMoney } from '../../lib/money'
import {
  blankLine,
  checkLine,
  entryTotals,
  futureDateProblem,
  lineEffect,
  lockedDateProblem,
  toRequestLines,
  type LineInput,
} from './balance'

const schema = z.object({
  entryDate: z.string().refine(isIsoDate, 'Enter a date.'),
  description: z.string().trim().min(1, 'Enter a description.').max(500, 'At most 500 characters.'),
  reference: z.string().trim().max(100, 'At most 100 characters.'),
  lines: z.array(
    z.object({
      accountId: z.string(),
      debit: z.string(),
      credit: z.string(),
      memo: z.string().max(255, 'At most 255 characters.'),
    }),
  ),
})
export type JournalFormValues = z.infer<typeof schema>

/**
 * The journal entry form (DESIGN.md §8.2): dynamic rows, a debit clears the row's credit and the reverse, live totals
 * with the difference in red, and Post enabled only when the entry balances with at least two valid lines and is dated
 * after the lock date (R11). Each valid line says in words what it does to its account ("▲ Increases Cash by …",
 * `lineEffect`), so a swapped debit and credit is easy to spot.
 */
export function JournalEntryForm({
  accounts,
  defaultDate,
  onSubmit,
  submitting,
  error,
  onCancel,
  lockedThrough,
  fiscalYearEndMonth,
}: {
  /** Active accounts to choose from (R6). */
  accounts: readonly AccountSummary[]
  defaultDate: string
  /** The business's lock date: the entry must be dated after it (R11). */
  lockedThrough?: string | null
  /** The fiscal year-end month: the entry can't be dated after the end of next fiscal year (R12). */
  fiscalYearEndMonth?: number
  onSubmit: (request: JournalEntryRequest) => void
  submitting?: boolean
  /** A server error from the last attempt (422s are shown inline). */
  error?: unknown
  onCancel?: () => void
}) {
  const { register, control, handleSubmit, setValue, formState } = useForm<JournalFormValues>({
    resolver: zodResolver(schema),
    defaultValues: { entryDate: defaultDate, description: '', reference: '', lines: [blankLine(), blankLine()] },
  })
  const { fields, append, remove } = useFieldArray({ control, name: 'lines' })
  const lines = (useWatch({ control, name: 'lines' }) ?? []) as LineInput[]
  const entryDate = useWatch({ control, name: 'entryDate' }) ?? ''
  const totals = entryTotals(lines)
  const dateLocked = lockedDateProblem(entryDate, lockedThrough)
  const future = futureDateProblem(entryDate, today(), fiscalYearEndMonth)
  const dateError = dateLocked ?? (future && 'error' in future ? future.error : undefined)

  const submit = handleSubmit((v) => {
    const tooFar = futureDateProblem(v.entryDate, today(), fiscalYearEndMonth)
    if (!entryTotals(v.lines).canPost || lockedDateProblem(v.entryDate, lockedThrough) || (tooFar && 'error' in tooFar)) {
      return
    }
    onSubmit({
      entryDate: v.entryDate,
      description: v.description.trim(),
      reference: v.reference.trim() === '' ? null : v.reference.trim(),
      lines: toRequestLines(v.lines),
    })
  })

  const whyNotPost = dateLocked
    ? 'Choose a date after the lock date.'
    : dateError
      ? 'Check the date.'
      : !totals.canPost
    ? totals.invalidLines > 0
      ? 'Fix the highlighted lines.'
      : totals.validLines < 2
        ? 'An entry needs at least two lines.'
        : !totals.balanced
          ? 'Debits and credits must be equal.'
          : 'Enter the amounts.'
    : undefined

  return (
    <form onSubmit={submit} noValidate className="space-y-5">
      <div className="grid gap-4 sm:grid-cols-[10rem_1fr_12rem]">
        <TextField
          label="Date"
          type="date"
          error={formState.errors.entryDate?.message ?? dateError}
          hint={future && 'warning' in future ? future.warning : undefined}
          {...register('entryDate')}
        />
        <TextField
          label="Description"
          placeholder="e.g. November office rent"
          error={formState.errors.description?.message}
          {...register('description')}
        />
        <TextField
          label="Reference (optional)"
          placeholder="e.g. CHK 1042"
          error={formState.errors.reference?.message}
          {...register('reference')}
        />
      </div>

      <div className={cx(tableScroll, 'rounded-lg bg-white ring-1 ring-slate-200')}>
        <table className="min-w-full text-sm">
          <thead className="text-xs text-slate-500 uppercase">
            <tr>
              <th className={cx(stickyTh, 'w-10 px-3 py-2 text-left font-semibold')}>#</th>
              <th className={cx(stickyTh, 'min-w-64 px-3 py-2 text-left font-semibold')}>Account</th>
              <th className={cx(stickyTh, 'w-36 px-3 py-2 text-right font-semibold')}>Debit</th>
              <th className={cx(stickyTh, 'w-36 px-3 py-2 text-right font-semibold')}>Credit</th>
              <th className={cx(stickyTh, 'min-w-40 px-3 py-2 text-left font-semibold')}>Memo</th>
              <th className={cx(stickyTh, 'w-10 px-2 py-2')} />
            </tr>
          </thead>
          <tbody>
            {fields.map((field, i) => {
              const line = lines[i] ?? blankLine()
              const check = checkLine(line)
              const bad = check.state === 'invalid'
              const account = accounts.find((a) => String(a.id) === line.accountId)
              const effect = lineEffect(account, line)
              const n = i + 1
              return (
                <tr key={field.id} className="border-b border-slate-100 align-top last:border-0">
                  <td className="px-3 py-2 pt-3.5 text-slate-400">{n}</td>
                  <td className="px-3 py-2">
                    <Controller
                      control={control}
                      name={`lines.${i}.accountId`}
                      render={({ field: f }) => (
                        <AccountPicker
                          accounts={accounts}
                          value={f.value}
                          onChange={f.onChange}
                          aria-label={`Line ${n} account`}
                          invalid={bad && line.accountId === ''}
                        />
                      )}
                    />
                    {bad && check.problem && <p className="mt-1 text-xs text-red-700">{check.problem}</p>}
                    {account && effect && (
                      <p className="mt-1 text-xs text-slate-500" data-testid={`line-${n}-effect`}>
                        <span aria-hidden="true">{effect.direction === 'increase' ? '▲ ' : '▼ '}</span>
                        {effect.direction === 'increase' ? 'Increases' : 'Decreases'} {account.name} by{' '}
                        {formatMoney(effect.amount)}
                      </p>
                    )}
                  </td>
                  <td className="px-3 py-2">
                    <Input
                      aria-label={`Line ${n} debit`}
                      inputMode="decimal"
                      autoComplete="off"
                      className="text-right tabular-nums"
                      invalid={check.debit === null}
                      {...register(`lines.${i}.debit`, {
                        onChange: (e: { target: { value: string } }) => {
                          if (e.target.value.trim() !== '') setValue(`lines.${i}.credit`, '')
                        },
                      })}
                    />
                  </td>
                  <td className="px-3 py-2">
                    <Input
                      aria-label={`Line ${n} credit`}
                      inputMode="decimal"
                      autoComplete="off"
                      className="text-right tabular-nums"
                      invalid={check.credit === null}
                      {...register(`lines.${i}.credit`, {
                        onChange: (e: { target: { value: string } }) => {
                          if (e.target.value.trim() !== '') setValue(`lines.${i}.debit`, '')
                        },
                      })}
                    />
                  </td>
                  <td className="px-3 py-2">
                    <Input
                      aria-label={`Line ${n} memo`}
                      invalid={!!formState.errors.lines?.[i]?.memo}
                      {...register(`lines.${i}.memo`)}
                    />
                  </td>
                  <td className="px-2 py-2">
                    <button
                      type="button"
                      onClick={() => remove(i)}
                      disabled={fields.length <= 2}
                      className="rounded p-1.5 text-slate-400 hover:bg-slate-100 hover:text-red-700 disabled:invisible"
                      aria-label={`Remove line ${n}`}
                    >
                      ✕
                    </button>
                  </td>
                </tr>
              )
            })}
          </tbody>
          <tfoot className="border-t-2 border-slate-200 bg-slate-50 font-medium">
            <tr>
              <td className="px-3 py-2" colSpan={2}>
                <Button variant="ghost" onClick={() => append(blankLine())}>
                  + Add line
                </Button>
              </td>
              <td className="px-5 py-2 text-right tabular-nums" data-testid="total-debits">
                {formatMoney(totals.debits)}
              </td>
              <td className="px-5 py-2 text-right tabular-nums" data-testid="total-credits">
                {formatMoney(totals.credits)}
              </td>
              <td className="px-3 py-2" colSpan={2}>
                <span className="text-slate-500">Difference </span>
                <span
                  data-testid="difference"
                  className={cx('tabular-nums', totals.balanced ? 'text-slate-700' : 'font-semibold text-red-700')}
                >
                  {formatMoney(totals.difference.abs())}
                </span>
              </td>
            </tr>
          </tfoot>
        </table>
      </div>

      {error ? <Notice tone="error">{errorMessage(error)}</Notice> : null}

      <div className="flex flex-wrap items-center gap-3">
        <Button type="submit" variant="primary" disabled={!totals.canPost || !!dateError} busy={submitting}>
          Post entry
        </Button>
        {onCancel && <Button onClick={onCancel}>Cancel</Button>}
        {whyNotPost && <span className="text-sm text-slate-500">{whyNotPost}</span>}
      </div>
    </form>
  )
}
