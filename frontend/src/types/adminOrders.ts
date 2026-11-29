import type { DeliveryType, OrderStatus, PaymentMethod, PaymentStatus } from '@/types/api'

// Agent C: staff orders. Mirrors com.psar.order.dto.response.Admin* (money is display only).

/** Mirrors com.psar.user.dto.response.UserSummary */
export interface UserSummary {
  publicId: string
  email: string
  fullName: string
}

/** Mirrors AdminOrderListItemResponse (GET /api/admin/orders) */
export interface AdminOrderListItem {
  publicId: string
  orderNo: string
  status: OrderStatus
  paymentMethod: PaymentMethod
  deliveryType: DeliveryType
  receiverName: string
  receiverPhone: string
  totalAmount: number
  assignedDriver: UserSummary | null
  trackingNo: string | null
  createdAt: string
}

/** Mirrors OrderItemResponse */
export interface AdminOrderItem {
  productName: string
  sku: string
  quantity: number
  freeQuantity: number
  unitPrice: number
  discountAmount: number
  lineTotal: number
}

/** Mirrors OrderMoneyResponse */
export interface OrderMoney {
  subtotal: number
  productDiscount: number
  orderDiscount: number
  rewardDiscount: number
  deliveryFee: number
  totalAmount: number
}

/** Mirrors com.psar.promotion.dto.response.OrderPromotionView */
export interface OrderPromotion {
  promotionName: string
  couponCode: string | null
  level: string
  discountAmount: number
  released: boolean
}

/** Mirrors OrderVoucherResponse */
export interface OrderVoucher {
  code: string
  rewardName: string
  rewardType: string
  discountAmount: number
  released: boolean
}

/** Mirrors OrderDeliveryResponse */
export interface OrderDelivery {
  deliveryType: DeliveryType
  receiverName: string
  receiverPhone: string
  province: string | null
  shippingAddress: string | null
  latitude: number | null
  longitude: number | null
  landmark: string | null
  deliveryCompanyName: string | null
  courierBranch: string | null
  trackingNo: string | null
  trackingUrl: string | null
}

/** Mirrors AdminOrderTimelineEntryResponse; changedBy null = the system */
export interface AdminTimelineEntry {
  status: OrderStatus
  note: string | null
  changedBy: UserSummary | null
  createdAt: string
}

/** Mirrors AdminOrderDetailResponse (GET /api/admin/orders/{publicId}) */
export interface AdminOrderDetail {
  publicId: string
  orderNo: string
  status: OrderStatus
  paymentMethod: PaymentMethod
  paymentStatus: PaymentStatus | null
  expiresAt: string | null
  note: string | null
  createdAt: string
  customer: UserSummary | null
  assignedDriver: UserSummary | null
  assignedAt: string | null
  items: AdminOrderItem[]
  money: OrderMoney
  promotions: OrderPromotion[]
  voucher: OrderVoucher | null
  memberOrder: boolean
  freeMemberDelivery: boolean
  delivery: OrderDelivery
  timeline: AdminTimelineEntry[]
}

/** Mirrors DriverResponse (GET /api/admin/drivers) */
export interface Driver {
  publicId: string
  fullName: string
  phone: string | null
  ordersOutForDelivery: number
}
