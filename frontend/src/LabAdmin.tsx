import { useState } from 'react'
import { requestWithCsrf } from './requests'

type LabUser = { id: string; email: string; disposable: boolean }
type LabSession = { handle: string; createdAt: string }
const usersPath = '/api/lab/admin/users'

export default function LabAdmin({
  onSessionEnded,
}: {
  onSessionEnded: () => void
}) {
  const [users, setUsers] = useState<LabUser[]>([])
  const [selected, setSelected] = useState<LabUser>()
  const [sessions, setSessions] = useState<LabSession[]>([])
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')

  function userPath(user: LabUser) {
    return `${usersPath}/${encodeURIComponent(user.id)}`
  }

  async function run(action: () => Promise<void>) {
    setBusy(true)
    setMessage('')
    try {
      await action()
    } catch {
      setMessage('Lab request failed. Try again.')
    } finally {
      setBusy(false)
    }
  }

  function accepted(response: Response) {
    if (response.status === 401) {
      onSessionEnded()
      return false
    }
    if (!response.ok) throw new Error('Lab request failed')
    return true
  }

  async function loadUsers() {
    const response = await fetch(usersPath)
    if (accepted(response)) {
      const data = (await response.json()) as LabUser[]
      setUsers(data)
      setSelected(undefined)
      setSessions([])
      if (data.length === 0) setMessage('No users found.')
    }
  }

  async function loadSessions(user: LabUser) {
    const response = await fetch(`${userPath(user)}/sessions`)
    if (accepted(response)) {
      setSessions((await response.json()) as LabSession[])
      setSelected(user)
    }
  }

  async function revoke(user: LabUser, session: LabSession) {
    const response = await requestWithCsrf(
      `${userPath(user)}/sessions/${encodeURIComponent(session.handle)}`,
      { method: 'DELETE' },
    )
    if (accepted(response)) {
      await loadSessions(user)
      setMessage('Session revoked.')
    }
  }

  async function deleteUser(user: LabUser) {
    if (!window.confirm(`Delete the test account ${user.email}?`)) return
    const response = await requestWithCsrf(userPath(user), { method: 'DELETE' })
    if (accepted(response)) {
      await loadUsers()
      setMessage('Test account deleted.')
    }
  }

  return (
    <section aria-labelledby="lab-users">
      <h3 id="lab-users">Users</h3>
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
            {user.disposable && (
              <button
                className="secondary-button"
                disabled={busy}
                onClick={() => void run(() => deleteUser(user))}
              >
                Delete test account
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
