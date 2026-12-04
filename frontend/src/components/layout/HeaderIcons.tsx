import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { fetchCart } from '@/api/cart'
import { fetchFavorites } from '@/api/favorites'
import { fetchUnreadCount } from '@/api/notifications'
import { queryKeys } from '@/api/queryKeys'
import { useAuthState } from '@/lib/auth'

const iconLink = 'relative inline-flex h-9 w-9 items-center justify-center rounded-lg text-gray-700 hover:bg-gray-100 focus-visible:outline-2 focus-visible:outline-emerald-600'

function CountBubble({ count }: { count: number }) {
  if (count <= 0) return null
  return (
    <span aria-hidden className="absolute -right-0.5 -top-0.5 min-w-5 rounded-full bg-red-600 px-1 text-center text-[11px] font-semibold leading-5 text-white">
      {count > 99 ? '99+' : count}
    </span>
  )
}

/** Cart with item count. Shown to everyone; the count only for customers (logged out → /cart → login). */
export function CartButton() {
  const { t } = useTranslation()
  const { user } = useAuthState()
  const isCustomer = user?.role === 'CUSTOMER'
  const cart = useQuery({ queryKey: queryKeys.cart, queryFn: fetchCart, enabled: isCustomer })
  const count = isCustomer ? (cart.data?.totalQuantity ?? 0) : 0
  return (
    <Link to="/cart" className={iconLink} aria-label={t('nav.cartWithCount', { count })}>
      <svg aria-hidden viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
        <path d="M3 4h2l2.4 11.2a1 1 0 0 0 1 .8h8.9a1 1 0 0 0 1-.8L20 8H6.2" />
        <circle cx="9" cy="20" r="1.3" />
        <circle cx="17" cy="20" r="1.3" />
      </svg>
      <CountBubble count={count} />
    </Link>
  )
}

/** Saved products with their count. Shown to customers and logged-out visitors (→ login), not to staff. */
export function FavoritesButton() {
  const { t } = useTranslation()
  const { user } = useAuthState()
  const isCustomer = user?.role === 'CUSTOMER'
  const favorites = useQuery({ queryKey: queryKeys.favorites, queryFn: fetchFavorites, enabled: isCustomer })
  if (user && !isCustomer) return null
  const count = isCustomer ? (favorites.data?.length ?? 0) : 0
  return (
    <Link to="/account/favorites" className={iconLink} aria-label={t('nav.favoritesWithCount', { count })}>
      <svg aria-hidden viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round">
        <path d="M12 20.5s-7.5-4.6-9.2-9.4C1.6 7.6 4 4.5 7.3 4.5c2 0 3.5 1.1 4.7 2.8 1.2-1.7 2.7-2.8 4.7-2.8 3.3 0 5.7 3.1 4.5 6.6-1.7 4.8-9.2 9.4-9.2 9.4Z" />
      </svg>
      <CountBubble count={count} />
    </Link>
  )
}

/** Unread notifications (customers). Refreshes every minute. */
export function NotificationBell() {
  const { t } = useTranslation()
  const { user } = useAuthState()
  const isCustomer = user?.role === 'CUSTOMER'
  const unread = useQuery({
    queryKey: queryKeys.unreadCount,
    queryFn: fetchUnreadCount,
    enabled: isCustomer,
    refetchInterval: 60_000,
  })
  if (!isCustomer) return null
  const count = unread.data ?? 0
  return (
    <Link to="/account/notifications" className={iconLink} aria-label={t('nav.notificationsWithCount', { n: count })}>
      <svg aria-hidden viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
        <path d="M6 9a6 6 0 1 1 12 0c0 6 2.5 7.5 2.5 7.5h-17S6 15 6 9" />
        <path d="M10 20a2 2 0 0 0 4 0" />
      </svg>
      <CountBubble count={count} />
    </Link>
  )
}
