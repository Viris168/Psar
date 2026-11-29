import type { AdminOrderDetail } from '@/types/adminOrders'
import type { OrderStatus, Role } from '@/types/api'

/**
 * What the staff order page offers for an order. Mirrors the backend's rules (OrderStatus.canMoveTo,
 * OrderWorkflow, AdminOrderService, RefundService) so staff only see buttons that can work; the backend checks
 * every action again and its 409 / 422 message is shown when it refuses.
 */
export interface OrderActions {
  /** Statuses "move one step on" may set (PATCH …/status); never PAID / CANCELLED / REFUNDED */
  nextStatuses: NextStatus[]
  /** CITY order still open: pick / change the driver */
  assignDriver: boolean
  /** PROVINCE order still open: enter / correct the courier tracking number */
  tracking: boolean
  /** ADMIN / MANAGER, order still at the shop and no money taken (a paid order is refunded instead) */
  cancel: boolean
  /** ADMIN / MANAGER: paid KHQR order still at the shop, or a delivered order */
  refund: boolean
  /** Refund puts stock back only when asked (DELIVERED); before delivery it always does */
  refundAsksRestock: boolean
}

export interface NextStatus {
  status: OrderStatus
  /** Why it can't be done yet, as an i18n key (staff.actions.blocked.*); null = ready */
  blockedBy: 'needsDriver' | 'needsTracking' | null
}

const MANAGERS: Role[] = ['ADMIN', 'MANAGER']
const FINISHED: OrderStatus[] = ['DELIVERED', 'CANCELLED', 'REFUNDED']
const AT_THE_SHOP: OrderStatus[] = ['PENDING_PAYMENT', 'CONFIRMED', 'PAID', 'PROCESSING']

function next(order: AdminOrderDetail): OrderStatus[] {
  const city = order.delivery.deliveryType === 'CITY'
  switch (order.status) {
    case 'CONFIRMED':
    case 'PAID':
      return ['PROCESSING']
    case 'PROCESSING':
      return [city ? 'OUT_FOR_DELIVERY' : 'HANDED_TO_COURIER']
    case 'OUT_FOR_DELIVERY':
    case 'HANDED_TO_COURIER':
      return ['DELIVERED']
    default:
      return []
  }
}

export function orderActions(order: AdminOrderDetail, role: Role | undefined): OrderActions {
  const manager = role !== undefined && MANAGERS.includes(role)
  const open = !FINISHED.includes(order.status)
  const city = order.delivery.deliveryType === 'CITY'
  const paid = order.paymentStatus === 'SUCCESS'
  const khqrAtShop = order.paymentMethod === 'KHQR' && (order.status === 'PAID' || order.status === 'PROCESSING')

  return {
    nextStatuses: next(order).map((status) => ({
      status,
      blockedBy:
        status === 'OUT_FOR_DELIVERY' && !order.assignedDriver
          ? 'needsDriver'
          : status === 'HANDED_TO_COURIER' && !order.delivery.trackingNo
            ? 'needsTracking'
            : null,
    })),
    assignDriver: open && city,
    tracking: open && !city,
    cancel: manager && AT_THE_SHOP.includes(order.status) && !paid,
    refund: manager && (order.status === 'DELIVERED' || khqrAtShop),
    refundAsksRestock: order.status === 'DELIVERED',
  }
}
