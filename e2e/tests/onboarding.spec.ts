// DESIGN.md §9: a system admin onboards a business → the invitation link (read from Mailpit) → activate → the new
// business admin works in that business and can sign in again with the new password.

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
    await dialog.getByRole('button', { name: 'Onboard', exact: true }).click()
    await expect(page).toHaveURL(/\/admin\/businesses\/\d+$/)
    await expect(page.getByRole('heading', { name: businessName })).toBeVisible()
    await signOut(page)
  })

  const activation = linkIn(await latestEmailTo(request, admin.email), '/activate')

  await test.step('the new admin activates from the email link', async () => {
    await page.goto(activation)
    await page.getByLabel('Your name').fill(admin.name)
    await page.getByLabel('Password', { exact: true }).fill(admin.password)
    await page.getByLabel('Repeat the password').fill(admin.password)
    await page.getByRole('button', { name: 'Activate account' }).click()
    // One business, so the app goes straight to it.
    await expect(page).toHaveURL(/\/b\/\d+$/)
    await expect(page.getByRole('banner')).toContainText(businessName)
  })

  await test.step('the link is single use', async () => {
    await signOut(page)
    await page.goto(activation)
    await page.getByLabel('Your name').fill(admin.name)
    await page.getByLabel('Password', { exact: true }).fill(admin.password)
    await page.getByLabel('Repeat the password').fill(admin.password)
    await page.getByRole('button', { name: 'Activate account' }).click()
    await expect(page.getByRole('heading', { name: "This invitation doesn't work" })).toBeVisible()
  })

  await test.step('the new admin signs in with the new password', async () => {
    await signIn(page, admin.email, admin.password)
    await expect(page).toHaveURL(/\/b\/\d+$/)
    await expect(page.getByRole('banner')).toContainText(businessName)
  })
})
