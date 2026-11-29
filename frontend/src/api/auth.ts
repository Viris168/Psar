import { api } from '@/api/client'
import type { AuthResponse, Me } from '@/types/api'

export interface LoginRequest {
  email: string
  password: string
}

export interface RegisterRequest {
  email: string
  password: string
  fullName: string
}

export async function login(request: LoginRequest): Promise<AuthResponse> {
  const { data } = await api.post<AuthResponse>('/auth/login', request, { skipAuthRefresh: true })
  return data
}

/** Creates a CUSTOMER account and logs it in. */
export async function register(request: RegisterRequest): Promise<AuthResponse> {
  const { data } = await api.post<AuthResponse>('/auth/register', request, { skipAuthRefresh: true })
  return data
}

export async function logout(refreshToken: string): Promise<void> {
  await api.post('/auth/logout', { refreshToken }, { skipAuthRefresh: true })
}

/** The current user (any role). */
export async function fetchMe(): Promise<Me> {
  const { data } = await api.get<Me>('/me')
  return data
}
