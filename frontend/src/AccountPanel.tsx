import { useState } from 'react'
import { useAuth } from './authContext'
import { requestWithCsrf } from './requests'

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

export default function AccountPanel({ email }: { email: string }) {
  const { refreshAccount, signOut } = useAuth()
  const [signingOut, setSigningOut] = useState(false)
  const [error, setError] = useState('')

  async function endSession() {
    setSigningOut(true)
    setError('')
    try {
      if (!(await signOut())) setError('Sign-out failed. Try again.')
    } catch {
      setError('Sign-out failed. Try again.')
    } finally {
      setSigningOut(false)
    }
  }

  return (
    <section className="account" aria-labelledby="account-title">
      <h2 id="account-title">Your account</h2>
      <p className="account-email">{email}</p>
      <SessionManager
        onSessionEnded={() => void refreshAccount()}
        onSignOut={() => void endSession()}
        signingOut={signingOut}
      />
      {error && <p role="alert">{error}</p>}
    </section>
  )
}
