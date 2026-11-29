import { api } from '@/api/client'
import type { OrderDetail, OrderListItem } from '@/types/account'
import type { OrderStatus, PageResponse } from '@/types/api'

export interface MyOrdersQuery {
  status?: OrderStatus
  page?: number
  size?: number
}

/** My orders, newest first (CUSTOMER). */
export async function fetchMyOrders(query: MyOrdersQuery = {}): Promise<PageResponse<OrderListItem>> {
  const { data } = await api.get<PageResponse<OrderListItem>>('/orders', {
    params: { status: query.status, page: query.page ?? 0, size: query.size ?? 10 },
  })
  return data
}

/** One of my orders (404 if it isn't mine). */
export async function fetchMyOrder(publicId: string): Promise<OrderDetail> {
  const { data } = await api.get<OrderDetail>(`/orders/${publicId}`)
  return data
}

/** Cancel my order while PENDING_PAYMENT or CONFIRMED (409 otherwise). */
export async function cancelMyOrder(publicId: string, reason: string): Promise<OrderDetail> {
  const { data } = await api.post<OrderDetail>(`/orders/${publicId}/cancel`, { reason: reason.trim() || null })
  return data
}
