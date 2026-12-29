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

test('account administration revokes one or all sessions and confirms permanent deletion', async ({
  browser,
  baseURL,
  page,
}) => {
  const adminId = process.env.LOGINGUARD_ADMIN_ID
  test.skip(!adminId, 'Enable account administration on a disposable database')
  const adminEmail = process.env.LOGINGUARD_E2E_EMAIL
  const adminPassword = process.env.LOGINGUARD_E2E_PASSWORD
  if (!adminId || !adminEmail || !adminPassword) {
    throw new Error('Missing isolated admin test configuration')
  }
  const email = `lab-browser-${crypto.randomUUID()}@example.test`
  const password = crypto.randomUUID()
  const admin = await browser.newPage({ baseURL })
  const other = await browser.newPage({ baseURL })
  const api = '/api/admin/users'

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
          UPDATE users SET id = :'admin_id' WHERE email = :'admin_email';
          UPDATE users SET id = :'target_id' WHERE email = :'target_email';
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
      page.getByText('Account administration is unavailable.'),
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
    await admin.getByRole('link', { name: 'Account administration' }).click()
    await admin.getByRole('link', { name: email, exact: true }).click()
    await expect(admin).toHaveURL(`/app/admin/users/${targetId}`)
    await admin.reload()
    await expect(admin.getByRole('heading', { name: email })).toBeVisible()
    const sessions = admin.getByRole('region', {
      name: 'Sessions',
      exact: true,
    })
    const revoke = sessions.getByRole('button', {
      name: 'Revoke session',
      exact: true,
    })
    await expect(revoke).toHaveCount(2)
    await revoke.first().click()
    await expect(revoke).toHaveCount(1)
    expect((await other.request.get('/api/account')).status()).toBe(401)
    expect((await page.request.get('/api/account')).status()).toBe(200)

    await sessions.getByRole('button', { name: 'Revoke all sessions' }).click()
    await expect(sessions.getByText('No active sessions.')).toBeVisible()
    expect((await page.request.get('/api/account')).status()).toBe(401)
    await signIn(page, email, password)
    await admin.reload()
    await expect(revoke).toHaveCount(1)

    const deleteAccount = admin.getByRole('button', { name: 'Delete account' })
    admin.once('dialog', async (dialog) => {
      expect(dialog.message()).toContain(`Permanently delete ${email}?`)
      expect(dialog.message()).toContain('cannot be undone')
      await dialog.dismiss()
    })
    await deleteAccount.click()
    expect((await page.request.get('/api/account')).status()).toBe(200)
    await expect(admin.getByRole('heading', { name: email })).toBeVisible()

    admin.once('dialog', (dialog) => void dialog.accept())
    await deleteAccount.click()
    await expect(admin).toHaveURL('/app/admin')
    await expect(admin.getByText('Account deleted.')).toBeVisible()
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
