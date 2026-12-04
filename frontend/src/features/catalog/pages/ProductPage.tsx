import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { fetchProduct, fetchProducts } from '@/api/catalog'
import { queryKeys } from '@/api/queryKeys'
import { Button, EmptyState, ErrorState, LoadingState, Money, useToast } from '@/components/ui'
import { cn } from '@/components/ui/cn'
import { QuantityStepper, MAX_QUANTITY } from '@/features/cart/components/QuantityStepper'
import { useCartMutations } from '@/features/cart/useCartMutations'
import { ProductCarousel } from '@/features/catalog/components/ProductCarousel'
import { ProductGallery } from '@/features/catalog/components/ProductGallery'
import { FavoriteButton } from '@/features/favorites/components/FavoriteButton'
import { apiErrorMessage, parseApiError } from '@/lib/apiError'
import { useAuthState } from '@/lib/auth'
import { localizedName } from '@/lib/localized'
import type { ProductCard } from '@/types/api'

/** ?add=N after login: the item the visitor tried to add before logging in. */
function pendingAdd(params: URLSearchParams): number | null {
  const value = Number.parseInt(params.get('add') ?? '', 10)
  return Number.isInteger(value) && value >= 1 && value <= MAX_QUANTITY ? value : null
}

export function ProductPage() {
  const { slug = '' } = useParams()
  const { t, i18n } = useTranslation()
  const navigate = useNavigate()
  const location = useLocation()
  const [params, setParams] = useSearchParams()
  const { status, user } = useAuthState()
  const toast = useToast()
  const { add } = useCartMutations()
  const [quantity, setQuantity] = useState(1)

  const product = useQuery({ queryKey: queryKeys.product(slug), queryFn: () => fetchProduct(slug) })
  const isCustomer = user?.role === 'CUSTOMER'

  // Related = the parent category (it includes its subcategories), so small leaf categories still have neighbours.
  // Same query as the related carousel (shared cache), read here so "featured" can skip what "related" already shows.
  const category = product.data && (product.data.breadcrumb.at(-2) ?? product.data.breadcrumb.at(-1))
  const relatedQuery = { category: category?.slug, size: 24 }
  const related = useQuery({ queryKey: queryKeys.products(relatedQuery), queryFn: () => fetchProducts(relatedQuery), enabled: !!category })
  const relatedIds = related.data?.content.map((p) => p.publicId) ?? []

  const addToCart = (productPublicId: string, qty: number) =>
    add.mutate(
      { productPublicId, quantity: qty },
      {
        onSuccess: () => toast.success(t('shop.addedToCart', { count: qty })),
        onError: (error) => toast.error(apiErrorMessage(error, t('shop.addFailed'))),
      },
    )

  // Back from login with ?add=N: add it once, then drop the param so a reload doesn't add it again.
  const resumed = useRef(false)
  const addAfterLogin = pendingAdd(params)
  const productId = product.data?.publicId
  const resume = useRef<(id: string, qty: number) => void>(() => {})
  useEffect(() => {
    resume.current = (id, qty) => {
      const next = new URLSearchParams(params)
      next.delete('add')
      setParams(next, { replace: true })
      if (isCustomer) addToCart(id, qty)
    }
  })
  useEffect(() => {
    if (resumed.current || addAfterLogin === null || !productId || status === 'loading') return
    resumed.current = true
    resume.current(productId, addAfterLogin)
  }, [addAfterLogin, productId, status])

  const onAdd = () => {
    if (!product.data) return
    if (!user) {
      const back = `${location.pathname}?add=${quantity}`
      navigate(`/login?next=${encodeURIComponent(back)}`)
      return
    }
    addToCart(product.data.publicId, quantity)
  }

  if (product.isPending) return <LoadingState />
  if (product.isError) {
    if (parseApiError(product.error).status === 404) {
      return <EmptyState title={t('shop.productNotFound')} action={<Link to="/" className="text-emerald-700 hover:underline">{t('common.backHome')}</Link>} />
    }
    return <ErrorState error={product.error} onRetry={() => void product.refetch()} />
  }

  const item = product.data
  const name = localizedName(item, i18n.language)
  const card: ProductCard = {
    ...item,
    mainImageUrl: (item.images.find((image) => image.main) ?? item.images[0])?.url ?? null,
    category: item.breadcrumb.at(-1) ?? { slug: '', name: '', nameKh: null },
  }

  return (
    <div className="space-y-6">
      <nav aria-label={t('shop.breadcrumb')} className="text-sm text-gray-500">
        <ol className="flex flex-wrap items-center gap-1">
          <li>
            <Link to="/" className="hover:text-emerald-700 hover:underline">
              {t('nav.home')}
            </Link>
          </li>
          {item.breadcrumb.map((category) => (
            <li key={category.slug} className="flex items-center gap-1">
              <span aria-hidden>/</span>
              <Link to={`/?category=${encodeURIComponent(category.slug)}`} className="hover:text-emerald-700 hover:underline">
                {localizedName(category, i18n.language)}
              </Link>
            </li>
          ))}
          <li className="flex items-center gap-1 text-gray-800" aria-current="page">
            <span aria-hidden>/</span>
            {name}
          </li>
        </ol>
      </nav>

      <div className="grid gap-8 md:grid-cols-2 md:gap-14">
        <ProductGallery images={item.images} name={name} />

        <div className="space-y-5">
          <div className="space-y-2">
            <h1 className="text-3xl font-normal text-gray-900">{name}</h1>
            {i18n.language === 'km' && item.nameKh && <p className="text-sm text-gray-500">{item.name}</p>}
            {item.description && <p className="whitespace-pre-line text-gray-600">{item.description}</p>}
            <p className="text-xs text-gray-400">{t('shop.sku', { sku: item.sku })}</p>
          </div>

          <p className="border-b border-gray-200 pb-5 text-2xl text-gray-900">
            <Money amount={item.sellPrice} />
            {item.unit && <span className="text-base text-gray-500"> / {item.unit}</span>}
          </p>

          <p
            className={cn(
              'inline-flex items-center gap-2 rounded-full border px-2.5 py-0.5 text-xs font-medium',
              item.inStock ? 'border-emerald-500 bg-emerald-50 text-emerald-800' : 'border-red-500 bg-red-50 text-red-700',
            )}
          >
            <span aria-hidden className={cn('h-2 w-2 rounded-full', item.inStock ? 'bg-emerald-600' : 'bg-red-600')} />
            {item.inStock ? t('shop.inStock') : t('catalog.outOfStock')}
          </p>

          {item.inStock && (
            <div className="flex flex-wrap items-center gap-3">
              <QuantityStepper
                value={quantity}
                onChange={setQuantity}
                disabled={add.isPending}
                label={t('shop.quantityOf', { name })}
                className="rounded-full! px-1 [&_button]:rounded-full [&_input]:border-x-0"
              />
              <Button onClick={onAdd} loading={add.isPending} disabled={user !== null && !isCustomer} className="h-11! min-w-40 rounded-full! px-6! text-base!">
                {!add.isPending && <CartIcon />}
                {t('shop.addToCart')}
              </Button>
              <FavoriteButton product={card} className="h-11 w-11" />
            </div>
          )}
          {!item.inStock && <FavoriteButton product={card} className="h-11 w-11" />}
          {user && !isCustomer && <p className="text-sm text-gray-500">{t('shop.staffCannotBuy')}</p>}
          {!user && item.inStock && <p className="text-sm text-gray-500">{t('shop.loginToBuy')}</p>}

          <ul className="space-y-1 pt-2 text-sm text-gray-600">
            <li>{t('shop.deliveryInfo')}</li>
            <li>{t('shop.paymentInfo')}</li>
          </ul>
        </div>
      </div>

      <div className="space-y-8 pt-6">
        {category && <ProductCarousel title={t('shop.relatedItems')} query={relatedQuery} excludeIds={[item.publicId]} />}
        <ProductCarousel title={t('shop.featuredItems')} query={{ size: 24 }} excludeIds={[item.publicId, ...relatedIds]} />
      </div>
    </div>
  )
}

function CartIcon() {
  return (
    <svg aria-hidden viewBox="0 0 24 24" className="h-5 w-5" fill="currentColor">
      <path d="M3 3h2.2l.6 2H21l-2.4 8.4a1 1 0 0 1-1 .6H8.3l.6 2H19v2H8.2a1 1 0 0 1-1-.7L4.5 5H3V3Zm6 16.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3Zm8 0a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3Z" />
    </svg>
  )
}
