// @vitest-environment jsdom
import { expect, test } from 'vitest'
import { returnDestination } from './applicationRoutes'

test.each([
  ['/app/reports?period=week', '/app/reports?period=week'],
  ['/app/../other', '/app'],
  ['https://example.test/app', '/app'],
  ['//example.test/app', '/app'],
  ['/\\example.test/app', '/app'],
  ['/application', '/app'],
])('validates the return destination %s', (target, expected) => {
  expect(
    returnDestination('?' + new URLSearchParams({ returnTo: target })),
  ).toBe(expected)
})
