import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react'
import { api, login as apiLogin, logout as apiLogout, primeCsrf } from './api'
import type { Me } from './types'

interface AuthState {
  me: Me | null
  loading: boolean
  signIn: (u: string, p: string) => Promise<void>
  signOut: () => Promise<void>
}

const Ctx = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<Me | null>(null)
  const [loading, setLoading] = useState(true)

  const refresh = useCallback(async () => {
    try {
      setMe(await api<Me>('/api/auth/me'))
    } catch {
      setMe(null)
    }
  }, [])

  useEffect(() => {
    primeCsrf().then(refresh).finally(() => setLoading(false))
    const expired = () => setMe(null)
    window.addEventListener('auth:expired', expired)
    return () => window.removeEventListener('auth:expired', expired)
  }, [refresh])

  const signIn = useCallback(
    async (u: string, p: string) => {
      await apiLogin(u, p)
      await refresh()
    },
    [refresh],
  )
  const signOut = useCallback(async () => {
    await apiLogout()
    setMe(null)
  }, [])

  return <Ctx.Provider value={{ me, loading, signIn, signOut }}>{children}</Ctx.Provider>
}

export function useAuth(): AuthState {
  const v = useContext(Ctx)
  if (!v) throw new Error('useAuth fuori da AuthProvider')
  return v
}
