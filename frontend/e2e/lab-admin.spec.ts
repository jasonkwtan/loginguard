import { execFileSync } from 'node:child_process'
import { expect, test, type Page } from '@playwright/test'

test.use({ trace: 'off' })

async function signIn(page: Page, email: string, password: string) {
  await page.goto('/')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL('/app')
}

test('lab administration revokes a selected session and deletes a disposable user', async ({
  browser,
  baseURL,
  page,
}) => {
  const adminId = process.env.LOGINGUARD_LAB_ADMIN_ID
  test.skip(!adminId, 'Enable the lab profile on a disposable database')
  const adminEmail = process.env.LOGINGUARD_E2E_EMAIL
  const adminPassword = process.env.LOGINGUARD_E2E_PASSWORD
  if (!adminId || !adminEmail || !adminPassword) {
    throw new Error('Missing isolated admin test configuration')
  }
  const email = `lab-browser-${crypto.randomUUID()}@example.test`
  const password = crypto.randomUUID()
  const admin = await browser.newPage({ baseURL })
  const other = await browser.newPage({ baseURL })
  const api = '/api/lab/admin/users'

  try {
    expect((await page.request.get(api)).status()).toBe(401)
    await page.goto('/')
    await page.getByRole('button', { name: 'Sign up' }).click()
    await page.getByLabel('Email').fill(email)
    await page.getByLabel('Password', { exact: true }).fill(password)
    await page.getByLabel('Confirm password').fill(password)
    await page.getByRole('button', { name: 'Create account' }).click()
    await expect(
      page.getByText(
        'If this email was available, your account is ready. Sign in to continue.',
      ),
    ).toBeVisible()

    // Only this opt-in test uses SQL and it must run on a disposable database.
    const targetId = crypto.randomUUID()
    const fixtureUpdates = execFileSync(
      'psql',
      [
        '-X',
        '-v',
        'ON_ERROR_STOP=1',
        '-h',
        '127.0.0.1',
        '-p',
        process.env.POSTGRES_PORT ?? '15432',
        '-U',
        process.env.POSTGRES_USER ?? '',
        '-d',
        process.env.POSTGRES_DB ?? '',
        '-v',
        `admin_id=${adminId}`,
        '-v',
        `admin_email=${adminEmail}`,
        '-v',
        `target_id=${targetId}`,
        '-v',
        `target_email=${email}`,
      ],
      {
        env: { ...process.env, PGPASSWORD: process.env.POSTGRES_PASSWORD },
        input: `
          UPDATE users SET id = :'admin_id', disposable = false WHERE email = :'admin_email';
          UPDATE users SET id = :'target_id', disposable = true WHERE email = :'target_email';
        `,
        encoding: 'utf8',
        stdio: ['pipe', 'pipe', 'pipe'],
      },
    )

    expect(fixtureUpdates.trim().split('\n')).toEqual(['UPDATE 1', 'UPDATE 1'])

    await signIn(page, email, password)
    await signIn(other, email, password)
    await page.goto('/app/admin')
    await expect(
      page.getByText('Lab administration is unavailable.'),
    ).toBeVisible()
    expect((await page.request.get(api)).status()).toBe(403)
    const csrf = (await (await page.request.get('/api/csrf')).json()) as {
      headerName: string
      token: string
    }
    expect(
      (
        await page.request.delete(`${api}/${targetId}`, {
          headers: { [csrf.headerName]: csrf.token },
        })
      ).status(),
    ).toBe(403)

    await signIn(admin, adminEmail, adminPassword)
    await admin.getByRole('link', { name: 'Lab administration' }).click()
    await admin.getByRole('button', { name: 'Load users' }).click()
    const target = admin.getByRole('listitem').filter({ hasText: email })
    await target.getByRole('button', { name: 'View sessions' }).click()
    const sessions = admin.getByRole('region', {
      name: `Sessions for ${email}`,
    })
    const revoke = sessions.getByRole('button', { name: 'Revoke session' })
    await expect(revoke).toHaveCount(2)
    await revoke.first().click()
    await expect(revoke).toHaveCount(1)
    expect((await other.request.get('/api/account')).status()).toBe(401)
    expect((await page.request.get('/api/account')).status()).toBe(200)
    await other.reload()
    await expect(other.getByLabel('Email')).toBeVisible()

    admin.once('dialog', (dialog) => void dialog.accept())
    await target.getByRole('button', { name: 'Delete test account' }).click()
    await expect(admin.getByText('Test account deleted.')).toBeVisible()
    expect((await page.request.get('/api/account')).status()).toBe(401)
    await page.reload()
    await expect(page.getByLabel('Email')).toBeVisible()
    await page.getByLabel('Email').fill(email)
    await page.getByLabel('Password').fill(password)
    await page.getByRole('button', { name: 'Sign in' }).click()
    await expect(page.getByRole('alert')).toHaveText(
      'Email or password is incorrect.',
    )
  } finally {
    await admin.close()
    await other.close()
  }
})
