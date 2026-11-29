import { useTranslation } from 'react-i18next'
import { cancelAdminOrder, refundAdminOrder } from '@/api/adminOrders'
import { Card } from '@/components/ui'
import { DriverAction } from '@/features/admin/components/DriverAction'
import { ReasonAction } from '@/features/admin/components/ReasonAction'
import { StatusAction } from '@/features/admin/components/StatusAction'
import { TrackingAction } from '@/features/admin/components/TrackingAction'
import { orderActions } from '@/features/admin/lib/orderActions'
import type { AdminOrderDetail } from '@/types/adminOrders'
import type { Role } from '@/types/api'

/** Only the actions the order's status (and the user's role) allow; the backend checks each one again. */
export function OrderActionsPanel({ order, role }: { order: AdminOrderDetail; role: Role | undefined }) {
  const { t } = useTranslation()
  const actions = orderActions(order, role)
  const any = actions.nextStatuses.length > 0 || actions.assignDriver || actions.tracking || actions.cancel || actions.refund

  return (
    <Card className="space-y-4">
      <h2 className="font-semibold">{t('staff.actions.title')}</h2>
      {!any && <p className="text-sm text-gray-500">{order.status === 'PENDING_PAYMENT' ? t('staff.actions.waitingPayment') : t('staff.actions.none')}</p>}
      {/* key: reset the form to the saved value after every change of the order */}
      {actions.assignDriver && <DriverAction key={order.assignedDriver?.publicId ?? 'none'} order={order} />}
      {actions.tracking && <TrackingAction key={order.delivery.trackingNo ?? 'none'} order={order} />}
      {actions.nextStatuses.map((next) => (
        <StatusAction key={next.status} order={order} next={next} />
      ))}
      {(actions.cancel || actions.refund) && (
        <div className="space-y-2 border-t border-gray-200 pt-4">
          {actions.cancel && <ReasonAction order={order} kind="cancel" run={({ reason }) => cancelAdminOrder(order.publicId, reason)} />}
          {actions.refund && (
            <ReasonAction
              order={order}
              kind="refund"
              asksRestock={actions.refundAsksRestock}
              run={({ reason, restock }) => refundAdminOrder(order.publicId, reason, restock)}
            />
          )}
        </div>
      )}
    </Card>
  )
}
