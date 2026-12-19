import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import { ApiError } from '../../api/client'
import type { AccountSummary } from '../../api/types'
import { addDays, latestEntryDate, today } from '../../lib/dates'
import { JournalEntryForm } from './JournalEntryForm'

const account = (id: number, code: string, name: string, type: AccountSummary['type']): AccountSummary => ({
  id,
  code,
  name,
  type,
  subtype: null,
  parentId: null,
  description: null,
  active: true,
})
const accounts = [account(1, '1000', 'Cash', 'ASSET'), account(12, '5000', 'Rent Expense', 'EXPENSE')]

function renderForm(props: Partial<Parameters<typeof JournalEntryForm>[0]> = {}) {
  const onSubmit = vi.fn()
  render(<JournalEntryForm accounts={accounts} defaultDate="2026-11-20" onSubmit={onSubmit} {...props} />)
  return { onSubmit, user: userEvent.setup() }
}

async function pickAccount(user: ReturnType<typeof userEvent.setup>, lineNumber: number, search: string, name: string) {
  const box = screen.getByRole('combobox', { name: `Line ${lineNumber} account` })
  await user.click(box)
  await user.type(box, search)
  await user.click(within(screen.getByRole('listbox')).getByRole('option', { name: new RegExp(name) }))
}

const post = () => screen.getByRole('button', { name: 'Post entry' })
const amount = (line: number, side: 'debit' | 'credit') =>
  screen.getByRole('textbox', { name: `Line ${line} ${side}` }) as HTMLInputElement

