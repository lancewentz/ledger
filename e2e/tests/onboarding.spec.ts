// DESIGN.md §9: a system admin onboards a business → the invitation link (read from Mailpit) → activate → the new
// business admin works in that business, which starts with the standard accounts (v1.5), and can sign in again with
// the new password. The system admin then sees that login and the business (no entries yet) on the Users and Usage
// tabs (v1.4).

import { expect, test } from '@playwright/test'

import { signIn, signOut } from '../support/app.ts'
import { SYSTEM_ADMIN, uniqueSuffix } from '../support/env.ts'
import { latestEmailTo, linkIn } from '../support/mailpit.ts'

test('an onboarded business admin activates by email and signs in to the new business', async ({ page, request }) => {
  const id = uniqueSuffix()
  const businessName = `E2E Business ${id}`
  const admin = { email: `e2e-${id.toLowerCase()}@example.test`, name: `E2E Admin ${id}`, password: `e2e-${id}-pass` }

  await test.step('the system admin onboards a business', async () => {
    await signIn(page, SYSTEM_ADMIN.email, SYSTEM_ADMIN.password)
    await expect(page).toHaveURL(/\/admin\/businesses$/)
    await page.getByRole('button', { name: 'Onboard business' }).click()
    const dialog = page.getByRole('dialog', { name: 'Onboard a business' })
    await dialog.getByLabel('Business name').fill(businessName)
    await dialog.getByLabel('Admin email').fill(admin.email)
    await dialog.getByLabel('Admin name').fill(admin.name)
    await expect(dialog.getByRole('checkbox', { name: /Start with a standard chart of accounts/ })).toBeChecked()
    await dialog.getByRole('button', { name: 'Onboard', exact: true }).click()
    await expect(page).toHaveURL(/\/admin\/businesses\/\d+$/)
    await expect(page.getByRole('heading', { name: businessName })).toBeVisible()
    await signOut(page)
  })

  const activation = linkIn(await latestEmailTo(request, admin.email), '/activate')

  await test.step('the new admin activates from the email link', async () => {
    await page.goto(activation)
    // The name the system admin typed is pre-filled.
    await expect(page.getByLabel('Your name')).toHaveValue(admin.name)
    await expect(page.getByText(admin.email)).toBeVisible()
    await page.getByLabel('Password', { exact: true }).fill(admin.password)
    await page.getByLabel('Repeat the password').fill(admin.password)
    await page.getByRole('button', { name: 'Activate account' }).click()
    // One business, so the app goes straight to it.
    await expect(page).toHaveURL(/\/b\/\d+$/)
    await expect(page.getByRole('banner')).toContainText(businessName)
  })

  await test.step('the new business starts with the standard accounts', async () => {
    await page.goto(`${page.url()}/accounts`)
    await expect(page.getByRole('heading', { name: 'Chart of accounts' })).toBeVisible()
    for (const name of ['Cash', 'Accounts Receivable', 'Retained Earnings', 'Sales Revenue', 'Wages Expense']) {
      await expect(page.getByRole('link', { name, exact: true })).toBeVisible()
    }
  })

  await test.step('the link is single use, and says so before showing a form', async () => {
    await signOut(page)
    await page.goto(activation)
    await expect(page.getByRole('heading', { name: "This invitation doesn't work" })).toBeVisible()
    await expect(page.getByLabel('Your name')).toHaveCount(0)
  })

  await test.step('the new admin signs in with the new password', async () => {
    await signIn(page, admin.email, admin.password)
    await expect(page).toHaveURL(/\/b\/\d+$/)
    await expect(page.getByRole('banner')).toContainText(businessName)
  })

  await test.step("the system admin sees the new admin's login and the business's activity", async () => {
    await signOut(page)
    await signIn(page, SYSTEM_ADMIN.email, SYSTEM_ADMIN.password)
    const tabs = page.getByRole('navigation', { name: 'System admin' })

    await tabs.getByRole('link', { name: 'Usage' }).click()
    await expect(page.getByRole('heading', { name: 'Usage' })).toBeVisible()
    await page.getByLabel('Search businesses').fill(businessName)
    await page.getByRole('button', { name: 'Search' }).click()
    const business = page.getByRole('row').filter({ has: page.getByRole('link', { name: businessName }) })
    // Business, Status, Members, Entries 30 days, Entries all time, Last posted.
    await expect(business.getByRole('cell')).toHaveText([businessName, 'Active', '1', '0', '0', 'Never'])

    await tabs.getByRole('link', { name: 'Users' }).click()
    await page.getByLabel('Search users').fill(admin.email)
    await page.getByRole('button', { name: 'Search' }).click()
    const user = page.getByRole('row').filter({ hasText: admin.email })
    await expect(user).toBeVisible()
    await expect(user).not.toContainText('Never')
  })
})
