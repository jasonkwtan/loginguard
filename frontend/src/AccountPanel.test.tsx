import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { MemoryRouter } from 'react-router'
import App from './App'

const email = 'demo@example.test'
const fetchMock = vi.fn<typeof fetch>()
const currentSession = {
  handle: 'current',
  createdAt: '2026-01-01T00:00:00Z',
  lastAccessedAt: '2026-01-01T01:00:00Z',
  current: true,
}
const otherSession = { ...currentSession, handle: 'other', current: false }

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', (path: RequestInfo | URL, init?: RequestInit) =>
    path === '/api/health'
      ? Promise.resolve(Response.json({ status: 'UP' }))
      : init
        ? fetchMock(path, init)
        : fetchMock(path),
  )
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function renderApplication(path = '/app') {
  render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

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
  renderApplication()

  expect(await screen.findByText(email)).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
})

test('shows an unavailable session and lets the user retry', async () => {
  fetchMock
    .mockResolvedValueOnce(new Response(null, { status: 503 }))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
  renderApplication()

  expect(await screen.findByText('Could not check your session.')).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeTruthy()
})

test('shows a generic error when credentials are rejected', async () => {
  fetchMock
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
  renderApplication()

  await submitSignIn()
  expect((await screen.findByRole('alert')).textContent).toBe(
    'Email or password is incorrect.',
  )
  expect(screen.getByRole('button', { name: 'Sign in' })).toBeTruthy()
})

test('tells the user when to retry a throttled sign-in', async () => {
  fetchMock
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(
      new Response(null, { status: 429, headers: { 'Retry-After': '2' } }),
    )
  renderApplication()

  await submitSignIn()
  expect((await screen.findByRole('alert')).textContent).toBe(
    'Too many sign-in attempts. Try again in 2 seconds.',
  )
})

test('shows the account after sign-in and clears it after sign-out', async () => {
  fetchMock
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
  renderApplication()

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
  renderApplication()

  fireEvent.click(await screen.findByRole('button', { name: 'Sign out' }))
  expect((await screen.findByRole('alert')).textContent).toBe(
    'Sign-out failed. Try again.',
  )
  expect(screen.getByText(email)).toBeTruthy()
})

test('revokes another session with CSRF and refreshes the list', async () => {
  fetchMock
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(Response.json([currentSession, otherSession]))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json([currentSession]))
  renderApplication()
  fireEvent.click(await screen.findByRole('button', { name: 'View sessions' }))
  const revoke = await screen.findByRole('button', { name: 'Revoke session' })
  expect(screen.getAllByText(/Last accessed/)).toHaveLength(2)
  fireEvent.click(revoke)
  await waitFor(() =>
    expect(screen.queryByRole('button', { name: 'Revoke session' })).toBeNull(),
  )
  expect(fetchMock).toHaveBeenCalledWith('/api/sessions/other', {
    method: 'DELETE',
    headers: { 'X-CSRF-TOKEN': 'test-token' },
    body: undefined,
  })
  expect(
    screen.getByRole('button', { name: 'Revoke current session' }),
  ).toBeTruthy()
})

test('revoking the current session returns to sign in', async () => {
  fetchMock
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(Response.json([currentSession, otherSession]))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
  renderApplication()
  fireEvent.click(await screen.findByRole('button', { name: 'View sessions' }))
  fireEvent.click(
    await screen.findByRole('button', { name: 'Revoke current session' }),
  )
  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeTruthy()
  expect(screen.queryByText(email)).toBeNull()
  expect(fetchMock).toHaveBeenCalledWith('/api/sessions/current', {
    method: 'DELETE',
    headers: { 'X-CSRF-TOKEN': 'test-token' },
    body: undefined,
  })
})

test('keeps the session list visible if revocation fails', async () => {
  fetchMock
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(Response.json([currentSession, otherSession]))
    .mockResolvedValueOnce(csrfResponse())
    .mockResolvedValueOnce(new Response(null, { status: 404 }))
  renderApplication()
  fireEvent.click(await screen.findByRole('button', { name: 'View sessions' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Revoke session' }))
  expect((await screen.findByRole('alert')).textContent).toBe(
    'Could not revoke session. Refresh and try again.',
  )
  expect(screen.getByRole('button', { name: 'Revoke session' })).toBeTruthy()
  expect(screen.getByText(email)).toBeTruthy()
  expect(fetchMock).toHaveBeenCalledTimes(4)
})

test('an ordinary session cannot render the nested lab admin routes', async () => {
  fetchMock.mockResolvedValueOnce(Response.json({ email }))
  renderApplication('/app/admin/users?sort=recent')

  expect(
    await screen.findByRole('heading', {
      name: 'Account administration is unavailable.',
    }),
  ).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Load users' })).toBeNull()
  expect(fetchMock).toHaveBeenCalledTimes(1)
})

test('a rejected protected read clears previously displayed account state', async () => {
  fetchMock
    .mockResolvedValueOnce(Response.json({ email }))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
  renderApplication('/app/reports?period=week')

  fireEvent.click(await screen.findByRole('button', { name: 'View sessions' }))
  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeTruthy()
  expect(screen.queryByText(email)).toBeNull()
})
