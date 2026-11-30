import AxeBuilder from '@axe-core/playwright'
import { expect, test } from '@playwright/test'

test('the landing page reports health from the backend through Vite', async ({
  page,
}) => {
  const [health] = await Promise.all([
    page.waitForResponse('/api/health', { timeout: 10_000 }),
    page.goto('/'),
  ])

  expect(health.ok()).toBe(true)
  expect(await health.json()).toEqual({ status: 'UP' })
  await expect(page.getByRole('status')).toHaveText('Backend status: Up')
})

test('the landing page exposes its source link to keyboard users', async ({
  page,
}) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Explore how secure sign-in works.',
  )

  const source = page.getByRole('link', { name: 'Source on GitHub' })
  await page.keyboard.press('Tab')
  await expect(source).toBeFocused()
  await expect(source).toHaveAttribute(
    'href',
    'https://github.com/jasonkwtan/loginguard',
  )
})

test('the landing page passes automated WCAG accessibility checks', async ({
  page,
}, testInfo) => {
  await page.goto('/')
  await expect(page.getByRole('main')).toBeVisible()

  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze()
  await testInfo.attach('axe-violations', {
    body: JSON.stringify(results.violations, null, 2),
    contentType: 'application/json',
  })
  expect(results.violations).toEqual([])
})
