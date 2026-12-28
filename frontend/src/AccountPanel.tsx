import { type FormEvent, useEffect, useState } from 'react'
import LabAdmin from './LabAdmin'
import { requestWithCsrf } from './requests'
import { returnDestination } from './applicationRoutes'

type Account =
  | { status: 'loading' | 'unavailable' }
  | { status: 'signed-out'; signupEnabled: boolean }
  | { status: 'signed-in'; email: string; labAdmin: boolean }

async function readAccount(signal?: AbortSignal): Promise<Account> {
  const response = await fetch('/api/account', { signal })
  if (response.status === 401)
    return {
      status: 'signed-out',
      signupEnabled: response.headers.get('Signup-Enabled') === 'true',
    }
  if (!response.ok) return { status: 'unavailable' }

  const account: unknown = await response.json()
  if (
    typeof account === 'object' &&
    account !== null &&
    'email' in account &&
    typeof account.email === 'string'
  ) {
    return {
      status: 'signed-in',
      email: account.email,
      labAdmin: 'labAdmin' in account && account.labAdmin === true,
    }
  }
  return { status: 'unavailable' }
}

type Session = {
  handle: string
  createdAt: string
  lastAccessedAt: string
  current: boolean
}

function isSession(value: unknown): value is Session {
  return (
    typeof value === 'object' &&
    value !== null &&
    'handle' in value &&
    typeof value.handle === 'string' &&
    'createdAt' in value &&
    typeof value.createdAt === 'string' &&
    'lastAccessedAt' in value &&
    typeof value.lastAccessedAt === 'string' &&
    'current' in value &&
    typeof value.current === 'boolean'
  )
}

