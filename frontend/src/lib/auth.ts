import { useSyncExternalStore } from 'react'
import type { AuthResponse, Me, Role } from '@/types/api'

/**
 * The auth store. The access token lives in memory only; the refresh token in localStorage so a reload keeps
 * the user signed in (the app exchanges it on start). Components read it through useAuthState() / useAuth().
 */
const REFRESH_KEY = 'psar.refreshToken'

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous'

export interface AuthState {
  status: AuthStatus
  user: Me | null
}

let accessToken: string | null = null
let state: AuthState = { status: readRefreshToken() ? 'loading' : 'anonymous', user: null }
const listeners = new Set<() => void>()

function readRefreshToken(): string | null {
  try {
    return localStorage.getItem(REFRESH_KEY)
  } catch {
    return null
  }
}

function setState(next: AuthState): void {
  state = next
  listeners.forEach((listener) => listener())
}

export function getAccessToken(): string | null {
  return accessToken
}

export function getRefreshToken(): string | null {
  return readRefreshToken()
}

/** After login, register or refresh. */
export function saveTokens(tokens: AuthResponse): void {
  accessToken = tokens.accessToken
  try {
    localStorage.setItem(REFRESH_KEY, tokens.refreshToken)
  } catch {
    /* storage unavailable: the session lasts until reload */
  }
}

export function setUser(user: Me): void {
  setState({ status: 'authenticated', user })
}

/** Logged out, or the session can't be refreshed. Guards then send the user to /login. */
export function clearAuth(): void {
  accessToken = null
  try {
    localStorage.removeItem(REFRESH_KEY)
  } catch {
    /* storage unavailable */
  }
  setState({ status: 'anonymous', user: null })
}

export function getAuthState(): AuthState {
  return state
}

export function subscribeAuth(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function useAuthState(): AuthState {
  return useSyncExternalStore(subscribeAuth, getAuthState)
}

export const DASHBOARD_ROLES: Role[] = ['ADMIN', 'MANAGER']
export const STAFF_ROLES: Role[] = ['ADMIN', 'MANAGER', 'STAFF']

export function isStaff(role: Role | undefined | null): boolean {
  return role != null && STAFF_ROLES.includes(role)
}
