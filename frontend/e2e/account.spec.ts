import AxeBuilder from '@axe-core/playwright'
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
  await expect(page).toHaveURL('/app')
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
  await expect(
    page.getByRole('button', { name: 'Sign in', exact: true }),
  ).toBeVisible()
})

test('a visitor can create an account and sign in', async ({ page }) => {
  const email = `signup-${crypto.randomUUID()}@example.test`
  const password = crypto.randomUUID()
  await page.goto('/')
  await page.getByRole('button', { name: 'Sign up' }).click()
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByLabel('Confirm password').fill('different password')
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('alert')).toHaveText('Passwords must match.')
  const results = await new AxeBuilder({ page }).analyze()
  expect(results.violations).toEqual([])
  await page.getByLabel('Confirm password').fill(password)
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByLabel('Email')).toHaveValue(email)
  await expect(page.getByLabel('Password', { exact: true })).toHaveValue('')
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(
    page.getByRole('region', { name: 'Your account' }),
  ).toContainText(email)
})

test('an owner can revoke another browser session', async ({
  page,
  browser,
  baseURL,
}) => {
  const email = `sessions-${crypto.randomUUID()}@example.test`
  const password = crypto.randomUUID()
  await page.goto('/')
  await page.getByRole('button', { name: 'Sign up' }).click()
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByLabel('Confirm password').fill(password)
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(
    page.getByRole('button', { name: 'Sign in', exact: true }),
  ).toBeVisible()
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByText(email, { exact: true })).toBeVisible()

  const other = await browser.newPage({ baseURL })
  try {
    await other.goto('/')
    await other.getByLabel('Email').fill(email)
    await other.getByLabel('Password', { exact: true }).fill(password)
    await other.getByRole('button', { name: 'Sign in' }).click()
    await expect(other.getByText(email, { exact: true })).toBeVisible()
    await page.getByRole('button', { name: 'View sessions' }).click()
    await page
      .getByRole('button', { name: 'Revoke session', exact: true })
      .click()
    await expect(
      page.getByRole('button', { name: 'Revoke session', exact: true }),
    ).toHaveCount(0)
    await other.getByRole('button', { name: 'View sessions' }).click()
    await expect(other.getByRole('button', { name: 'Sign in' })).toBeVisible()
    await expect(page.getByText(email, { exact: true })).toBeVisible()
  } finally {
    await other.close()
  }
})

test('a signed-out visitor returns to the protected path and query', async ({
  page,
}) => {
  const email = process.env.LOGINGUARD_E2E_EMAIL
  const password = process.env.LOGINGUARD_E2E_PASSWORD
  if (!email || !password) throw new Error('Missing browser test credentials')

  expect((await page.request.get('/api/account')).status()).toBe(401)
  await page.goto('/app/reports?period=week')
  await expect(page.getByLabel('Email')).toBeVisible()
  expect(new URL(page.url()).searchParams.get('returnTo')).toBe(
    '/app/reports?period=week',
  )
  await page.reload()
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL('/app/reports?period=week')
})
