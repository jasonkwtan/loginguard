import { useEffect, useState } from 'react'
import {
  Link,
  Navigate,
  Outlet,
  Route,
  Routes,
  useLocation,
  useSearchParams,
} from 'react-router'
import AccountPanel from './AccountPanel'
import { useAuth } from './authContext'
import { AuthProvider } from './AuthProvider'
import { AdminDirectory, AdminUserRoute } from './AdminPanel'
import SignInPanel from './SignInPanel'
import './App.css'
import { applicationPath, returnDestination } from './applicationRoutes'

function Landing() {
  const [backendStatus, setBackendStatus] = useState('Checking…')

  useEffect(() => {
    const controller = new AbortController()

    fetch('/api/health', { signal: controller.signal })
      .then(async (response) => {
        const health: unknown = response.ok ? await response.json() : null
        const up =
          typeof health === 'object' &&
          health !== null &&
          'status' in health &&
          health.status === 'UP'

        if (!controller.signal.aborted) {
          setBackendStatus(up ? 'Up' : 'Unavailable')
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setBackendStatus('Unavailable')
        }
      })

    return () => controller.abort()
  }, [])

  return (
    <main className="shell">
      <header className="shell-header">
        <span className="wordmark">LoginGuard</span>
        <a href="https://github.com/jasonkwtan/loginguard">Source on GitHub</a>
      </header>

      <section className="intro" aria-labelledby="intro-title">
        <div className="intro-copy">
          <h1 id="intro-title">
            Explore how secure <span>sign-in</span> works.
          </h1>
          <p>
            LoginGuard is a learning project for browser authentication, login
            security, and bot protection with Spring Boot and React.
          </p>
          <p>
            <output>Backend status: {backendStatus}</output>
          </p>
        </div>
        <div className="sign-in-panel">
          <div className="lock-illustration" aria-hidden="true">
            <span className="lock" />
          </div>
          <SignInRoute />
        </div>
      </section>

      <section className="focus" aria-labelledby="focus-title">
        <h2 id="focus-title">Project focus</h2>
        <dl>
          <div>
            <dt>Browser sessions</dt>
            <dd>
              Keep signed-in state on the server and connect it to the browser
              with a cookie.
            </dd>
          </div>
          <div>
            <dt>CSRF protection</dt>
            <dd>
              Protect requests that change data from being triggered by another
              site.
            </dd>
          </div>
          <div>
            <dt>Login abuse</dt>
            <dd>Explore ways to slow automated login attempts.</dd>
          </div>
        </dl>
      </section>
    </main>
  )
}

function SessionStatus() {
  const { account, refreshAccount } = useAuth()
  if (account.status === 'loading')
    return <output>Checking your session…</output>

  return (
    <>
      <p role="alert">Could not check your session.</p>
      <button type="button" onClick={() => void refreshAccount()}>
        Try again
      </button>
    </>
  )
}

function SignInRoute() {
  const { account } = useAuth()
  const [search] = useSearchParams()

  if (account.status === 'signed-in') {
    return <Navigate to={returnDestination(search)} replace />
  }
  if (account.status === 'signed-out') {
    return <SignInPanel signupEnabled={account.signupEnabled} />
  }
  return <SessionStatus />
}

function RequireSession() {
  const { account } = useAuth()
  const { pathname, search } = useLocation()

  if (account.status === 'signed-out') {
    const query = new URLSearchParams({ returnTo: pathname + search })
    return <Navigate to={{ pathname: '/', search: query.toString() }} replace />
  }
  if (account.status === 'signed-in') return <Outlet />

  return (
    <main className="shell">
      <SessionStatus />
    </main>
  )
}

function RequireAccountAdmin() {
  const { account } = useAuth()

  if (account.status === 'signed-in' && account.accountAdmin) return <Outlet />
  return <h1>Account administration is unavailable.</h1>
}

function ApplicationLayout() {
  const { account } = useAuth()
  if (account.status !== 'signed-in') return null

  return (
    <main className="shell">
      <header className="shell-header">
        <Link className="wordmark" to={applicationPath}>
          LoginGuard
        </Link>
        {account.accountAdmin && (
          <Link to="/app/admin">Account administration</Link>
        )}
      </header>
      <section className="intro">
        <div className="intro-copy">
          <Outlet />
        </div>
        <div className="sign-in-panel">
          <AccountPanel email={account.email} />
        </div>
      </section>
    </main>
  )
}

function ApplicationHome() {
  return (
    <>
      <h1>Your application</h1>
      <p>This workspace uses LoginGuard to sign you in.</p>
    </>
  )
}

export default function App() {
  return (
    <AuthProvider>
      <Routes>
        <Route path="/" element={<Landing />} />
        <Route element={<RequireSession />}>
          <Route
            path={applicationPath}
            caseSensitive
            element={<ApplicationLayout />}
          >
            <Route element={<RequireAccountAdmin />}>
              <Route path="admin">
                <Route index element={<AdminDirectory />} />
                <Route path="users/:id" element={<AdminUserRoute />} />
                <Route path="*" element={<h1>Admin page not found.</h1>} />
              </Route>
            </Route>
            <Route path="*" element={<ApplicationHome />} />
          </Route>
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </AuthProvider>
  )
}
