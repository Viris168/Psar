import { api } from '@/api/client'
import type { PageResponse } from '@/types/api'
import type { Address, AddressRequest } from '@/types/shop'

/** My addresses, default first (a customer has at most 10, so one page holds them all). */
export async function fetchAddresses(): Promise<Address[]> {
  const { data } = await api.get<PageResponse<Address>>('/addresses', { params: { page: 0, size: 20 } })
  return data.content
}

export async function createAddress(request: AddressRequest): Promise<Address> {
  const { data } = await api.post<Address>('/addresses', request)
  return data
}

/** Full replace. */
export async function updateAddress(publicId: string, request: AddressRequest): Promise<Address> {
  const { data } = await api.put<Address>(`/addresses/${publicId}`, request)
  return data
}

export async function deleteAddress(publicId: string): Promise<void> {
  await api.delete(`/addresses/${publicId}`)
}

export async function setDefaultAddress(publicId: string): Promise<Address> {
  const { data } = await api.put<Address>(`/addresses/${publicId}/default`)
  return data
}
