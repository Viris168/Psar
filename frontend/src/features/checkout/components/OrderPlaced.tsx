import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Card, Money } from '@/components/ui'
import type { CheckoutResponse } from '@/types/shop'

const linkButton = 'inline-flex h-10 items-center justify-center rounded-lg px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-600'

/** Cash-on-delivery confirmation after POST /api/checkout. */
export function OrderPlaced({ order }: { order: CheckoutResponse }) {
  const { t } = useTranslation()
  return (
    <Card className="mx-auto max-w-lg space-y-4 text-center">
      <div aria-hidden className="mx-auto flex h-14 w-14 items-center justify-center rounded-full bg-emerald-100 text-3xl text-emerald-700">
        ✓
      </div>
      <h1 className="text-2xl font-semibold" role="status">
        {t('shop.placed.title')}
      </h1>
      <p className="text-gray-700">{t('shop.placed.orderNo', { orderNo: order.orderNo })}</p>
      <p className="text-gray-700">
        {t('shop.placed.payCash')} <Money amount={order.totalAmount} className="font-semibold" />
      </p>
      <div className="flex flex-col gap-2 sm:flex-row sm:justify-center">
        <Link to={`/account/orders/${order.publicId}`} className={`${linkButton} bg-emerald-700 text-white hover:bg-emerald-800`}>
          {t('shop.placed.viewOrder')}
        </Link>
        <Link to="/" className={`${linkButton} border border-gray-300 bg-white hover:bg-gray-50`}>
          {t('shop.placed.keepShopping')}
        </Link>
      </div>
    </Card>
  )
}
