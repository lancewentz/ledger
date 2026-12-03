// DESIGN.md §9: log in → create accounts → post an entry → see it in the trial balance → reverse it → balances
// return to their prior values (zero, for accounts created by the test).

import { expect, test } from '@playwright/test'

import { pickAccount, signIn, trialBalanceTotals } from '../support/app.ts'
import { DEMO, uniqueSuffix } from '../support/env.ts'

// Fixed dates and balance-sheet accounts keep the assertions independent of today's date, time zones and the
// fiscal year (revenue and expense would move into retained earnings in a later fiscal year).
const ENTRY_DATE = '2024-01-15'
const REVERSAL_DATE = '2024-01-16'

test('a posted entry shows in the trial balance, and reversing it restores the balances', async ({ page }) => {
  const id = uniqueSuffix()
  const asset = { code: `E2E-${id}-A`, name: `E2E asset ${id}`, type: 'ASSET' }
  const liability = { code: `E2E-${id}-L`, name: `E2E liability ${id}`, type: 'LIABILITY' }

  await signIn(page, DEMO.email, DEMO.password)
  // The demo user belongs to two businesses, so the home page is the picker.
  await page.getByRole('link', { name: new RegExp(DEMO.business) }).click()
  await expect(page).toHaveURL(/\/b\/\d+$/)
  const base = new URL(page.url()).pathname

  await test.step('create two accounts', async () => {
    await page.goto(`${base}/accounts`)
    for (const account of [asset, liability]) {
      await page.getByRole('button', { name: 'New account' }).click()
      const dialog = page.getByRole('dialog', { name: 'New account' })
      await dialog.getByLabel('Code', { exact: true }).fill(account.code)
      await dialog.getByLabel('Name', { exact: true }).fill(account.name)
      await dialog.getByLabel('Type', { exact: true }).selectOption(account.type)
      await dialog.getByRole('button', { name: 'Create account' }).click()
      await expect(dialog).toBeHidden()
      await expect(page.getByRole('link', { name: account.name })).toBeVisible()
    }
  })

  const entryUrl = await test.step('post a balanced entry; Post stays disabled until it balances', async () => {
    await page.goto(`${base}/journal/new`)
    await page.getByLabel('Date', { exact: true }).fill(ENTRY_DATE)
    await page.getByLabel('Description', { exact: true }).fill(`E2E entry ${id}`)
    await pickAccount(page, 'Line 1 account', asset.code)
    await page.getByLabel('Line 1 debit').fill('1234.56')
    await pickAccount(page, 'Line 2 account', liability.code)
    await page.getByLabel('Line 2 credit').fill('1234.50')

    const post = page.getByRole('button', { name: 'Post entry' })
    await expect(page.getByTestId('difference')).toHaveText('0.06')
    await expect(post).toBeDisabled()

    await page.getByLabel('Line 2 credit').fill('1234.56')
    await expect(page.getByTestId('difference')).toHaveText('0.00')
    await expect(post).toBeEnabled()
    await post.click()
    await expect(page.getByText(/Entry #\d+ was posted\./)).toBeVisible()
    return page.url()
  })

  await test.step('the trial balance shows both accounts and still balances', async () => {
    await page.goto(`${base}/reports/trial-balance`)
    const totals = await trialBalanceTotals(page)
    expect(totals.debits).toBe(totals.credits)
    await expect(page.getByRole('row').filter({ hasText: asset.code })).toContainText('1,234.56')
    await expect(page.getByRole('row').filter({ hasText: liability.code })).toContainText('1,234.56')
  })

  await test.step('reverse the entry', async () => {
    await page.goto(entryUrl)
    await page.getByRole('button', { name: 'Reverse', exact: true }).click()
    const dialog = page.getByRole('dialog', { name: /^Reverse entry #\d+$/ })
    await dialog.getByLabel('Date', { exact: true }).fill(REVERSAL_DATE)
    await dialog.getByRole('button', { name: 'Post reversal' }).click()
    await expect(page.getByText(/reverses the original entry/)).toBeVisible()
  })

  // The new accounts had no balance before, so "back to prior values" means they leave the trial balance (zero
  // balances are omitted). The business-wide totals aren't compared: other runs may post to the demo business at the
  // same time.
  await test.step('both accounts are back to zero and the trial balance still balances', async () => {
    await page.goto(`${base}/reports/trial-balance`)
    const totals = await trialBalanceTotals(page)
    expect(totals.debits).toBe(totals.credits)
    await expect(page.getByRole('row').filter({ hasText: asset.code })).toHaveCount(0)
    await expect(page.getByRole('row').filter({ hasText: liability.code })).toHaveCount(0)
  })
})
