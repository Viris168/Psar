import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router-dom'
import { fetchAdminOrder } from '@/api/adminOrders'
import { queryKeys } from '@/api/queryKeys'
import { Badge, ErrorState, LoadingState, Money, StatusBadge } from '@/components/ui'
import { OrderActionsPanel } from '@/features/admin/components/OrderActionsPanel'
import { OrderInfoCard } from '@/features/admin/components/OrderInfoCard'
import { OrderItemsCard } from '@/features/admin/components/OrderItemsCard'
import { OrderTimeline } from '@/features/admin/components/OrderTimeline'
import { formatDateTime } from '@/features/admin/lib/format'
import { useAuthState } from '@/lib/auth'

export const ORDER_REFRESH_MS = 30_000

export function AdminOrderDetailPage() {
  const { t, i18n } = useTranslation()
  const { publicId = '' } = useParams()
  const { user } = useAuthState()
  const order = useQuery({
    queryKey: queryKeys.adminOrder(publicId),
    queryFn: () => fetchAdminOrder(publicId),
    refetchInterval: ORDER_REFRESH_MS,
  })

  return (
    <div className="space-y-4">
      <Link to="/admin/orders" className="text-sm text-emerald-700 hover:underline">
        ← {t('staff.detail.back')}
      </Link>

      {order.isPending && <LoadingState />}
      {order.isError && <ErrorState error={order.error} onRetry={() => void order.refetch()} />}
      {order.data && (
        <>
          <header className="flex flex-wrap items-center gap-3">
            <h1 className="text-2xl font-bold">{t('staff.detail.title', { orderNo: order.data.orderNo })}</h1>
            <StatusBadge kind="order" status={order.data.status} />
            <Badge>{t(`staff.deliveryType.${order.data.delivery.deliveryType}`)}</Badge>
            <span className="text-sm text-gray-500">{formatDateTime(order.data.createdAt, i18n.language)}</span>
            <Money amount={order.data.money.totalAmount} className="ml-auto text-lg font-semibold" />
          </header>

          <div className="grid gap-4 lg:grid-cols-3">
            <div className="space-y-4 lg:order-2">
              <OrderActionsPanel order={order.data} role={user?.role} />
            </div>
            <div className="space-y-4 lg:order-1 lg:col-span-2">
              <OrderInfoCard order={order.data} />
              <OrderItemsCard order={order.data} />
              <OrderTimeline timeline={order.data.timeline} />
            </div>
          </div>
        </>
      )}
    </div>
  )
}
