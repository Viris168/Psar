import type { OrderStatus } from '@/types/api'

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

/** Both come from the backend (OrderDetailResponse.cancellable / payable), so the rule lives in one place. */
export function canCancelOrder(order: { cancellable: boolean }): boolean {
  return order.cancellable
}

export function canPayOrder(order: { payable: boolean }): boolean {
  return order.payable
}
