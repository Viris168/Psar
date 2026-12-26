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
  /** Prefix of every "my orders" list */
  myOrders: ['orders', 'mine'] as const,
  myOrderList: (query: object) => ['orders', 'mine', query] as const,
  /** Also the prefix of orderPayment(id) */
  myOrder: (orderPublicId: string) => ['orders', orderPublicId] as const,
  notificationList: (query: object) => ['notifications', 'list', query] as const,
  points: ['points'] as const,
  pointTransactions: (page: number) => ['points', 'transactions', page] as const,
  /** Prefix of every rewards page */
  rewards: ['rewards'] as const,
  rewardList: (page: number) => ['rewards', page] as const,
  vouchers: ['vouchers'] as const,
  voucherList: (status: string | undefined, page: number) => ['vouchers', status ?? 'ALL', page] as const,
  subscriptionPlans: ['subscription-plans'] as const,
  /** Prefix of everything about my membership */
  subscriptions: ['subscriptions'] as const,
  mySubscription: ['subscriptions', 'me'] as const,
  subscriptionList: (page: number) => ['subscriptions', 'list', page] as const,
  subscription: (publicId: string) => ['subscriptions', 'detail', publicId] as const,

  // ---- Agent C: staff --------------------------------------------------------------------------
  report: (name: string, params: object) => ['admin', 'reports', name, params] as const,
  adminOrdersAll: ['admin', 'orders'] as const,
  adminOrders: (query: object) => ['admin', 'orders', 'list', query] as const,
  adminOrder: (publicId: string) => ['admin', 'orders', 'detail', publicId] as const,
  drivers: ['admin', 'drivers'] as const,

  // ---- favorites -------------------------------------------------------------------------------
  favorites: ['favorites'] as const,
}
