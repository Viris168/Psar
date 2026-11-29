import { api } from '@/api/client'
import type { PageResponse } from '@/types/api'
import type { DeliveryCompany } from '@/types/shop'

/** Active courier companies for PROVINCE addresses (any logged-in user), by name. */
export async function fetchDeliveryCompanies(): Promise<DeliveryCompany[]> {
  const { data } = await api.get<PageResponse<DeliveryCompany>>('/delivery-companies', { params: { page: 0, size: 100 } })
  return data.content
}