describe('JournalEntryForm', () => {
  it('starts with two empty lines and Post disabled', () => {
    renderForm()
    expect(screen.getAllByRole('combobox')).toHaveLength(2)
    expect(post()).toBeDisabled()
    expect(screen.getByTestId('difference')).toHaveTextContent('0.00')
  })

  it('shows live totals and the difference in red until the entry balances', async () => {
    const { user } = renderForm()
    await user.type(screen.getByLabelText('Description'), 'November rent')
    await pickAccount(user, 1, 'rent', 'Rent Expense')
    await user.type(amount(1, 'debit'), '1,500')
    await pickAccount(user, 2, '1000', 'Cash')
    await user.type(amount(2, 'credit'), '1400')

    expect(screen.getByTestId('total-debits')).toHaveTextContent('1,500.00')
    expect(screen.getByTestId('total-credits')).toHaveTextContent('1,400.00')
    expect(screen.getByTestId('difference')).toHaveTextContent('100.00')
    expect(screen.getByTestId('difference')).toHaveClass('text-red-700')
    expect(post()).toBeDisabled()
    expect(screen.getByText('Debits and credits must be equal.')).toBeInTheDocument()

    await user.clear(amount(2, 'credit'))
    await user.type(amount(2, 'credit'), '1500')
    expect(screen.getByTestId('difference')).toHaveTextContent('0.00')
    expect(screen.getByTestId('difference')).not.toHaveClass('text-red-700')
    expect(post()).toBeEnabled()
  })

  it('clears the credit when a debit is typed on the same line, and the reverse', async () => {
    const { user } = renderForm()
    await user.type(amount(1, 'credit'), '50')
    await user.type(amount(1, 'debit'), '7')
    expect(amount(1, 'debit').value).toBe('7')
    expect(amount(1, 'credit').value).toBe('')

    await user.type(amount(1, 'credit'), '9')
    expect(amount(1, 'credit').value).toBe('9')
    expect(amount(1, 'debit').value).toBe('')
  })

  it('posts the entry with string amounts and drops blank lines', async () => {
    const { user, onSubmit } = renderForm()
    await user.type(screen.getByLabelText('Description'), '  November rent ')
    await user.type(screen.getByLabelText('Reference (optional)'), 'CHK 1042')
    await user.click(screen.getByRole('button', { name: '+ Add line' }))
    await pickAccount(user, 1, 'rent', 'Rent Expense')
    await user.type(amount(1, 'debit'), '1500')
    await pickAccount(user, 2, 'cash', 'Cash')
    await user.type(amount(2, 'credit'), '1500.00')
    await user.type(screen.getByRole('textbox', { name: 'Line 2 memo' }), 'check')
    await user.click(post())

    expect(onSubmit).toHaveBeenCalledWith({
      entryDate: '2026-11-20',
      description: 'November rent',
      reference: 'CHK 1042',
      lines: [
        { accountId: 12, debit: '1500.00', credit: '0.00', memo: null },
        { accountId: 1, debit: '0.00', credit: '1500.00', memo: 'check' },
      ],
    })
  })

  it('needs a description before posting', async () => {
    const { user, onSubmit } = renderForm()
    await pickAccount(user, 1, 'rent', 'Rent Expense')
    await user.type(amount(1, 'debit'), '10')
    await pickAccount(user, 2, 'cash', 'Cash')
    await user.type(amount(2, 'credit'), '10')
    await user.click(post())
    expect(await screen.findByText('Enter a description.')).toBeInTheDocument()
    expect(onSubmit).not.toHaveBeenCalled()
  })

  it('flags an amount with more than two decimals and keeps Post disabled', async () => {
    const { user } = renderForm()
    await pickAccount(user, 1, 'rent', 'Rent Expense')
    await user.type(amount(1, 'debit'), '10.005')
    expect(amount(1, 'debit')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText('Amounts need digits and at most two decimals.')).toBeInTheDocument()
    expect(post()).toBeDisabled()
  })

  it('shows a server-side 422 inline', () => {
    const error = new ApiError(422, {
      type: 'https://ledger.example/problems/inactive-account',
      title: 'Account is inactive',
      detail: 'Line 2 posts to account 1000, which is inactive. Reactivate it first.',
    })
    renderForm({ error })
    expect(screen.getByRole('alert')).toHaveTextContent('Line 2 posts to account 1000, which is inactive.')
  })

  it('rejects a date on or before the lock date next to the date and keeps Post disabled (R11)', async () => {
    const { user, onSubmit } = renderForm({ lockedThrough: '2026-11-20' })
    await user.type(screen.getByLabelText('Description'), 'Rent')
    await pickAccount(user, 1, 'rent', 'Rent Expense')
    await user.type(amount(1, 'debit'), '10')
    await pickAccount(user, 2, 'cash', 'Cash')
    await user.type(amount(2, 'credit'), '10')

    expect(screen.getByText('The books are locked through Nov 20, 2026. Use a later date.')).toBeInTheDocument()
    expect(screen.getByLabelText('Date')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText('Choose a date after the lock date.')).toBeInTheDocument()
    expect(post()).toBeDisabled()

    const date = screen.getByLabelText('Date')
    await user.clear(date)
    await user.type(date, '2026-11-21')
    expect(screen.queryByText(/books are locked/)).not.toBeInTheDocument()
    expect(post()).toBeEnabled()
    await user.click(post())
    expect(onSubmit).toHaveBeenCalledWith(expect.objectContaining({ entryDate: '2026-11-21' }))
  })

  it('warns about a future date, and rejects one after the end of next fiscal year (R12)', async () => {
    const latest = latestEntryDate(today(), 12)
    const { user } = renderForm({ defaultDate: addDays(today(), 3), fiscalYearEndMonth: 12 })
    await user.type(screen.getByLabelText('Description'), 'Rent')
    await pickAccount(user, 1, 'rent', 'Rent Expense')
    await user.type(amount(1, 'debit'), '10')
    await pickAccount(user, 2, 'cash', 'Cash')
    await user.type(amount(2, 'credit'), '10')

    expect(screen.getByText(/This date is in the future/)).toBeInTheDocument()
    expect(post()).toBeEnabled()

    const date = screen.getByLabelText('Date')
    await user.clear(date)
    await user.type(date, addDays(latest, 1))
    expect(screen.getByText(/the end of next fiscal year\. Check the year\./)).toBeInTheDocument()
    expect(date).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText('Check the date.')).toBeInTheDocument()
    expect(post()).toBeDisabled()
  })

  it('keeps at least two lines', async () => {
    const { user } = renderForm()
    expect(screen.getByRole('button', { name: 'Remove line 1' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: '+ Add line' }))
    expect(screen.getAllByRole('combobox')).toHaveLength(3)
    await user.click(screen.getByRole('button', { name: 'Remove line 3' }))
    expect(screen.getAllByRole('combobox')).toHaveLength(2)
  })

  it('says in words what each line does to its account, so a swapped entry stands out', async () => {
    const { user } = renderForm({ accounts: [...accounts, account(15, '1500', 'Computer Equipment', 'ASSET')] })
    await pickAccount(user, 1, '1500', 'Computer Equipment')
    expect(screen.queryByTestId('line-1-effect')).not.toBeInTheDocument()
    await user.type(amount(1, 'debit'), '1500')
    await pickAccount(user, 2, '1000', 'Cash')
    await user.type(amount(2, 'credit'), '1500')

    expect(screen.getByTestId('line-1-effect')).toHaveTextContent('▲ Increases Computer Equipment by 1,500.00')
    expect(screen.getByTestId('line-2-effect')).toHaveTextContent('▼ Decreases Cash by 1,500.00')

    // The mistake: the same amounts on the wrong sides.
    await user.type(amount(1, 'credit'), '1500')
    await user.type(amount(2, 'debit'), '1500')
    expect(screen.getByTestId('line-1-effect')).toHaveTextContent('Decreases Computer Equipment by 1,500.00')
    expect(screen.getByTestId('line-2-effect')).toHaveTextContent('Increases Cash by 1,500.00')
  })

  it('shows a line problem instead of a hint', async () => {
    const { user } = renderForm()
    await pickAccount(user, 1, '1000', 'Cash')
    await user.type(amount(1, 'debit'), '10.005')
    expect(screen.getByText('Amounts need digits and at most two decimals.')).toBeInTheDocument()
    expect(screen.queryByTestId('line-1-effect')).not.toBeInTheDocument()
  })
})
