import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { MemoryRouter } from 'react-router'
import App from './App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

test('exposes the introduction and topics as named regions in the main landmark', () => {
  vi.stubGlobal('fetch', () => new Promise<Response>(() => undefined))
  render(
    <MemoryRouter>
      <App />
    </MemoryRouter>,
  )

  const main = within(screen.getByRole('main'))
  const intro = main.getByRole('region', {
    name: 'Explore how secure sign-in works.',
  })
  expect(within(intro).getByRole('heading', { level: 1 })).toBeTruthy()

  const focus = main.getByRole('region', { name: 'Project focus' })
  expect(
    within(focus)
      .getAllByRole('term')
      .map((term) => term.textContent),
  ).toEqual(['Browser sessions', 'CSRF protection', 'Login abuse'])
  expect(within(focus).getAllByRole('definition')).toHaveLength(3)
})
