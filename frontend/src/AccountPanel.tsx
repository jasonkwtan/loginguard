import { type FormEvent, useEffect, useState } from 'react'

type Account =
  | { status: 'loading' | 'unavailable' | 'signed-out' }
  | { status: 'signed-in'; email: string }

async function readAccount(signal?: AbortSignal): Promise<Account> {
  const response = await fetch('/api/account', { signal })
  if (response.status === 401) return { status: 'signed-out' }
  if (!response.ok) return { status: 'unavailable' }

  const account: unknown = await response.json()
  if (
    typeof account === 'object' &&
    account !== null &&
    'email' in account &&
    typeof account.email === 'string'
  ) {
    return { status: 'signed-in', email: account.email }
  }
  return { status: 'unavailable' }
}

async function postWithCsrf(path: string, body?: URLSearchParams) {
  const response = await fetch('/api/csrf')
  if (!response.ok) throw new Error('Could not start a secure request')

  const csrf: unknown = await response.json()
  if (
    typeof csrf !== 'object' ||
    csrf === null ||
    !('headerName' in csrf) ||
    typeof csrf.headerName !== 'string' ||
    !('token' in csrf) ||
    typeof csrf.token !== 'string'
  ) {
    throw new Error('Invalid CSRF response')
  }
  return fetch(path, {
    method: 'POST',
    headers: { [csrf.headerName]: csrf.token },
    body,
  })
}

export default function AccountPanel() {
  const [account, setAccount] = useState<Account>({ status: 'loading' })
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

  async function refreshAccount() {
    setAccount({ status: 'loading' })
    setAccount(
      await readAccount().catch((): Account => ({ status: 'unavailable' })),
    )
  }

  async function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const email = form.get('email')
    const password = form.get('password')
    if (typeof email !== 'string' || typeof password !== 'string') return

    const body = new URLSearchParams({ email, password })
    setBusy(true)
    setError('')
    try {
      const response = await postWithCsrf('/api/login', body)
      if (response.status === 401) {
        setError('Email or password is incorrect.')
      } else if (response.status === 204) {
        await refreshAccount()
      } else {
        setError('Sign-in failed. Try again.')
      }
    } catch {
      setError('Sign-in failed. Try again.')
    } finally {
      setBusy(false)
    }
  }

  async function signOut() {
    setBusy(true)
    setError('')
    try {
      const response = await postWithCsrf('/api/logout')
      if (response.status === 204) {
        setAccount({ status: 'signed-out' })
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
        {account.status === 'signed-out' ? 'Sign in' : 'Your account'}
      </h2>
      {account.status === 'loading' && <p>Checking your session…</p>}
      {account.status === 'unavailable' && (
        <>
          <p>Could not check your session.</p>
          <button onClick={() => void refreshAccount()}>Try again</button>
        </>
      )}
      {account.status === 'signed-in' && (
        <>
          <p>{account.email}</p>
          <button disabled={busy} onClick={() => void signOut()}>
            {busy ? 'Signing out…' : 'Sign out'}
          </button>
        </>
      )}
      {account.status === 'signed-out' && (
        <form onSubmit={(event) => void signIn(event)}>
          <label>
            Email
            <input name="email" type="email" autoComplete="username" required />
          </label>
          <label>
            Password
            <input
              name="password"
              type="password"
              autoComplete="current-password"
              required
            />
          </label>
          <button disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
        </form>
      )}
      {error && <p role="alert">{error}</p>}
    </section>
  )
}
