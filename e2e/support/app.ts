// Page helpers shared by the specs. Selectors use roles and labels, as a user (or a screen reader) finds things.

import { expect, type Page } from '@playwright/test'

export async function signIn(page: Page, email: string, password: string): Promise<void> {
  await page.goto('/login')
  await page.getByLabel('Email', { exact: true }).fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  // Exact: with Google sign-in on, "Sign in with Google" would match too.
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible()
}

export async function signOut(page: Page): Promise<void> {
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL(/\/login$/)
}

/** Choose an account in the journal form's searchable picker by typing its (unique) code. */
export async function pickAccount(page: Page, picker: string, code: string): Promise<void> {
  const box = page.getByRole('combobox', { name: picker })
  await box.click()
  await box.fill(code)
  await expect(page.getByRole('option', { name: new RegExp(code) })).toHaveCount(1)
  await box.press('Enter')
  await expect(box).toHaveValue(new RegExp(code))
}

/** The trial balance's total debit and credit cells, once the report has loaded. */
export async function trialBalanceTotals(page: Page): Promise<{ debits: string; credits: string }> {
  await expect(page.getByText('Balanced', { exact: true })).toBeVisible()
  return {
    debits: (await page.getByTestId('tb-total-debits').innerText()).trim(),
    credits: (await page.getByTestId('tb-total-credits').innerText()).trim(),
  }
}
