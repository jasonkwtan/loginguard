import { type ReactNode, useCallback, useEffect, useRef, useState } from 'react'
import { type Account, AuthContext } from './authContext'
import { requestWithCsrf } from './requests'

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
      accountAdmin: 'accountAdmin' in account && account.accountAdmin === true,
    }
  }
  return { status: 'unavailable' }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [account, setAccount] = useState<Account>({ status: 'loading' })
  const accountRequest = useRef<AbortController | null>(null)

  const loadAccount = useCallback(() => {
    accountRequest.current?.abort()
    const request = new AbortController()
    accountRequest.current = request
    return readAccount(request.signal)
      .catch((): Account => ({ status: 'unavailable' }))
      .then((result) => {
        if (!request.signal.aborted) setAccount(result)
      })
  }, [])

  useEffect(() => {
    void loadAccount()
    return () => accountRequest.current?.abort()
  }, [loadAccount])

  async function refreshAccount() {
    setAccount({ status: 'loading' })
    await loadAccount()
  }

  async function signIn(credentials: URLSearchParams) {
    const response = await requestWithCsrf('/api/login', { body: credentials })
    if (response.status === 204) await refreshAccount()
    return response
  }

  async function signOut() {
    const response = await requestWithCsrf('/api/logout')
    if (response.status !== 204) return false
    accountRequest.current?.abort()
    setAccount({
      status: 'signed-out',
      signupEnabled: response.headers.get('Signup-Enabled') === 'true',
    })
    return true
  }

  return (
    <AuthContext value={{ account, refreshAccount, signIn, signOut }}>
      {children}
    </AuthContext>
  )
}
