import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router-dom'
import { fetchCategories, fetchProducts, type ProductQuery } from '@/api/catalog'
import { queryKeys } from '@/api/queryKeys'
import { Button, EmptyState, ErrorState, LoadingState, Pagination } from '@/components/ui'
import { CategoryFilter } from '@/features/catalog/components/CategoryFilter'
import { ProductCard } from '@/features/catalog/components/ProductCard'
import { ProductFilters } from '@/features/catalog/components/ProductFilters'
import { ShopSidebar } from '@/features/catalog/components/ShopSidebar'
import { useAuth } from '@/hooks/useAuth'
import type { ProductSort } from '@/types/shop'

const PAGE_SIZE = 20
const SORTS: ProductSort[] = ['newest', 'price_asc', 'price_desc', 'name']

/** Filters live in the URL (?category, ?q, ?sort, ?inStock, ?page) so back / share keep them. */
export function HomePage() {
  const { t } = useTranslation()
  const { user, status } = useAuth()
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

  const clearFilters = () => setParams(q ? { q } : {})

  return (
    <div className="lg:grid lg:grid-cols-[16rem_minmax(0,1fr)] lg:items-start lg:gap-8">
      {/* z-20: sticky makes a stacking context; the category panel inside must sit above the cards */}
      <div className="hidden lg:sticky lg:top-20 lg:z-20 lg:block">
        <ShopSidebar
          sort={sort}
          inStock={inStock}
          categories={categories.data}
          category={category}
          onSort={(value) => update({ sort: value === 'newest' ? undefined : value })}
          onInStock={(value) => update({ inStock: value ? 'true' : undefined })}
          onCategory={(slug) => update({ category: slug })}
          onClear={clearFilters}
        />
      </div>

      <div className="min-w-0 space-y-6">
        {!q && (
          <section className="relative overflow-hidden rounded-2xl bg-gradient-to-r from-emerald-50 to-emerald-100 px-6 py-8 sm:px-8 sm:py-10">
            <div className="relative z-10 max-w-md">
              <h1 className="text-2xl leading-tight font-extrabold text-gray-900 sm:text-3xl">{t('home.title')}</h1>
              <p className="mt-2 text-gray-700">{t('home.subtitle')}</p>
              {status !== 'loading' && !user && (
                <Link
                  to="/register"
                  className="mt-5 inline-flex h-9 items-center rounded-lg bg-emerald-700 px-7 text-sm font-semibold text-white shadow-sm transition hover:-translate-y-px hover:bg-emerald-800 hover:shadow-md active:translate-y-0 motion-reduce:transform-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-700"
                >
                  {t('nav.register')}
                </Link>
              )}
            </div>
            <BasketArt />
          </section>
        )}

        <section className="space-y-4">
          <div className="flex flex-wrap items-end justify-between gap-3">
            {q ? (
              <h1 className="text-2xl font-bold">{t('shop.searchResults', { q })}</h1>
            ) : (
              <h2 className="text-2xl font-bold">
                {products.data ? t('shop.productsFound', { count: products.data.totalElements }) : t('catalog.products')}
              </h2>
            )}
            {/* Below lg the sidebar is hidden; these compact controls replace it. */}
            <div className="lg:hidden">
              <ProductFilters
                sort={sort}
                inStock={inStock}
                onSort={(value) => update({ sort: value === 'newest' ? undefined : value })}
                onInStock={(value) => update({ inStock: value ? 'true' : undefined })}
              />
            </div>
          </div>
          {categories.data && (
            <div className="lg:hidden">
              <CategoryFilter categories={categories.data} selected={category} onSelect={(slug) => update({ category: slug })} />
            </div>
          )}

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
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-5" aria-busy={products.isFetching}>
                {products.data.content.map((product) => (
                  <ProductCard key={product.publicId} product={product} />
                ))}
              </div>
              <Pagination page={products.data.page} totalPages={products.data.totalPages} onChange={(next) => update({ page: next > 0 ? String(next) : undefined }, true)} />
            </>
          )}
        </section>
      </div>
    </div>
  )
}

/** Decorative shopping basket for the banner (wide screens only). */
function BasketArt() {
  return (
    <svg
      viewBox="0 0 200 160"
      aria-hidden="true"
      className="pointer-events-none absolute -right-4 -bottom-6 hidden h-44 w-56 sm:block md:right-6"
    >
      <circle cx="120" cy="80" r="78" fill="#a7f3d0" opacity="0.5" />
      <path d="M62 64 92 22M138 64 108 22" stroke="#047857" strokeWidth="8" strokeLinecap="round" />
      <rect x="66" y="40" width="26" height="34" rx="6" fill="#f59e0b" transform="rotate(-12 79 57)" />
      <rect x="96" y="30" width="22" height="44" rx="5" fill="#ef4444" />
      <circle cx="132" cy="58" r="15" fill="#84cc16" />
      <path d="M40 66h120l-14 74a10 10 0 0 1-10 8H64a10 10 0 0 1-10-8z" fill="#047857" />
      <path d="M40 66h120" stroke="#065f46" strokeWidth="10" strokeLinecap="round" />
      <path d="M78 88v40M100 88v40M122 88v40" stroke="#34d399" strokeWidth="6" strokeLinecap="round" />
    </svg>
  )
}
