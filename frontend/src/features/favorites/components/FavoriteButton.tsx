import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router-dom'
import { cn } from '@/components/ui'
import { useFavorites } from '@/features/favorites/useFavorites'
import { useAuthState } from '@/lib/auth'
import type { ProductCard } from '@/types/api'

/**
 * Heart that saves / unsaves a product. Logged out → login, then back here; hidden for staff (they can't shop).
 * `className` sizes and places it (e.g. a 44px circle next to "Add to cart", or a small one on a card).
 */
export function FavoriteButton({ product, className }: { product: ProductCard; className?: string }) {
  const { t } = useTranslation()
  const { user } = useAuthState()
  const navigate = useNavigate()
  const location = useLocation()
  const { isSaved, toggle } = useFavorites()

  if (user && user.role !== 'CUSTOMER') return null
  const saved = isSaved(product.publicId)

  const onClick = () => {
    if (!user) {
      navigate(`/login?next=${encodeURIComponent(location.pathname + location.search)}`)
      return
    }
    toggle(product)
  }

  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={saved}
      aria-label={t(saved ? 'favorites.remove' : 'favorites.add', { name: product.name })}
      title={t(saved ? 'favorites.remove' : 'favorites.add', { name: product.name })}
      className={cn(
        'inline-flex shrink-0 items-center justify-center rounded-full border bg-white transition focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-600',
        saved ? 'border-red-300 text-red-600 hover:bg-red-50' : 'border-gray-400 text-gray-700 hover:bg-gray-50',
        className,
      )}
    >
      <svg aria-hidden viewBox="0 0 24 24" className="h-1/2 w-1/2" fill={saved ? 'currentColor' : 'none'} stroke="currentColor" strokeWidth={1.8} strokeLinejoin="round">
        <path d="M12 20.5s-7.5-4.6-9.2-9.4C1.6 7.6 4 4.5 7.3 4.5c2 0 3.5 1.1 4.7 2.8 1.2-1.7 2.7-2.8 4.7-2.8 3.3 0 5.7 3.1 4.5 6.6-1.7 4.8-9.2 9.4-9.2 9.4Z" />
      </svg>
    </button>
  )
}
