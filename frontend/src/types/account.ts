import type { CustomerPayment, DeliveryType, Gender, Language, OrderStatus, PaymentMethod, PaymentStatus, SubscriptionStatus } from '@/types/api'

// ---- Agent B: my account. Mirrors the backend DTOs; money is display only. ----------------------------------

/** Mirrors com.psar.order.dto.response.OrderListItemResponse (GET /api/orders) */
export interface OrderListItem {
  publicId: string
  orderNo: string
  status: OrderStatus
  paymentMethod: PaymentMethod
  deliveryType: DeliveryType
  totalAmount: number
  expiresAt: string | null
  createdAt: string
}

export interface OrderItem {
  productName: string
  sku: string | null
  quantity: number
  freeQuantity: number
  unitPrice: number
  discountAmount: number
  lineTotal: number
}

export interface OrderMoney {
  subtotal: number
  productDiscount: number
  orderDiscount: number
  rewardDiscount: number
  deliveryFee: number
  totalAmount: number
}

export interface OrderPromotion {
  promotionName: string
  couponCode: string | null
  level: string
  discountAmount: number
  released: boolean
}

export interface OrderVoucher {
  code: string
  rewardName: string
  rewardType: RewardType
  discountAmount: number | null
  released: boolean
}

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

export interface OrderTimelineEntry {
  status: OrderStatus
  note: string | null
  createdAt: string
}

/** Mirrors com.psar.order.dto.response.OrderDetailResponse (GET /api/orders/{publicId}) */
export interface OrderDetail {
  publicId: string
  orderNo: string
  status: OrderStatus
  paymentMethod: PaymentMethod
  paymentStatus: PaymentStatus | null
  expiresAt: string | null
  note: string | null
  createdAt: string
  items: OrderItem[]
  money: OrderMoney
  promotions: OrderPromotion[]
  voucher: OrderVoucher | null
  memberOrder: boolean
  freeMemberDelivery: boolean
  /** The customer may cancel it now (from the backend) */
  cancellable: boolean
  /** A KHQR order with an open payment: "Pay now" has a QR (from the backend) */
  payable: boolean
  delivery: OrderDelivery
  timeline: OrderTimelineEntry[]
}

/** Body of PUT /api/me/profile */
export interface UpdateProfileRequest {
  fullName: string
  fullNameKh: string | null
  gender: Gender | null
  dateOfBirth: string | null
  phone: string | null
  avatarUrl: string | null
  telegramChatId: string | null
  language: Language
}

export interface ChangePasswordRequest {
  currentPassword: string
  newPassword: string
}

export type NotificationType =
  | 'LOW_STOCK'
  | 'NEW_ORDER'
  | 'ORDER_STATUS_CHANGED'
  | 'ORDER_CANCELLED'
  | 'ORDER_PAID'
  | 'PAYMENT_LATE'
  | 'PROMOTION'
  | 'POINTS_EARNED'
  | 'SUBSCRIPTION_ACTIVATED'
  | 'SUBSCRIPTION_EXPIRING'

/** Mirrors com.psar.notification.dto.response.NotificationResponse */
export interface AppNotification {
  publicId: string
  type: NotificationType
  title: string
  message: string
  link: string | null
  read: boolean
  createdAt: string
}

export interface ExpiringPoints {
  points: number
  expiresAt: string
}

/** Mirrors com.psar.loyalty.dto.response.MyPointsResponse (GET /api/points) */
export interface MyPoints {
  balance: number
  expiringSoon: number
  nextExpiryAt: string | null
  expiring: ExpiringPoints[]
}

export type PointTransactionType = 'EARN' | 'REDEEM' | 'EXPIRE' | 'REFUND' | 'ADJUST'

export interface PointTransaction {
  type: PointTransactionType
  points: number
  remaining: number | null
  expiresAt: string | null
  orderNo: string | null
  orderPublicId: string | null
  rewardName: string | null
  note: string | null
  createdAt: string
}

export type RewardType = 'FREE_PRODUCT' | 'DISCOUNT_VOUCHER' | 'FREE_DELIVERY'

export interface RewardProduct {
  publicId: string
  slug: string
  name: string
}

/** Mirrors com.psar.loyalty.dto.response.RewardResponse (GET /api/public/rewards) */
export interface Reward {
  publicId: string
  name: string
  description: string | null
  imageUrl: string | null
  pointsCost: number
  rewardType: RewardType
  product: RewardProduct | null
  discountAmount: number | null
  stock: number
  inStock: boolean
  voucherValidDays: number
}

export type VoucherStatus = 'AVAILABLE' | 'USED' | 'EXPIRED'

/** Mirrors com.psar.loyalty.dto.response.VoucherResponse (GET /api/vouchers) */
export interface Voucher {
  publicId: string
  code: string
  rewardName: string
  rewardType: RewardType
  discountAmount: number | null
  product: RewardProduct | null
  pointsUsed: number
  status: VoucherStatus
  expiresAt: string
  redeemedAt: string
  usedOrderNumber: string | null
  usedOrderPublicId: string | null
}

export interface RedeemResult {
  voucher: Voucher
  pointsBalance: number
}

/** Mirrors com.psar.subscription.dto.response.SubscriptionPlanResponse */
export interface SubscriptionPlan {
  publicId: string
  name: string
  durationMonths: number
  price: number
  pricePerMonth: number
  description: string | null
  freeCityDelivery: boolean
}

/** Mirrors com.psar.subscription.dto.response.SubscriptionResponse (one purchase with its payment) */
export interface Subscription {
  publicId: string
  planName: string
  durationMonths: number
  pricePaid: number
  freeCityDelivery: boolean
  status: SubscriptionStatus
  expiresAt: string | null
  startDate: string | null
  endDate: string | null
  paidAt: string | null
  cancelledAt: string | null
  createdAt: string
  payment: CustomerPayment | null
}

export type SubscriptionListItem = Omit<Subscription, 'payment' | 'freeCityDelivery' | 'expiresAt'>

/** Mirrors com.psar.subscription.dto.response.MySubscriptionResponse (GET /api/subscriptions/me) */
export interface MySubscription {
  member: boolean
  planName: string | null
  memberUntil: string | null
  freeCityDelivery: boolean
  pending: Subscription | null
}
