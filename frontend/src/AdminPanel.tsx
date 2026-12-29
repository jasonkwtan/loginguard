import { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { useAuth } from './authContext'
import { requestWithCsrf } from './requests'

type AdminUser = { id: string; email: string; canDelete: boolean }
type AdminSession = { handle: string; createdAt: string; current: boolean }

const adminPath = '/app/admin'
const usersPath = '/api/admin/users'

export function AdminDirectory() {
  const { refreshAccount } = useAuth()
  const { state } = useLocation() as { state: unknown }
  const accountDeleted =
    typeof state === 'object' &&
    state !== null &&
    'accountDeleted' in state &&
    state.accountDeleted === true
  const [users, setUsers] = useState<AdminUser[]>()
  const [error, setError] = useState('')

  useEffect(() => {
    const request = new AbortController()
    void fetch(usersPath, { signal: request.signal })
      .then(async (response) => {
        if (request.signal.aborted) return
        if (response.status === 401) {
          void refreshAccount()
          return
        }
        if (!response.ok) throw new Error('Directory request failed')
        const data = (await response.json()) as AdminUser[]
        if (!request.signal.aborted) setUsers(data)
      })
      .catch(() => {
        if (!request.signal.aborted) setError('Could not load users.')
      })
    return () => request.abort()
  }, [refreshAccount])

  return (
    <>
      <h1>Account administration</h1>
      {accountDeleted && <output>Account deleted.</output>}
      <section aria-labelledby="admin-users">
        <h2 id="admin-users">Users</h2>
        {error && <p role="alert">{error}</p>}
        {!users && !error && <output>Loading users…</output>}
        {users?.length === 0 && <p>No users found.</p>}
        {users && users.length > 0 && (
          <ul className="session-list">
            {users.map((user) => (
              <li key={user.id}>
                <Link to={`users/${encodeURIComponent(user.id)}`}>
                  {user.email}
                </Link>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  )
}

export function AdminUserRoute() {
  const { id } = useParams()
  if (!id) return null
  return <AdminUserDetail key={id} id={id} />
}

function AdminUserDetail({ id }: { id: string }) {
  const { refreshAccount } = useAuth()
  const navigate = useNavigate()
  const userPath = `${usersPath}/${encodeURIComponent(id)}`
  const sessionsPath = `${userPath}/sessions`
  const [user, setUser] = useState<AdminUser>()
  const [sessions, setSessions] = useState<AdminSession[]>([])
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    const request = new AbortController()
    const options = { signal: request.signal }
    void Promise.all([fetch(userPath, options), fetch(sessionsPath, options)])
      .then(async ([account, activeSessions]) => {
        if (request.signal.aborted) return
        if (account.status === 401 || activeSessions.status === 401) {
          void refreshAccount()
          return
        }
        if (!account.ok || !activeSessions.ok) {
          setError(
            account.status === 404
              ? 'Account not found.'
              : 'Could not load the account.',
          )
          return
        }
        const data = (await account.json()) as AdminUser
        const entries = (await activeSessions.json()) as AdminSession[]
        if (!request.signal.aborted) {
          setUser(data)
          setSessions(entries)
        }
      })
      .catch(() => {
        if (!request.signal.aborted) setError('Could not load the account.')
      })
    return () => request.abort()
  }, [refreshAccount, sessionsPath, userPath])

  async function mutate(path: string, onSuccess: () => void) {
    setBusy(true)
    setNotice('')
    setError('')
    try {
      const response = await requestWithCsrf(path, { method: 'DELETE' })
      if (response.status === 401) void refreshAccount()
      else if (response.status === 204) onSuccess()
      else setError('Could not complete the account action.')
    } catch {
      setError('Could not complete the account action.')
    } finally {
      setBusy(false)
    }
  }

  function revoke(session: AdminSession) {
    return mutate(
      `${sessionsPath}/${encodeURIComponent(session.handle)}`,
      () => {
        if (session.current) {
          void refreshAccount()
          return
        }
        setSessions((entries) =>
          entries.filter((entry) => entry.handle !== session.handle),
        )
        setNotice('Session revoked.')
      },
    )
  }

  function revokeAll() {
    return mutate(sessionsPath, () => {
      if (sessions.some((session) => session.current)) {
        void refreshAccount()
        return
      }
      setSessions([])
      setNotice('All sessions revoked.')
    })
  }

  function deleteUser(account: AdminUser) {
    if (
      !window.confirm(
        `Permanently delete ${account.email}? This removes the account and all its stored sessions. It cannot be undone.`,
      )
    )
      return
    void mutate(userPath, () => {
      void navigate(adminPath, {
        replace: true,
        state: { accountDeleted: true },
      })
    })
  }

  return (
    <>
      <Link to={adminPath}>Back to users</Link>
      <h1>{user?.email ?? 'User account'}</h1>
      {error && <p role="alert">{error}</p>}
      {!user && !error && <output>Loading account…</output>}
      {user && (
        <>
          <section aria-labelledby="admin-user-sessions">
            <h2 id="admin-user-sessions">Sessions</h2>
            {sessions.length === 0 ? (
              <p>No active sessions.</p>
            ) : (
              <>
                <button disabled={busy} onClick={() => void revokeAll()}>
                  Revoke all sessions
                </button>
                <ul className="session-list">
                  {sessions.map((session) => (
                    <li key={session.handle}>
                      <time dateTime={session.createdAt}>
                        {new Date(session.createdAt).toLocaleString()}
                      </time>
                      {session.current && <span>Current session</span>}
                      <button
                        className="secondary-button"
                        disabled={busy}
                        onClick={() => void revoke(session)}
                      >
                        Revoke session
                      </button>
                    </li>
                  ))}
                </ul>
              </>
            )}
            <output>{notice}</output>
          </section>
          <section aria-labelledby="admin-user-deletion">
            <h2 id="admin-user-deletion">Permanent deletion</h2>
            {user.canDelete ? (
              <>
                <p>
                  Deleting this account also removes all its stored sessions.
                </p>
                <button
                  className="secondary-button"
                  disabled={busy}
                  onClick={() => deleteUser(user)}
                >
                  Delete account
                </button>
              </>
            ) : (
              <p>
                The configured administrator account is protected from deletion.
              </p>
            )}
          </section>
        </>
      )}
    </>
  )
}
