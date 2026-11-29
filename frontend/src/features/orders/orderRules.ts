import type { OrderStatus, PaymentMethod } from '@/types/api'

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

/** The backend lets a customer cancel only before the shop starts on it (POST /orders/{id}/cancel). */
const CANCELLABLE: OrderStatus[] = ['PENDING_PAYMENT', 'CONFIRMED']

export function canCancelOrder(order: { status: OrderStatus }): boolean {
  return CANCELLABLE.includes(order.status)
}

/** A KHQR order still waiting for its payment. */
export function canPayOrder(order: { status: OrderStatus; paymentMethod: PaymentMethod }): boolean {
  return order.status === 'PENDING_PAYMENT' && order.paymentMethod === 'KHQR'
}
