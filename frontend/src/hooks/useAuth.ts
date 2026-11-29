import { useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import * as authApi from '@/api/auth'
import { refreshAccessToken } from '@/api/client'
import { clearAuth, getAuthState, getRefreshToken, saveTokens, setUser, useAuthState } from '@/lib/auth'
import type { Me } from '@/types/api'

/**
 * Starts the session on page load: a stored refresh token is exchanged for an access token, then GET /api/me.
 * Called once from main.tsx.
 */
export async function startSession(): Promise<void> {
  if (getAuthState().status !== 'loading') return
  if (!(await refreshAccessToken())) return
  try {
    setUser(await authApi.fetchMe())
  } catch {
    clearAuth()
  }
}

/** The current user plus login / register / logout. The backend is the real access check. */
export function useAuth() {
  const state = useAuthState()
  const queryClient = useQueryClient()

  const signIn = useCallback(async (tokens: Awaited<ReturnType<typeof authApi.login>>): Promise<Me> => {
    saveTokens(tokens)
    const me = await authApi.fetchMe()
    queryClient.clear()
    setUser(me)
    return me
  }, [queryClient])

  const login = useCallback(
    async (request: authApi.LoginRequest) => signIn(await authApi.login(request)),
    [signIn],
  )

  const register = useCallback(
    async (request: authApi.RegisterRequest) => signIn(await authApi.register(request)),
    [signIn],
  )

  const logout = useCallback(async () => {
    const refreshToken = getRefreshToken()
    try {
      if (refreshToken) await authApi.logout(refreshToken)
    } catch {
      /* the token is dropped locally either way */
    }
    clearAuth()
    queryClient.clear()
  }, [queryClient])

  return { ...state, login, register, logout }
}
