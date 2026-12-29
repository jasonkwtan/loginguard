import { createContext, useContext } from 'react'

export type Account =
  | { status: 'loading' }
  | { status: 'unavailable' }
  | { status: 'signed-out'; signupEnabled: boolean }
  | { status: 'signed-in'; email: string; accountAdmin: boolean }

type Auth = {
  account: Account
  refreshAccount: () => Promise<void>
  signIn: (credentials: URLSearchParams) => Promise<Response>
  signOut: () => Promise<boolean>
}

export const AuthContext = createContext<Auth | null>(null)

export function useAuth() {
  const auth = useContext(AuthContext)
  if (!auth) throw new Error('useAuth requires an AuthProvider')
  return auth
}
