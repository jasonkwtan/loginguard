import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, test } from 'vitest'
import App from './App'

afterEach(cleanup)

test('exposes the introduction and topics as named regions in the main landmark', () => {
  render(<App />)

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
