/** Mirrors com.psar.common.exception.ErrorResponse */
export interface ErrorResponse {
  code: string
  message: string
  details: Record<string, string>
  timestamp: string
}

/** Mirrors com.psar.common.web.PageResponse */
export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type Role = 'ADMIN' | 'MANAGER' | 'STAFF' | 'CUSTOMER'

/** Mirrors com.psar.catalog.dto.response category tree node (GET /public/categories) */
export interface Category {
  slug: string
  name: string
  nameKh: string | null
  imageUrl: string | null
  children: Category[]
}

/** Mirrors a product card (GET /public/products). Money is display only. */
export interface ProductCard {
  publicId: string
  slug: string
  name: string
  nameKh: string | null
  sellPrice: number
  unit: string | null
  inStock: boolean
  mainImageUrl: string | null
  category: { slug: string; name: string; nameKh: string | null }
}

// ---- Step 0: auth, header, payments --------------------------------------------------------------

/** Mirrors com.psar.user.dto.response.AuthResponse */
export interface AuthResponse {
  accessToken: string
  refreshToken: string
  tokenType: string
  /** Access token lifetime in seconds */
  expiresIn: number
}

export type Gender = 'MALE' | 'FEMALE' | 'OTHER'
export type Language = 'EN' | 'KM'

/** Mirrors com.psar.user.dto.response.ProfileResponse (GET /api/me) */
export interface Me {
  publicId: string
  email: string
  role: Role
  emailVerified: boolean
  fullName: string
  fullNameKh: string | null
  gender: Gender | null
  dateOfBirth: string | null
  phone: string | null
  avatarUrl: string | null
  position: string | null
  telegramChatId: string | null
  language: Language
  pointsBalance: number
}

/** Mirrors com.psar.order.dto.response.CartItemResponse. Money is display only. */
export interface CartItem {
  productPublicId: string
  slug: string
  name: string
  nameKh: string | null
  unit: string | null
  imageUrl: string | null
  unitPrice: number
  quantity: number
  lineTotal: number
  available: boolean
  inStock: boolean
}

/** Mirrors com.psar.order.dto.response.CartResponse (GET /api/cart) */
export interface Cart {
  items: CartItem[]
  totalQuantity: number
  subtotal: number
}

export type OrderStatus =
  | 'PENDING_PAYMENT'
  | 'CONFIRMED'
  | 'PAID'
  | 'PROCESSING'
  | 'OUT_FOR_DELIVERY'
  | 'HANDED_TO_COURIER'
  | 'DELIVERED'
  | 'CANCELLED'
  | 'REFUNDED'

export type PaymentStatus = 'PENDING' | 'SUCCESS' | 'FAILED' | 'CANCELLED' | 'REFUNDED'
export type SubscriptionStatus = 'PENDING' | 'ACTIVE' | 'EXPIRED' | 'CANCELLED'
export type PaymentMethod = 'KHQR' | 'CASH_ON_DELIVERY'
export type DeliveryType = 'CITY' | 'PROVINCE'

/**
 * Mirrors com.psar.payment.dto.response.CustomerPaymentResponse (an order's or a subscription's payment).
 * {@code qrString} is present only while PENDING and not expired.
 */
export interface CustomerPayment {
  verificationDelayed?: boolean
  simulationEnabled?: boolean
  publicId: string
  status: PaymentStatus
  method: string
  amount: number
  currency: string
  expiresAt: string | null
  qrString: string | null
  paidAt: string | null
}

/** Mirrors com.psar.payment.dto.response.SimulatedPaymentResponse (dev / demo only) */
export interface SimulatedPayment {
  outcome: string
  status: PaymentStatus
}
