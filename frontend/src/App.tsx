import { useEffect, useState } from 'react'
import AccountPanel from './AccountPanel'
import './App.css'
import { isApplicationPath } from './applicationRoutes'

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
          <AccountPanel page="sign-in" />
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

export default function App() {
  const path = window.location.pathname
  if (!isApplicationPath(path)) return <Landing />

  const admin = path === '/app/admin'
  return (
    <main className="shell">
      <header className="shell-header">
        <a className="wordmark" href="/app">
          LoginGuard
        </a>
      </header>
      <section className="intro">
        <div className="intro-copy">
          <h1>{admin ? 'Lab administration' : 'Your application'}</h1>
          {!admin && <p>This workspace uses LoginGuard to sign you in.</p>}
        </div>
        <div className="sign-in-panel">
          <AccountPanel page={admin ? 'admin' : 'application'} />
        </div>
      </section>
    </main>
  )
}