function SessionManager({
  onSessionEnded,
  onSignOut,
  signingOut,
}: {
  onSessionEnded: () => void
  onSignOut: () => void
  signingOut: boolean
}) {
  const [sessions, setSessions] = useState<Session[] | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function loadSessions() {
    setBusy(true)
    setError('')
    try {
      const response = await fetch('/api/sessions')
      if (response.status === 401) {
        onSessionEnded()
        return
      }
      const data: unknown = response.ok ? await response.json() : null
      if (!Array.isArray(data) || !data.every(isSession)) {
        throw new Error('Invalid sessions')
      }
      setSessions(data)
    } catch {
      setError('Could not load sessions. Try again.')
    } finally {
      setBusy(false)
    }
  }

  async function revoke(session: Session) {
    setBusy(true)
    setError('')
    try {
      const response = await requestWithCsrf(
        `/api/sessions/${encodeURIComponent(session.handle)}`,
        { method: 'DELETE' },
      )
      if (response.status === 401) {
        onSessionEnded()
      } else if (response.status === 204) {
        if (session.current) onSessionEnded()
        else await loadSessions()
      } else {
        setError('Could not revoke session. Refresh and try again.')
      }
    } catch {
      setError('Could not revoke session. Try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div>
      <div className="account-actions">
        <button
          type="button"
          disabled={busy || signingOut}
          onClick={() => void loadSessions()}
        >
          {sessions ? 'Refresh sessions' : 'View sessions'}
        </button>
        <button
          className="secondary-button"
          type="button"
          disabled={busy || signingOut}
          onClick={onSignOut}
        >
          {signingOut ? 'Signing out…' : 'Sign out'}
        </button>
      </div>
      {sessions && (
        <ul className="session-list" aria-label="Active sessions">
          {sessions.map((session) => (
            <li key={session.handle}>
              <strong>
                {session.current ? 'Current session' : 'Other session'}
              </strong>
              <div className="session-times">
                <div>
                  Created{' '}
                  <time dateTime={session.createdAt}>
                    {new Date(session.createdAt).toLocaleString()}
                  </time>
                </div>
                <div>
                  Last accessed{' '}
                  <time dateTime={session.lastAccessedAt}>
                    {new Date(session.lastAccessedAt).toLocaleString()}
                  </time>
                </div>
              </div>
              <button
                className="secondary-button"
                type="button"
                disabled={busy || signingOut}
                onClick={() => void revoke(session)}
              >
                {session.current ? 'Revoke current session' : 'Revoke session'}
              </button>
            </li>
          ))}
        </ul>
      )}
      {error && <p role="alert">{error}</p>}
    </div>
  )
}

export default function AccountPanel({
  page,
}: {
  page?: 'sign-in' | 'application' | 'admin'
}) {
  const [account, setAccount] = useState<Account>({ status: 'loading' })
  const [signup, setSignup] = useState(false)
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    void readAccount(controller.signal)
      .catch((): Account => ({ status: 'unavailable' }))
      .then((result) => {
        if (!controller.signal.aborted) setAccount(result)
      })
    return () => controller.abort()
  }, [])

  useEffect(() => {
    if (page === 'sign-in' && account.status === 'signed-in') {
      window.location.replace(returnDestination(window.location.search))
    } else if (page && page !== 'sign-in' && account.status === 'signed-out') {
      const returnTo = window.location.pathname + window.location.search
      window.location.replace('/?' + new URLSearchParams({ returnTo }))
    }
  }, [account.status, page])

  async function refreshAccount() {
    setAccount({ status: 'loading' })
    setAccount(
      await readAccount().catch((): Account => ({ status: 'unavailable' })),
    )
  }

  async function submitCredentials(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const email = form.get('email')
    const password = form.get('password')
    if (typeof email !== 'string' || typeof password !== 'string') return

    setNotice('')
    if (signup && password !== form.get('confirmation')) {
      setError('Passwords must match.')
      return
    }
    const failure = signup
      ? 'Sign-up failed. Try again.'
      : 'Sign-in failed. Try again.'
    setBusy(true)
    setError('')
    try {
      if (signup) {
        const response = await requestWithCsrf('/api/signup', {
          body: new URLSearchParams({ email, password }),
        })
        if (response.status === 204) {
          setSignup(false)
          setNotice(
            'If this email was available, your account is ready. Sign in to continue.',
          )
        } else {
          setError(
            response.status === 400
              ? 'Check your email and password requirements.'
              : failure,
          )
        }
        return
      }
      const response = await requestWithCsrf('/api/login', {
        body: new URLSearchParams({ email, password }),
      })
      if (response.status === 401) {
        setError('Email or password is incorrect.')
      } else if (response.status === 429) {
        const seconds = Number(response.headers.get('Retry-After'))
        const retry =
          Number.isSafeInteger(seconds) && seconds > 0
            ? `Try again in ${seconds} ${seconds === 1 ? 'second' : 'seconds'}.`
            : 'Try again shortly.'
        setError(`Too many sign-in attempts. ${retry}`)
      } else if (response.status === 204) {
        if (page === 'sign-in')
          window.location.replace(returnDestination(window.location.search))
        else await refreshAccount()
      } else {
        setError(failure)
      }
    } catch {
      setError(failure)
    } finally {
      setBusy(false)
    }
  }

  async function signOut() {
    setBusy(true)
    setError('')
    try {
      const response = await requestWithCsrf('/api/logout')
      if (response.status === 204 && page && page !== 'sign-in') {
        window.location.replace('/')
      } else if (response.status === 204) {
        setAccount({
          status: 'signed-out',
          signupEnabled: response.headers.get('Signup-Enabled') === 'true',
        })
      } else {
        setError('Sign-out failed. Try again.')
      }
    } catch {
      setError('Sign-out failed. Try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="account" aria-labelledby="account-title">
      <h2 id="account-title">
        {account.status === 'signed-out' &&
        (!page || page === 'sign-in') &&
        (!page || page === 'sign-in')
          ? signup
            ? 'Create account'
            : 'Sign in'
          : 'Your account'}
      </h2>
      {account.status === 'loading' && <p>Checking your session…</p>}
      {account.status === 'unavailable' && (
        <>
          <p>Could not check your session.</p>
          <button onClick={() => void refreshAccount()}>Try again</button>
        </>
      )}
      {account.status === 'signed-in' && page !== 'sign-in' && (
        <>
          <p className="account-email">{account.email}</p>
          {page === 'application' && account.labAdmin && (
            <p>
              <a href="/app/admin">Lab administration</a>
            </p>
          )}
          {page === 'admin' &&
            (account.labAdmin ? (
              <LabAdmin onSessionEnded={() => void refreshAccount()} />
            ) : (
              <p>Lab administration is unavailable.</p>
            ))}
          <SessionManager
            onSessionEnded={() => void refreshAccount()}
            onSignOut={() => void signOut()}
            signingOut={busy}
          />
        </>
      )}
      {account.status === 'signed-out' && (!page || page === 'sign-in') && (
        <form onSubmit={(event) => void submitCredentials(event)}>
          {notice && <output>{notice}</output>}
          <label>
            Email
            <input
              name="email"
              maxLength={254}
              type="email"
              autoComplete="username"
              required
            />
          </label>
          <div className="password-field">
            <label>
              Password
              <input
                name="password"
                type="password"
                key={signup ? 'new' : 'current'}
                autoComplete={signup ? 'new-password' : 'current-password'}
                aria-describedby={signup ? 'password-help' : undefined}
                required
              />
            </label>
            {signup && (
              <small id="password-help">Use 12 to 128 characters.</small>
            )}
          </div>
          {signup && (
            <label>
              Confirm password
              <input
                type="password"
                name="confirmation"
                autoComplete="new-password"
                required
              />
            </label>
          )}
          <div className="account-actions">
            <button type="submit" disabled={busy}>
              {signup
                ? busy
                  ? 'Creating account…'
                  : 'Create account'
                : busy
                  ? 'Signing in…'
                  : 'Sign in'}
            </button>
            {account.signupEnabled && (
              <button
                className="secondary-button"
                type="button"
                disabled={busy}
                onClick={() => {
                  setError('')
                  setNotice('')
                  setSignup(!signup)
                }}
              >
                {signup ? 'Back to sign in' : 'Sign up'}
              </button>
            )}
          </div>
        </form>
      )}
      {error && <p role="alert">{error}</p>}
    </section>
  )
}
