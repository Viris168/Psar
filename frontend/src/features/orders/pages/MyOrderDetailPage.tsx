import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router-dom'
import { useAuthState } from '@/lib/auth'
import { fetchMyOrder } from '@/api/orders'
import { queryKeys } from '@/api/queryKeys'
import { Badge, Button, ErrorState, LoadingState, StatusBadge } from '@/components/ui'
import { CancelOrderDialog } from '@/features/orders/components/CancelOrderDialog'
import { OrderDeliveryCard } from '@/features/orders/components/OrderDeliveryCard'
import { OrderItemsCard } from '@/features/orders/components/OrderItemsCard'
import { OrderMoneyCard } from '@/features/orders/components/OrderMoneyCard'
import { OrderTimeline } from '@/features/orders/components/OrderTimeline'
import { canCancelOrder, canPayOrder } from '@/features/orders/orderRules'
import { useDateFormat } from '@/features/profile/format'

const primaryLink =
  'inline-flex h-10 items-center justify-center rounded-lg bg-emerald-700 px-4 text-sm font-medium text-white hover:bg-emerald-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-600'

export function MyOrderDetailPage() {
  const { t } = useTranslation()
  const { user } = useAuthState()
  const { dateTime } = useDateFormat()
  const { publicId = '' } = useParams()
  const [cancelling, setCancelling] = useState(false)
  const order = useQuery({ queryKey: queryKeys.myOrder(publicId), queryFn: () => fetchMyOrder(publicId) })

  if (order.isPending) return <LoadingState />
  if (order.isError) return <ErrorState error={order.error} onRetry={() => void order.refetch()} />
  const data = order.data

  return (
    <section className="space-y-4">
      <Link to="/account/orders" className="text-sm text-emerald-700 hover:underline">
        ← {t('account.order.back')}
      </Link>

      <header className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="space-y-1">
          <h1 className="text-2xl font-semibold">{t('account.orders.number', { no: data.orderNo })}</h1>
          <p className="text-sm text-gray-500">{t('account.order.placedAt', { date: dateTime(data.createdAt) })}</p>
          <div className="flex flex-wrap items-center gap-2 pt-1">
            <StatusBadge kind="order" status={data.status} />
            <span className="text-sm text-gray-600">{t(`account.paymentMethod.${data.paymentMethod}`)}</span>
            {data.paymentStatus && <StatusBadge kind="payment" status={data.paymentStatus} />}
            {data.memberOrder && <Badge tone="green">{t('account.order.memberOrder')}</Badge>}
          </div>
          {canPayOrder(data) && data.expiresAt && (
            <p className="text-sm text-amber-700">{t('account.order.payBefore', { date: dateTime(data.expiresAt) })}</p>
          )}
        </div>
        <div className="flex flex-col gap-2 sm:flex-row">
          {user && <Link to="/chat" state={{ order: data.publicId, owner: user.publicId }}
            className="inline-flex min-h-10 items-center justify-center rounded-lg border border-emerald-700 px-3 text-sm font-medium text-emerald-800">
            {t('assistant.askOrder')}
          </Link>}
          {canPayOrder(data) && (
            <Link to={`/orders/${data.publicId}/pay`} className={primaryLink}>
              {t('account.order.payNow')}
            </Link>
          )}
          {canCancelOrder(data) && (
            <Button variant="secondary" onClick={() => setCancelling(true)}>
              {t('account.order.cancel')}
            </Button>
          )}
        </div>
      </header>

      {data.note && (
        <p className="rounded-lg bg-gray-50 px-3 py-2 text-sm text-gray-700">
          <span className="font-medium">{t('account.order.note')}:</span> {data.note}
        </p>
      )}

      <div className="grid gap-4 lg:grid-cols-[1fr_20rem]">
        <div className="space-y-4">
          <OrderItemsCard items={data.items} />
          <OrderDeliveryCard delivery={data.delivery} />
        </div>
        <div className="space-y-4">
          <OrderMoneyCard order={data} />
          <OrderTimeline entries={data.timeline} />
        </div>
      </div>

      <CancelOrderDialog orderPublicId={data.publicId} open={cancelling} onClose={() => setCancelling(false)} />
    </section>
  )
}
