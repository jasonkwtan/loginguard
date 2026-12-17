import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import AccountPanel from './AccountPanel'

const email = 'demo@example.test'
const fetchMock = vi.fn<typeof fetch>()

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function csrfResponse() {
  return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
}

async function submitSignIn() {
  fireEvent.change(await screen.findByLabelText('Email'), {
    target: { value: email },
  })
  fireEvent.change(screen.getByLabelText('Password'), {
    target: { value: 'example-password' },
  })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

test('restores an existing account when the panel opens', async () => {
  fetchMock.mockResolvedValueOnce(Response.json({ email }))
  render(<AccountPanel />)

  expect(await screen.findByText(email)).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
})

test('shows an unavailable session and lets the user retry', async () => {
  fetchMock
    .mockResolvedValueOnce(new Response(null, { status: 503 }))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
  render(<AccountPanel />)

  expect(await screen.findByText('Could not check your session.')).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeTruthy()
})

test('shows a generic error when credentials are rejected', async () => {
  fetchMock
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
  render(<AccountPanel />)

  await submitSignIn()
  expect((await screen.findByRole('alert')).textContent).toBe(
    'Email or password is incorrect.',
  )
  expect(screen.getByRole('button', { name: 'Sign in' })).toBeTruthy()
})

test('shows the account after sign-in and clears it after sign-out', async () => {
  fetchMock
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
  render(<AccountPanel />)

  await submitSignIn()
  expect(await screen.findByText(email)).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))
  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeTruthy()
  expect(screen.queryByText(email)).toBeNull()
  expect(fetchMock.mock.calls.map(([path]) => path)).toEqual([
    '/api/account',
    '/api/csrf',
    '/api/login',
    '/api/account',
    '/api/csrf',
    '/api/logout',
  ])
})

test('keeps the account visible if sign-out fails', async () => {
  fetchMock
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(csrfResponse())
    .mockRejectedValueOnce(new Error('Connection lost'))
  render(<AccountPanel />)

  fireEvent.click(await screen.findByRole('button', { name: 'Sign out' }))
  expect((await screen.findByRole('alert')).textContent).toBe(
    'Sign-out failed. Try again.',
  )
  expect(screen.getByText(email)).toBeTruthy()
})

test('revokes another session with CSRF and refreshes the list', async () => {
  const current = {
    handle: 'current',
    createdAt: '2026-01-01T00:00:00Z',
    lastAccessedAt: '2026-01-01T00:00:00Z',
    current: true,
  }
  const other = { ...current, handle: 'other', current: false }
  fetchMock
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(Response.json([current, other]))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json([current]))
  render(<AccountPanel />)
  fireEvent.click(await screen.findByRole('button', { name: 'View sessions' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Revoke session' }))
  await waitFor(() =>
    expect(screen.queryByRole('button', { name: 'Revoke session' })).toBeNull(),
  )
  expect(fetchMock).toHaveBeenCalledWith('/api/sessions/other', {
    method: 'DELETE',
    headers: { 'X-CSRF-TOKEN': 'test-token' },
    body: undefined,
  })
  expect(screen.queryByRole('button', { name: 'Revoke session' })).toBeNull()
})
