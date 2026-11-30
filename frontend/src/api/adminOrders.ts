import { api } from '@/api/client'
import type { AdminOrderDetail, AdminOrderListItem } from '@/types/adminOrders'
import type { DeliveryType, OrderStatus, PageResponse, PaymentMethod } from '@/types/api'

/** Filters GET /api/admin/orders supports (all optional). */
export interface AdminOrderQuery {
  status?: OrderStatus
  deliveryType?: DeliveryType
  paymentMethod?: PaymentMethod
  /** Created at, inclusive, ISO-8601 instant */
  from?: string
  /** Created at, exclusive, ISO-8601 instant */
  to?: string
  /** Order number or receiver phone (or part of it) */
  q?: string
  page?: number
  size?: number
}

export async function fetchAdminOrders(query: AdminOrderQuery = {}): Promise<PageResponse<AdminOrderListItem>> {
  const { data } = await api.get<PageResponse<AdminOrderListItem>>('/admin/orders', {
    params: {
      status: query.status,
      deliveryType: query.deliveryType,
      paymentMethod: query.paymentMethod,
      from: query.from,
      to: query.to,
      q: query.q || undefined,
      page: query.page ?? 0,
      size: query.size ?? 20,
    },
  })
  return data
}

export async function fetchAdminOrder(publicId: string): Promise<AdminOrderDetail> {
  const { data } = await api.get<AdminOrderDetail>(`/admin/orders/${publicId}`)
  return data
}

/** One step along the flow (409 INVALID_STATUS / 422 when not allowed). */
export async function changeOrderStatus(publicId: string, status: OrderStatus, note?: string): Promise<AdminOrderDetail> {
  const { data } = await api.patch<AdminOrderDetail>(`/admin/orders/${publicId}/status`, { status, note: note || undefined })
  return data
}

/** CITY orders only. */
export async function assignDriver(publicId: string, driverPublicId: string): Promise<AdminOrderDetail> {
  const { data } = await api.put<AdminOrderDetail>(`/admin/orders/${publicId}/driver`, { driverPublicId })
  return data
}

/** PROVINCE orders only. */
export async function setTrackingNumber(publicId: string, trackingNo: string): Promise<AdminOrderDetail> {
  const { data } = await api.put<AdminOrderDetail>(`/admin/orders/${publicId}/tracking`, { trackingNo })
  return data
}

/** ADMIN / MANAGER. */
export async function cancelAdminOrder(publicId: string, reason: string): Promise<AdminOrderDetail> {
  const { data } = await api.post<AdminOrderDetail>(`/admin/orders/${publicId}/cancel`, { reason })
  return data
}

/** ADMIN / MANAGER. restock only matters for DELIVERED orders. */
export async function refundAdminOrder(publicId: string, reason: string, restock: boolean): Promise<AdminOrderDetail> {
  const { data } = await api.post<AdminOrderDetail>(`/admin/orders/${publicId}/refund`, { reason, restock })
  return data
}
