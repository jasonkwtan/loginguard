import { expect, test } from '@playwright/test'

// Authentication requests carry credentials and session tokens.
test.use({ trace: 'off' })

test('a demo user can sign in, reload their account, and sign out', async ({
  page,
}) => {
  const email = process.env.LOGINGUARD_E2E_EMAIL
  const password = process.env.LOGINGUARD_E2E_PASSWORD
  if (!email || !password) throw new Error('Missing browser test credentials')

  await page.goto('/')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill('incorrect')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('alert')).toHaveText(
    'Email or password is incorrect.',
  )

  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(
    page.getByRole('region', { name: 'Your account' }),
  ).toContainText(email)

  await page.reload()
  await expect(
    page.getByRole('region', { name: 'Your account' }),
  ).toContainText(email)
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page.getByLabel('Email')).toBeVisible()
  await expect(page.getByText(email, { exact: true })).toHaveCount(0)

  await page.reload()
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible()
})
