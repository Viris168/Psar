import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Badge, Money, StatusBadge } from '@/components/ui'
import { DriverOrTracking } from '@/features/admin/components/OrderListMeta'
import { formatDateTime } from '@/features/admin/lib/format'
import type { AdminOrderListItem } from '@/types/adminOrders'

/** A table from md up, cards below (375 px). */
export function OrdersTable({ orders }: { orders: AdminOrderListItem[] }) {
  const { t, i18n } = useTranslation()
  const detail = (order: AdminOrderListItem) => `/admin/orders/${order.publicId}`

  return (
    <>
      <ul className="space-y-3 md:hidden">
        {orders.map((order) => (
          <li key={order.publicId}>
            <Link to={detail(order)} className="block rounded-xl border border-gray-200 bg-white p-4 shadow-sm hover:border-emerald-300 focus-visible:outline-2 focus-visible:outline-emerald-600">
              <div className="flex items-start justify-between gap-2">
                <span className="font-semibold">{order.orderNo}</span>
                <StatusBadge kind="order" status={order.status} />
              </div>
              <p className="mt-1 text-sm text-gray-700">
                {order.receiverName} · {order.receiverPhone}
              </p>
              <div className="mt-2 flex flex-wrap items-center gap-2 text-xs text-gray-600">
                <Badge>{t(`staff.deliveryType.${order.deliveryType}`)}</Badge>
                <Badge>{t(`staff.paymentMethod.${order.paymentMethod}`)}</Badge>
                <DriverOrTracking order={order} />
              </div>
              <div className="mt-2 flex items-center justify-between text-sm">
                <span className="text-gray-500">{formatDateTime(order.createdAt, i18n.language)}</span>
                <Money amount={order.totalAmount} className="font-semibold" />
              </div>
            </Link>
          </li>
        ))}
      </ul>

      <div className="hidden overflow-x-auto rounded-xl border border-gray-200 bg-white md:block">
        <table className="w-full text-left text-sm">
          <thead className="border-b border-gray-200 bg-gray-50 text-xs uppercase text-gray-500">
            <tr>
              <th scope="col" className="px-3 py-2">{t('staff.list.orderNo')}</th>
              <th scope="col" className="px-3 py-2">{t('staff.list.customer')}</th>
              <th scope="col" className="px-3 py-2">{t('staff.list.delivery')}</th>
              <th scope="col" className="px-3 py-2">{t('staff.list.status')}</th>
              <th scope="col" className="px-3 py-2">{t('staff.list.payment')}</th>
              <th scope="col" className="px-3 py-2 text-right">{t('staff.list.total')}</th>
              <th scope="col" className="px-3 py-2">{t('staff.list.driverTracking')}</th>
              <th scope="col" className="px-3 py-2">{t('staff.list.created')}</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-gray-100">
            {orders.map((order) => (
              <tr key={order.publicId} className="hover:bg-gray-50">
                <td className="px-3 py-2 font-medium">
                  <Link to={detail(order)} className="text-emerald-700 hover:underline">
                    {order.orderNo}
                  </Link>
                </td>
                <td className="px-3 py-2">
                  <div>{order.receiverName}</div>
                  <div className="text-xs text-gray-500">{order.receiverPhone}</div>
                </td>
                <td className="px-3 py-2">{t(`staff.deliveryType.${order.deliveryType}`)}</td>
                <td className="px-3 py-2">
                  <StatusBadge kind="order" status={order.status} />
                </td>
                <td className="px-3 py-2">{t(`staff.paymentMethod.${order.paymentMethod}`)}</td>
                <td className="px-3 py-2 text-right">
                  <Money amount={order.totalAmount} />
                </td>
                <td className="px-3 py-2">
                  <DriverOrTracking order={order} />
                </td>
                <td className="whitespace-nowrap px-3 py-2 text-gray-500">{formatDateTime(order.createdAt, i18n.language)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  )
}
