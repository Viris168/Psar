import { api } from '@/api/client'
import type { Driver } from '@/types/adminOrders'

/** Active drivers to assign CITY orders to (STAFF, MANAGER, ADMIN; not paginated). */
export async function fetchDrivers(): Promise<Driver[]> {
  const { data } = await api.get<Driver[]>('/admin/drivers')
  return data
}
