import type { ProductQuery } from '@/api/catalog'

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

  // ---- Agent B: account ------------------------------------------------------------------------

  // ---- Agent C: staff --------------------------------------------------------------------------
  adminOrdersAll: ['admin', 'orders'] as const,
  adminOrders: (query: object) => ['admin', 'orders', 'list', query] as const,
  adminOrder: (publicId: string) => ['admin', 'orders', 'detail', publicId] as const,
  drivers: ['admin', 'drivers'] as const,
}
