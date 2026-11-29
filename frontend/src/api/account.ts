import { api } from '@/api/client'
import type { ChangePasswordRequest, UpdateProfileRequest } from '@/types/account'
import type { Me } from '@/types/api'

export async function updateProfile(request: UpdateProfileRequest): Promise<Me> {
  const { data } = await api.put<Me>('/me/profile', request)
  return data
}

/** Changes my password. The backend ends every session, this one included (no new tokens are returned). */
export async function changePassword(request: ChangePasswordRequest): Promise<void> {
  await api.put('/me/password', request)
}
