import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Money, StatusBadge } from '@/components/ui'
import { useDateFormat } from '@/features/profile/format'
import type { OrderListItem } from '@/types/account'

/** One row of "my orders": a card on every screen size, the whole card is the link. */
export function OrderListCard({ order }: { order: OrderListItem }) {
  const { t } = useTranslation()
  const { dateTime } = useDateFormat()
  return (
    <Link
      to={`/account/orders/${order.publicId}`}
      className="flex flex-col gap-2 rounded-xl border border-gray-200 bg-white p-4 shadow-sm hover:border-emerald-300 focus-visible:outline-2 focus-visible:outline-emerald-600 sm:flex-row sm:items-center sm:justify-between"
    >
      <div className="min-w-0">
        <p className="font-semibold">{t('account.orders.number', { no: order.orderNo })}</p>
        <p className="text-sm text-gray-500">
          {dateTime(order.createdAt)} · {t(`account.deliveryType.${order.deliveryType}`)} · {t(`account.paymentMethod.${order.paymentMethod}`)}
        </p>
      </div>
      <div className="flex items-center justify-between gap-3 sm:justify-end">
        <StatusBadge kind="order" status={order.status} />
        <Money amount={order.totalAmount} className="font-semibold" />
      </div>
    </Link>
  )
}
