import { safeNext } from '@/lib/safeRedirect'

/** Backend notification links (NotificationListener LINK constants) → storefront pages. */
const FIXED: Record<string, string | null> = {
  '/subscription': '/account/membership',
  '/points': '/account/points',
  // no promotions page in the storefront yet
  '/promotions': null,
}

/**
 * Where a notification's link opens in this app. The backend links a customer's order as /orders/{id} (the page is
 * /account/orders/{id}), membership as /subscription and points as /points. Anything that isn't an in-app path is
 * ignored.
 */
export function notificationTarget(link: string | null): string | null {
  const path = safeNext(link)
  if (!path) return null
  if (path in FIXED) return FIXED[path]
  const order = /^\/orders\/([^/?#]+)\/?$/.exec(path)
  return order ? `/account/orders/${order[1]}` : path
}
