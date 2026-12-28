import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { clearAuth, getAccessToken, getRefreshToken, saveTokens } from '@/lib/auth'
import type { AuthResponse } from '@/types/api'

declare module 'axios' {
  interface AxiosRequestConfig {
    /** Don't try a token refresh on 401 (login, register, refresh, logout). */
    skipAuthRefresh?: boolean
    /** Internal: this request was already retried after a refresh. */
    authRetried?: boolean
  }
}

/**
 * The only axios instance. Feature API files (src/api/*.ts) use it.
 * Base URL: VITE_API_URL in production, Vite dev proxy (/api) locally.
 */
export const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL ?? '/api',
  headers: { 'Content-Type': 'application/json' },
})

api.interceptors.request.use((config) => {
  const token = getAccessToken()
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

let refreshing: Promise<string | null> | null = null

/** One refresh shared by every request that got a 401 at the same time. Null = the session is over. */
export function refreshAccessToken(): Promise<string | null> {
  refreshing ??= doRefresh().finally(() => {
    refreshing = null
  })
  return refreshing
}

async function doRefresh(): Promise<string | null> {
  const refreshToken = getRefreshToken()
  if (!refreshToken) {
    clearAuth()
    return null
  }
  try {
    const { data } = await api.post<AuthResponse>('/auth/refresh', { refreshToken }, { skipAuthRefresh: true })
    if (getRefreshToken() !== refreshToken) return null
    saveTokens(data)
    return data.accessToken
  } catch {
    if (getRefreshToken() === refreshToken) clearAuth()
    return null
  }
}

api.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const config = error.config as InternalAxiosRequestConfig | undefined
    if (error.response?.status !== 401 || !config || config.skipAuthRefresh || config.authRetried) {
      return Promise.reject(error)
    }
    const token = await refreshAccessToken()
    if (!token) return Promise.reject(error)
    config.authRetried = true
    config.headers.Authorization = `Bearer ${token}`
    return api(config)
  },
)
