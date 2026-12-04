import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { EmptyState, ErrorState, LoadingState } from '@/components/ui'
import { ProductCard } from '@/features/catalog/components/ProductCard'
import { useFavorites } from '@/features/favorites/useFavorites'

/** /account/favorites: saved products as shop cards (each card's heart removes it). */
export function FavoritesPage() {
  const { t } = useTranslation()
  const { favorites } = useFavorites()

  return (
    <div className="space-y-4">
      <h1 className="text-2xl font-semibold">{t('favorites.title')}</h1>
      {favorites.isPending ? (
        <LoadingState />
      ) : favorites.isError ? (
        <ErrorState error={favorites.error} onRetry={() => void favorites.refetch()} />
      ) : favorites.data.length === 0 ? (
        <EmptyState
          title={t('favorites.empty')}
          description={t('favorites.emptyHint')}
          action={<Link to="/" className="text-emerald-700 hover:underline">{t('favorites.browse')}</Link>}
        />
      ) : (
        <ul className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-5">
          {favorites.data.map((product) => (
            <li key={product.publicId}>
              <ProductCard product={product} />
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
