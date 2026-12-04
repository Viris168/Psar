import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import type { ProductCard as Product } from '@/types/api'
import { FavoriteButton } from '@/features/favorites/components/FavoriteButton'
import { formatUsd } from '@/lib/money'
import { localizedName } from '@/lib/localized'

export function ProductCard({ product }: { product: Product }) {
  const { t, i18n } = useTranslation()
  const name = localizedName(product, i18n.language)

  return (
    <article className="relative flex flex-col overflow-hidden group rounded-2xl border border-gray-200 bg-white transition focus-within:ring-2 focus-within:ring-emerald-600 hover:-translate-y-0.5 hover:shadow-lg">
      <div className="relative aspect-[4/3] overflow-hidden bg-emerald-50">
        {product.mainImageUrl ? (
          <img src={product.mainImageUrl} alt={name} loading="lazy" className="h-full w-full object-cover transition duration-300 group-hover:scale-105" />
        ) : (
          <div aria-hidden className="flex h-full items-center justify-center text-5xl font-bold text-emerald-200">
            {product.name.charAt(0)}
          </div>
        )}
        {!product.inStock && (
          <span className="absolute left-2 top-2 rounded-md bg-gray-900/80 px-2 py-0.5 text-xs font-medium text-white">
            {t('catalog.outOfStock')}
          </span>
        )}
      </div>
      {/* above the card's stretched link */}
      <FavoriteButton product={product} className="absolute right-2 top-2 z-10 h-9 w-9 shadow-sm" />
      <div className="flex flex-1 flex-col gap-1 p-3">
        <p className="text-xs text-gray-500">{localizedName(product.category, i18n.language)}</p>
        <h3 className="line-clamp-2 font-semibold">
          {/* the whole card is the link (stretched ::after) */}
          <Link to={`/products/${product.slug}`} className="after:absolute after:inset-0 focus:outline-none">
            {name}
          </Link>
        </h3>
        <p className="mt-auto pt-2 text-lg font-semibold text-emerald-700">
          {formatUsd(product.sellPrice)}
          {product.unit && <span className="text-sm font-normal text-gray-500"> / {product.unit}</span>}
        </p>
      </div>
    </article>
  )
}
