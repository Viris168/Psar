import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { fetchCart } from '@/api/cart'
import { queryKeys } from '@/api/queryKeys'
import { Button, Card, ConfirmDialog, EmptyState, ErrorState, LoadingState, Money, useToast } from '@/components/ui'
import { CartLine } from '@/features/cart/components/CartLine'
import { useCartMutations } from '@/features/cart/useCartMutations'
import { apiErrorMessage } from '@/lib/apiError'

const linkButton = 'inline-flex h-10 items-center justify-center rounded-lg bg-emerald-700 px-4 text-sm font-medium text-white hover:bg-emerald-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-600'

export function CartPage() {
  const { t } = useTranslation()
  const toast = useToast()
  const cart = useQuery({ queryKey: queryKeys.cart, queryFn: fetchCart })
  const { update, remove, clear } = useCartMutations()
  const [confirmClear, setConfirmClear] = useState(false)
  const busy = update.isPending || remove.isPending || clear.isPending
  const onError = (error: unknown) => toast.error(apiErrorMessage(error, t('common.errorGeneric')))

  if (cart.isPending) return <LoadingState />
  if (cart.isError) return <ErrorState error={cart.error} onRetry={() => void cart.refetch()} />

  const { items, subtotal, totalQuantity } = cart.data
  if (items.length === 0) {
    return (
      <div className="space-y-4">
        <h1 className="text-2xl font-semibold">{t('shop.cart.title')}</h1>
        <EmptyState title={t('shop.cart.empty')} description={t('shop.cart.emptyHint')} action={<Link to="/" className={linkButton}>{t('shop.cart.browse')}</Link>} />
      </div>
    )
  }

  const blocked = items.some((item) => !item.available || !item.inStock)

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-2">
        <h1 className="text-2xl font-semibold">{t('shop.cart.title')}</h1>
        <Button variant="ghost" size="sm" onClick={() => setConfirmClear(true)} disabled={busy}>
          {t('shop.cart.clear')}
        </Button>
      </div>

      <div className="grid gap-4 lg:grid-cols-[1fr_20rem]">
        <Card className="py-0 sm:py-0">
          <ul className="divide-y divide-gray-200">
            {items.map((item) => (
              <CartLine
                key={item.productPublicId}
                item={item}
                busy={busy}
                onQuantity={(quantity) => update.mutate({ productPublicId: item.productPublicId, quantity }, { onError })}
                onRemove={() => remove.mutate(item.productPublicId, { onError })}
              />
            ))}
          </ul>
        </Card>

        <Card className="h-fit space-y-3">
          <div className="flex justify-between text-sm">
            <span>{t('shop.cart.items', { count: totalQuantity })}</span>
          </div>
          <div className="flex justify-between text-lg font-semibold">
            <span>{t('shop.subtotal')}</span>
            <Money amount={subtotal} />
          </div>
          <p className="text-xs text-gray-500">{t('shop.cart.feesAtCheckout')}</p>
          {blocked && (
            <p role="alert" className="rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-800">
              {t('shop.cart.fixProblems')}
            </p>
          )}
          {blocked ? (
            <Button className="w-full" disabled>
              {t('shop.cart.checkout')}
            </Button>
          ) : (
            <Link to="/checkout" className={`${linkButton} w-full`}>
              {t('shop.cart.checkout')}
            </Link>
          )}
          <Link to="/" className="block text-center text-sm text-emerald-700 hover:underline">
            {t('shop.cart.continue')}
          </Link>
        </Card>
      </div>

      <ConfirmDialog
        open={confirmClear}
        title={t('shop.cart.clearTitle')}
        tone="danger"
        confirmLabel={t('shop.cart.clear')}
        pending={clear.isPending}
        onCancel={() => setConfirmClear(false)}
        onConfirm={() => clear.mutate(undefined, { onSuccess: () => setConfirmClear(false), onError })}
      >
        {t('shop.cart.clearBody')}
      </ConfirmDialog>
    </div>
  )
}
