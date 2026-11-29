import { useTranslation } from 'react-i18next'
import type { AdminOrderListItem } from '@/types/adminOrders'

/** Driver for CITY, tracking number for PROVINCE, or "not yet". */
export function DriverOrTracking({ order }: { order: AdminOrderListItem }) {
  const { t } = useTranslation()
  if (order.deliveryType === 'CITY') {
    return order.assignedDriver ? <span>{order.assignedDriver.fullName}</span> : <span className="text-gray-400">{t('staff.list.noDriver')}</span>
  }
  return order.trackingNo ? <span className="font-mono text-xs">{order.trackingNo}</span> : <span className="text-gray-400">{t('staff.list.noTracking')}</span>
}
