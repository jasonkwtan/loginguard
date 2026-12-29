import { expect, test } from 'vitest'
import { returnDestination } from './applicationRoutes'

test.each([
  ['/app/reports?period=week', '/app/reports?period=week'],
  ['/app/../other', '/app'],
  ['https://example.test/app', '/app'],
  ['//example.test/app', '/app'],
  ['/\\example.test/app', '/app'],
  ['/application', '/app'],
  ['/APP/admin', '/app'],
  ['/app/%2e%2e/other', '/app'],
  [
    '/app/admin?filter=a%2Fb&sort=recent',
    '/app/admin?filter=a%2Fb&sort=recent',
  ],
])('validates the return destination %s', (target, expected) => {
  expect(returnDestination(new URLSearchParams({ returnTo: target }))).toBe(
    expected,
  )
})
