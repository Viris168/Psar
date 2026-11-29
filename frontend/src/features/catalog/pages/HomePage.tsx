import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { fetchCategories, fetchProducts } from '@/api/catalog'
import { queryKeys } from '@/api/queryKeys'
import { LoadingState } from '@/components/ui/Spinner'
import { EmptyState, ErrorState } from '@/components/ui/States'
import { CategoryFilter } from '@/features/catalog/components/CategoryFilter'
import { ProductCard } from '@/features/catalog/components/ProductCard'

export function HomePage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const category = params.get('category') ?? undefined

  const categories = useQuery({ queryKey: queryKeys.categories, queryFn: fetchCategories })
  const query = { category, size: 40 }
  const products = useQuery({ queryKey: queryKeys.products(query), queryFn: () => fetchProducts(query) })

  const select = (slug?: string) => setParams(slug ? { category: slug } : {})

  return (
    <div className="space-y-8">
      <section className="rounded-2xl bg-emerald-700 px-6 py-10 text-white">
        <h1 className="text-2xl font-bold sm:text-3xl">{t('home.title')}</h1>
        <p className="mt-2 text-emerald-50">{t('home.subtitle')}</p>
      </section>

      <section className="space-y-4">
        <h2 className="text-xl font-semibold">{t('catalog.products')}</h2>
        {categories.data && <CategoryFilter categories={categories.data} selected={category} onSelect={select} />}

        {products.isPending && <LoadingState />}
        {products.isError && <ErrorState error={products.error} onRetry={() => void products.refetch()} />}
        {products.data && products.data.content.length === 0 && <EmptyState title={t('catalog.empty')} />}
        {products.data && products.data.content.length > 0 && (
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-4 lg:grid-cols-4">
            {products.data.content.map((product) => (
              <ProductCard key={product.publicId} product={product} />
            ))}
          </div>
        )}
      </section>
    </div>
  )
}
