import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { fetchCategories, fetchProducts } from '@/api/catalog'
import { CategoryFilter } from '@/features/catalog/components/CategoryFilter'
import { ProductCard } from '@/features/catalog/components/ProductCard'

export function HomePage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const category = params.get('category') ?? undefined

  const categories = useQuery({ queryKey: ['categories'], queryFn: fetchCategories })
  const products = useQuery({
    queryKey: ['products', { category }],
    queryFn: () => fetchProducts({ category, size: 40 }),
  })

  const select = (slug?: string) => setParams(slug ? { category: slug } : {})

  return (
    <div className="space-y-8">
      <section className="rounded-2xl bg-emerald-700 px-6 py-10 text-white">
        <h1 className="text-3xl font-bold">{t('home.title')}</h1>
        <p className="mt-2 text-emerald-50">{t('home.subtitle')}</p>
      </section>

      <section className="space-y-4">
        <h2 className="text-xl font-semibold">{t('catalog.products')}</h2>
        {categories.data && (
          <CategoryFilter categories={categories.data} selected={category} onSelect={select} />
        )}

        {products.isPending && <p className="text-gray-500">{t('common.loading')}</p>}
        {products.isError && <p className="text-red-600">{t('common.loadError')}</p>}
        {products.data && products.data.content.length === 0 && (
          <p className="text-gray-500">{t('catalog.empty')}</p>
        )}
        {products.data && products.data.content.length > 0 && (
          <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
            {products.data.content.map((product) => (
              <ProductCard key={product.publicId} product={product} />
            ))}
          </div>
        )}
      </section>
    </div>
  )
}
