import type { CustomerPayment, DeliveryType, OrderStatus, PaymentMethod } from '@/types/api'

// ---- Agent A: shop & checkout types (mirror the backend DTOs; money is display only) -------------------------

export type ProductSort = 'newest' | 'price_asc' | 'price_desc' | 'name'

export interface CategoryRef {
  slug: string
  name: string
  nameKh: string | null
}

/** Mirrors com.psar.catalog.dto.response.ProductDetailResponse (GET /public/products/{slug}) */
export interface ProductDetail {
  publicId: string
  slug: string
  sku: string
  name: string
  nameKh: string | null
  description: string | null
  sellPrice: number
  unit: string | null
  inStock: boolean
  images: { url: string; main: boolean }[]
  /** Root category first */
  breadcrumb: CategoryRef[]
}

/** Mirrors com.psar.user.dto.response.AddressResponse */
export interface Address {
  publicId: string
  label: string | null
  receiverName: string
  phone: string
  deliveryType: DeliveryType
  province: string
  latitude: number | null
  longitude: number | null
  mapAddress: string | null
  district: string | null
  commune: string | null
  houseNo: string | null
  street: string | null
  landmark: string | null
  deliveryCompanyPublicId: string | null
  courierBranch: string | null
  note: string | null
  isDefault: boolean
  createdAt: string
}

/** Mirrors com.psar.user.dto.request.AddressRequest (full replace on PUT) */
export interface AddressRequest {
  label?: string | null
  receiverName: string
  phone: string
  deliveryType: DeliveryType
  province: string
  latitude?: number | null
  longitude?: number | null
  mapAddress?: string | null
  district?: string | null
  commune?: string | null
  houseNo?: string | null
  street?: string | null
  landmark?: string | null
  deliveryCompanyPublicId?: string | null
  courierBranch?: string | null
  note?: string | null
  isDefault?: boolean
}

/** Mirrors com.psar.delivery.dto.response.DeliveryCompanyResponse */
export interface DeliveryCompany {
  publicId: string
  name: string
  logoUrl: string | null
  phone: string | null
  trackingUrl: string | null
  baseFee: number
  active: boolean
}

/**
 * Mirrors CheckoutQuoteResponse.Line. {@code lineTotal} is before the discount; {@code freeQuantity} (buy X get Y)
 * is part of {@code quantity}. (Swagger: CheckoutQuoteLine.)
 */
export interface QuoteLine {
  productPublicId: string
  slug: string
  name: string
  nameKh: string | null
  unit: string | null
  imageUrl: string | null
  quantity: number
  freeQuantity: number
  unitPrice: number
  discountAmount: number
  lineTotal: number
  promotionName: string | null
}

/** Mirrors CheckoutResponse.Line: a snapshot line of the placed order */
export interface PricedLine {
  productPublicId: string
  productName: string
  sku: string
  quantity: number
  freeQuantity: number
  unitPrice: number
  discountAmount: number
  lineTotal: number
}

export interface QuoteParams {
  addressPublicId: string
  paymentMethod: PaymentMethod
  couponCode?: string
  voucherCode?: string
}

/** Mirrors com.psar.order.dto.response.CheckoutQuoteResponse (GET /api/checkout/quote) */
export interface CheckoutQuote {
  lines: QuoteLine[]
  subtotal: number
  productDiscount: number
  orderDiscount: number
  rewardDiscount: number
  deliveryFee: number
  total: number
  deliveryType: DeliveryType
  deliveryCompanyName: string | null
  paymentMethod: PaymentMethod
  /** level: ITEM or ORDER */
  promotions: { name: string; level: string; discountAmount: number }[]
  coupon: { code: string; applied: boolean; reason: string | null } | null
  voucher: { code: string; rewardName: string | null; applied: boolean; reason: string | null } | null
  member: { member: boolean; planName: string | null; memberUntil: string | null; freeDelivery: boolean; saving: number | null } | null
}

/** Mirrors com.psar.order.dto.request.CheckoutRequest */
export interface CheckoutRequest {
  addressPublicId: string
  paymentMethod: PaymentMethod
  note?: string
  couponCode?: string
  voucherCode?: string
}

/** Mirrors com.psar.order.dto.response.CheckoutResponse (POST /api/checkout, 201) */
export interface CheckoutResponse {
  publicId: string
  orderNo: string
  status: OrderStatus
  paymentMethod: PaymentMethod
  deliveryType: DeliveryType
  deliveryCompanyName: string | null
  items: PricedLine[]
  subtotal: number
  productDiscount: number
  orderDiscount: number
  rewardDiscount: number
  deliveryFee: number
  totalAmount: number
  expiresAt: string | null
  createdAt: string
  payment: CustomerPayment | null
}
