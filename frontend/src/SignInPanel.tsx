import { type FormEvent, useState } from 'react'
import { useAuth } from './authContext'
import { requestWithCsrf } from './requests'

export default function SignInPanel({
  signupEnabled,
}: {
  signupEnabled: boolean
}) {
  const { signIn } = useAuth()
  const [signup, setSignup] = useState(false)
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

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
      const response = await signIn(new URLSearchParams({ email, password }))
      if (response.status === 401) {
        setError('Email or password is incorrect.')
      } else if (response.status === 429) {
        const seconds = Number(response.headers.get('Retry-After'))
        const retry =
          Number.isSafeInteger(seconds) && seconds > 0
            ? `Try again in ${seconds} ${seconds === 1 ? 'second' : 'seconds'}.`
            : 'Try again shortly.'
        setError(`Too many sign-in attempts. ${retry}`)
      } else if (response.status !== 204) {
        setError(failure)
      }
    } catch {
      setError(failure)
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="account" aria-labelledby="account-title">
      <h2 id="account-title">{signup ? 'Create account' : 'Sign in'}</h2>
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
          {signupEnabled && (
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
      {error && <p role="alert">{error}</p>}
    </section>
  )
}
