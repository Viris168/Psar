import type { AdminOrderQuery } from '@/api/adminOrders'
import { startOfDay, startOfNextDay } from '@/features/admin/lib/format'
import type { DeliveryType, OrderStatus, PaymentMethod } from '@/types/api'

export const ORDER_STATUSES: OrderStatus[] = [
  'PENDING_PAYMENT',
  'CONFIRMED',
  'PAID',
  'PROCESSING',
  'OUT_FOR_DELIVERY',
  'HANDED_TO_COURIER',
  'DELIVERED',
  'CANCELLED',
  'REFUNDED',
]
export const DELIVERY_TYPES: DeliveryType[] = ['CITY', 'PROVINCE']
export const PAYMENT_METHODS: PaymentMethod[] = ['KHQR', 'CASH_ON_DELIVERY']
export const ORDERS_PAGE_SIZE = 20
const DATE = /^\d{4}-\d{2}-\d{2}$/

/** The filters as they sit in the URL (?status=&type=&payment=&from=&to=&q=); dates are yyyy-mm-dd. */
export interface OrderFilterValues {
  status: string
  type: string
  payment: string
  from: string
  to: string
  q: string
}

/** URL values → API query; unknown values are dropped, `to` is made inclusive of that whole day. */
export function toQuery(values: OrderFilterValues, page: number): AdminOrderQuery {
  return {
    status: ORDER_STATUSES.find((status) => status === values.status),
    deliveryType: DELIVERY_TYPES.find((type) => type === values.type),
    paymentMethod: PAYMENT_METHODS.find((method) => method === values.payment),
    from: DATE.test(values.from) ? startOfDay(values.from) : undefined,
    to: DATE.test(values.to) ? startOfNextDay(values.to) : undefined,
    q: values.q || undefined,
    page,
    size: ORDERS_PAGE_SIZE,
  }
}
