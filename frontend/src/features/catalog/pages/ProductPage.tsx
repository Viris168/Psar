import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { fetchProduct } from '@/api/catalog'
import { queryKeys } from '@/api/queryKeys'
import { Badge, Button, EmptyState, ErrorState, LoadingState, Money, useToast } from '@/components/ui'
import { QuantityStepper, MAX_QUANTITY } from '@/features/cart/components/QuantityStepper'
import { useCartMutations } from '@/features/cart/useCartMutations'
import { ProductGallery } from '@/features/catalog/components/ProductGallery'
import { apiErrorMessage, parseApiError } from '@/lib/apiError'
import { useAuthState } from '@/lib/auth'
import { localizedName } from '@/lib/localized'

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

      <div className="grid gap-6 md:grid-cols-2 md:gap-10">
        <ProductGallery images={item.images} name={name} />

        <div className="space-y-4">
          <div>
            <h1 className="text-2xl font-semibold">{name}</h1>
            {i18n.language === 'km' && item.nameKh && <p className="text-sm text-gray-500">{item.name}</p>}
            <p className="mt-1 text-xs text-gray-500">{t('shop.sku', { sku: item.sku })}</p>
          </div>
          <p className="text-3xl font-bold text-emerald-700">
            <Money amount={item.sellPrice} />
            {item.unit && <span className="text-base font-normal text-gray-500"> / {item.unit}</span>}
          </p>
          <Badge tone={item.inStock ? 'green' : 'gray'}>{item.inStock ? t('shop.inStock') : t('catalog.outOfStock')}</Badge>

          {item.inStock && (
            <div className="flex flex-wrap items-center gap-3">
              <QuantityStepper value={quantity} onChange={setQuantity} disabled={add.isPending} label={t('shop.quantityOf', { name })} />
              <Button onClick={onAdd} loading={add.isPending} disabled={user !== null && !isCustomer} className="min-w-40">
                {t('shop.addToCart')}
              </Button>
            </div>
          )}
          {user && !isCustomer && <p className="text-sm text-gray-500">{t('shop.staffCannotBuy')}</p>}
          {!user && item.inStock && <p className="text-sm text-gray-500">{t('shop.loginToBuy')}</p>}

          {item.description && (
            <section className="border-t border-gray-200 pt-4">
              <h2 className="mb-2 font-semibold">{t('shop.description')}</h2>
              <p className="whitespace-pre-line text-sm text-gray-700">{item.description}</p>
            </section>
          )}
        </div>
      </div>
    </div>
  )
}
