import { api } from '@/api/client'
import type { ChangePasswordRequest, UpdateProfileRequest } from '@/types/account'
import type { AuthResponse, Me } from '@/types/api'

export async function updateProfile(request: UpdateProfileRequest): Promise<Me> {
  const { data } = await api.put<Me>('/me/profile', request)
  return data
}

/** Changes my password. Other devices are logged out; this one gets a new token pair (save it). */
export async function changePassword(request: ChangePasswordRequest): Promise<AuthResponse> {
  const { data } = await api.put<AuthResponse>('/me/password', request)
  return data
}
