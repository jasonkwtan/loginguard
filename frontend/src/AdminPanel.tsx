import { useState } from 'react'
import { requestWithCsrf } from './requests'

type AdminUser = { id: string; email: string; canDelete: boolean }
type AdminSession = { handle: string; createdAt: string }
const usersPath = '/api/admin/users'

export default function AdminPanel({
  onSessionEnded,
}: {
  onSessionEnded: () => void
}) {
  const [users, setUsers] = useState<AdminUser[]>([])
  const [selected, setSelected] = useState<AdminUser>()
  const [sessions, setSessions] = useState<AdminSession[]>([])
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')

  function userPath(user: AdminUser) {
    return `${usersPath}/${encodeURIComponent(user.id)}`
  }

  async function run(action: () => Promise<void>) {
    setBusy(true)
    setMessage('')
    try {
      await action()
    } catch {
      setMessage('Admin request failed. Try again.')
    } finally {
      setBusy(false)
    }
  }

  function accepted(response: Response) {
    if (response.status === 401) {
      onSessionEnded()
      return false
    }
    if (!response.ok) throw new Error('Admin request failed')
    return true
  }

  async function loadUsers() {
    const response = await fetch(usersPath)
    if (accepted(response)) {
      const data = (await response.json()) as AdminUser[]
      setUsers(data)
      setSelected(undefined)
      setSessions([])
      if (data.length === 0) setMessage('No users found.')
    }
  }

  async function loadSessions(user: AdminUser) {
    const response = await fetch(`${userPath(user)}/sessions`)
    if (accepted(response)) {
      setSessions((await response.json()) as AdminSession[])
      setSelected(user)
    }
  }

  async function revoke(user: AdminUser, session: AdminSession) {
    const response = await requestWithCsrf(
      `${userPath(user)}/sessions/${encodeURIComponent(session.handle)}`,
      { method: 'DELETE' },
    )
    if (accepted(response)) {
      await loadSessions(user)
      setMessage('Session revoked.')
    }
  }

  async function deleteUser(user: AdminUser) {
    if (
      !window.confirm(
        `Delete ${user.email} permanently? This ends all sessions for this account.`,
      )
    )
      return
    const response = await requestWithCsrf(userPath(user), { method: 'DELETE' })
    if (accepted(response)) {
      await loadUsers()
      setMessage('Account deleted.')
    }
  }

  return (
    <section aria-labelledby="admin-users">
      <h2 id="admin-users">Users</h2>
      <button disabled={busy} onClick={() => void run(loadUsers)}>
        Load users
      </button>
      <ul className="session-list">
        {users.map((user) => (
          <li key={user.id}>
            <strong>{user.email}</strong>
            <button
              disabled={busy}
              onClick={() => void run(() => loadSessions(user))}
            >
              View sessions
            </button>
            {user.canDelete && (
              <button
                className="secondary-button"
                disabled={busy}
                onClick={() => void run(() => deleteUser(user))}
              >
                Delete account
              </button>
            )}
          </li>
        ))}
      </ul>
      {selected && (
        <section aria-label={`Sessions for ${selected.email}`}>
          <h3>Sessions for {selected.email}</h3>
          {sessions.length === 0 && <p>No active sessions.</p>}
          <ul className="session-list">
            {sessions.map((session) => (
              <li key={session.handle}>
                <time dateTime={session.createdAt}>
                  {new Date(session.createdAt).toLocaleString()}
                </time>
                <button
                  className="secondary-button"
                  disabled={busy}
                  onClick={() => void run(() => revoke(selected, session))}
                >
                  Revoke session
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
      <output>{message}</output>
    </section>
  )
}
