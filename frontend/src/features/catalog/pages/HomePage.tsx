import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { fetchCategories, fetchProducts, type ProductQuery } from '@/api/catalog'
import { queryKeys } from '@/api/queryKeys'
import { Button, EmptyState, ErrorState, LoadingState, Pagination } from '@/components/ui'
import { CategoryFilter } from '@/features/catalog/components/CategoryFilter'
import { ProductCard } from '@/features/catalog/components/ProductCard'
import { ProductFilters } from '@/features/catalog/components/ProductFilters'
import type { ProductSort } from '@/types/shop'

const PAGE_SIZE = 20
const SORTS: ProductSort[] = ['newest', 'price_asc', 'price_desc', 'name']

/** Filters live in the URL (?category, ?q, ?sort, ?inStock, ?page) so back / share keep them. */
export function HomePage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const category = params.get('category') ?? undefined
  const q = params.get('q')?.trim() || undefined
  const sortParam = params.get('sort') as ProductSort | null
  const sort: ProductSort = sortParam && SORTS.includes(sortParam) ? sortParam : 'newest'
  const inStock = params.get('inStock') === 'true'
  const page = Math.max(0, Number.parseInt(params.get('page') ?? '0', 10) || 0)

  const categories = useQuery({ queryKey: queryKeys.categories, queryFn: fetchCategories })
  const query: ProductQuery = { category, q, sort, inStock, page, size: PAGE_SIZE }
  const products = useQuery({ queryKey: queryKeys.products(query), queryFn: () => fetchProducts(query), placeholderData: keepPreviousData })

  /** Changes some params; any filter change goes back to page 0. */
  const update = (changes: Record<string, string | undefined>, keepPage = false) => {
    const next = new URLSearchParams(params)
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value)
      else next.delete(key)
    }
    if (!keepPage) next.delete('page')
    setParams(next)
  }

  return (
    <div className="space-y-8">
      {!q && (
        <section className="rounded-2xl bg-emerald-700 px-6 py-10 text-white">
          <h1 className="text-2xl font-bold sm:text-3xl">{t('home.title')}</h1>
          <p className="mt-2 text-emerald-50">{t('home.subtitle')}</p>
        </section>
      )}

      <section className="space-y-4">
        <div className="flex flex-wrap items-end justify-between gap-3">
          {q ? (
            <h1 className="text-xl font-semibold">{t('shop.searchResults', { q })}</h1>
          ) : (
            <h2 className="text-xl font-semibold">{t('catalog.products')}</h2>
          )}
          <ProductFilters
            sort={sort}
            inStock={inStock}
            onSort={(value) => update({ sort: value === 'newest' ? undefined : value })}
            onInStock={(value) => update({ inStock: value ? 'true' : undefined })}
          />
        </div>
        {categories.data && <CategoryFilter categories={categories.data} selected={category} onSelect={(slug) => update({ category: slug })} />}

        {products.isPending && <LoadingState />}
        {products.isError && <ErrorState error={products.error} onRetry={() => void products.refetch()} />}
        {products.data && products.data.content.length === 0 && (
          <EmptyState
            title={q ? t('shop.noResults', { q }) : t('catalog.empty')}
            action={
              (q || category || inStock) && (
                <Button variant="secondary" size="sm" onClick={() => setParams({})}>
                  {t('shop.clearFilters')}
                </Button>
              )
            }
          />
        )}
        {products.data && products.data.content.length > 0 && (
          <>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-4 lg:grid-cols-4" aria-busy={products.isFetching}>
              {products.data.content.map((product) => (
                <ProductCard key={product.publicId} product={product} />
              ))}
            </div>
            <Pagination page={products.data.page} totalPages={products.data.totalPages} onChange={(next) => update({ page: next > 0 ? String(next) : undefined }, true)} />
          </>
        )}
      </section>
    </div>
  )
}
