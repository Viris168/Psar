import type { ProductQuery } from '@/api/catalog'
import type { QuoteParams } from '@/types/shop'

/**
 * Every TanStack Query key. Invalidate by prefix after a mutation, e.g. queryKeys.cart after changing the cart.
 * Agents append keys in their own section only.
 */
export const queryKeys = {
  // ---- Step 0 ----------------------------------------------------------------------------------
  me: ['me'] as const,
  cart: ['cart'] as const,
  notifications: ['notifications'] as const,
  unreadCount: ['notifications', 'unread-count'] as const,
  categories: ['categories'] as const,
  products: (query: ProductQuery) => ['products', query] as const,
  orderPayment: (orderPublicId: string) => ['orders', orderPublicId, 'payment'] as const,

  // ---- Agent A: shop ---------------------------------------------------------------------------
  product: (slug: string) => ['product', slug] as const,
  addresses: ['addresses'] as const,
  deliveryCompanies: ['delivery-companies'] as const,
  /** Prefix of every quote; invalidate after the cart or an address changes */
  quotes: ['checkout-quote'] as const,
  quote: (params: QuoteParams) => ['checkout-quote', params] as const,

  // ---- Agent B: account ------------------------------------------------------------------------

  // ---- Agent C: staff --------------------------------------------------------------------------
}
