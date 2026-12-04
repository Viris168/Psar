import { useQuery } from '@tanstack/react-query'
import { useCallback, useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { fetchProducts, type ProductQuery } from '@/api/catalog'
import { queryKeys } from '@/api/queryKeys'
import { ProductCard } from '@/features/catalog/components/ProductCard'

interface Props {
  title: string
  query: ProductQuery
  /** Product(s) not to repeat, e.g. the one on the page */
  excludeIds?: string[]
}

const arrow = 'absolute top-1/3 z-10 hidden h-11 w-11 items-center justify-center rounded-lg border border-gray-400 bg-white text-gray-800 shadow-sm hover:bg-gray-50 focus-visible:outline-2 focus-visible:outline-emerald-600 disabled:invisible md:flex'

/** A titled row of product cards that pages sideways; hidden while loading, on error, or when empty. */
export function ProductCarousel({ title, query, excludeIds = [] }: Props) {
  const { t } = useTranslation()
  const products = useQuery({ queryKey: queryKeys.products(query), queryFn: () => fetchProducts(query) })
  const items = (products.data?.content ?? []).filter((product) => !excludeIds.includes(product.publicId))

  const track = useRef<HTMLUListElement>(null)
  const [page, setPage] = useState({ current: 1, total: 1 })
  const measure = useCallback(() => {
    const el = track.current
    if (!el || el.clientWidth === 0) return
    const total = Math.max(1, Math.ceil(el.scrollWidth / el.clientWidth - 0.01))
    const atEnd = el.scrollLeft + el.clientWidth >= el.scrollWidth - 2
    setPage({ total, current: atEnd ? total : Math.min(total, Math.round(el.scrollLeft / el.clientWidth) + 1) })
  }, [])

  useEffect(() => {
    measure()
    window.addEventListener('resize', measure)
    return () => window.removeEventListener('resize', measure)
  }, [measure, items.length])

  const scrollPage = (direction: 1 | -1) => track.current?.scrollBy({ left: direction * track.current.clientWidth, behavior: 'smooth' })

  if (items.length === 0) return null

  return (
    <section className="border-t border-gray-200 pt-4" aria-label={title}>
      <div className="mb-3 flex items-baseline justify-between gap-4">
        <h2 className="text-xl font-semibold text-gray-900">{title}</h2>
        {page.total > 1 && <p className="shrink-0 text-sm text-gray-600">{t('shop.pageOf', { current: page.current, total: page.total })}</p>}
      </div>
      <div className="relative md:px-14">
        <button type="button" className={`${arrow} left-0`} onClick={() => scrollPage(-1)} disabled={page.current <= 1} aria-label={t('shop.previousItems')}>
          <Chevron className="rotate-180" />
        </button>
        <ul ref={track} onScroll={measure} className="flex snap-x snap-mandatory gap-4 overflow-x-auto scroll-smooth pb-2 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden">
          {items.map((product) => (
            <li key={product.publicId} className="w-40 shrink-0 snap-start sm:w-48">
              <ProductCard product={product} />
            </li>
          ))}
        </ul>
        <button type="button" className={`${arrow} right-0`} onClick={() => scrollPage(1)} disabled={page.current >= page.total} aria-label={t('shop.nextItems')}>
          <Chevron />
        </button>
      </div>
    </section>
  )
}

function Chevron({ className }: { className?: string }) {
  return (
    <svg aria-hidden viewBox="0 0 24 24" className={`h-5 w-5 ${className ?? ''}`} fill="none" stroke="currentColor" strokeWidth={2.5} strokeLinecap="round" strokeLinejoin="round">
      <path d="m9 6 6 6-6 6" />
    </svg>
  )
}
