import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Card, StatusBadge } from '@/components/ui'
import { formatDateTime, mapUrl } from '@/features/admin/lib/format'
import type { AdminOrderDetail } from '@/types/adminOrders'

function Item({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div>
      <dt className="text-xs text-gray-500">{label}</dt>
      <dd className="text-sm">{children}</dd>
    </div>
  )
}

/** Customer, delivery snapshot (with a map link / courier tracking) and payment. */
export function OrderInfoCard({ order }: { order: AdminOrderDetail }) {
  const { t, i18n } = useTranslation()
  const { delivery } = order
  const hasPin = delivery.latitude !== null && delivery.longitude !== null
  return (
    <Card className="space-y-4">
      <section>
        <h2 className="mb-2 font-semibold">{t('staff.detail.customer')}</h2>
        <dl className="grid gap-2 sm:grid-cols-2">
          <Item label={t('staff.detail.account')}>
            {order.customer ? (
              <>
                {order.customer.fullName}
                <span className="block text-xs text-gray-500">{order.customer.email}</span>
              </>
            ) : (
              '—'
            )}
          </Item>
          <Item label={t('staff.detail.receiver')}>
            {delivery.receiverName}
            <a href={`tel:${delivery.receiverPhone}`} className="block text-emerald-700 hover:underline">
              {delivery.receiverPhone}
            </a>
          </Item>
        </dl>
      </section>

      <section>
        <h2 className="mb-2 font-semibold">{t('staff.detail.delivery')}</h2>
        <dl className="grid gap-2 sm:grid-cols-2">
          <Item label={t('staff.detail.deliveryType')}>{t(`staff.deliveryType.${delivery.deliveryType}`)}</Item>
          {delivery.province && <Item label={t('staff.detail.province')}>{delivery.province}</Item>}
          {delivery.shippingAddress && <Item label={t('staff.detail.address')}>{delivery.shippingAddress}</Item>}
          {delivery.landmark && <Item label={t('staff.detail.landmark')}>{delivery.landmark}</Item>}
          {hasPin && (
            <Item label={t('staff.detail.map')}>
              <a href={mapUrl(delivery.latitude as number, delivery.longitude as number)} target="_blank" rel="noreferrer" className="text-emerald-700 hover:underline">
                {t('staff.detail.openMap')}
              </a>
            </Item>
          )}
          {delivery.deliveryCompanyName && (
            <Item label={t('staff.detail.company')}>
              {delivery.deliveryCompanyName}
              {delivery.courierBranch && <span className="block text-xs text-gray-500">{delivery.courierBranch}</span>}
            </Item>
          )}
          {delivery.deliveryType === 'CITY' && (
            <Item label={t('staff.detail.driver')}>
              {order.assignedDriver ? order.assignedDriver.fullName : <span className="text-gray-400">{t('staff.list.noDriver')}</span>}
              {order.assignedAt && <span className="block text-xs text-gray-500">{formatDateTime(order.assignedAt, i18n.language)}</span>}
            </Item>
          )}
          {delivery.deliveryType === 'PROVINCE' && (
            <Item label={t('staff.detail.tracking')}>
              {delivery.trackingNo ? (
                delivery.trackingUrl ? (
                  <a href={delivery.trackingUrl} target="_blank" rel="noreferrer" className="font-mono text-emerald-700 hover:underline">
                    {delivery.trackingNo}
                  </a>
                ) : (
                  <span className="font-mono">{delivery.trackingNo}</span>
                )
              ) : (
                <span className="text-gray-400">{t('staff.list.noTracking')}</span>
              )}
            </Item>
          )}
        </dl>
      </section>

      <section>
        <h2 className="mb-2 font-semibold">{t('staff.detail.payment')}</h2>
        <dl className="grid gap-2 sm:grid-cols-2">
          <Item label={t('staff.detail.paymentMethod')}>{t(`staff.paymentMethod.${order.paymentMethod}`)}</Item>
          <Item label={t('staff.detail.paymentStatus')}>
            {order.paymentStatus ? <StatusBadge kind="payment" status={order.paymentStatus} /> : <span className="text-gray-400">{t('staff.detail.noPayment')}</span>}
          </Item>
          {order.status === 'PENDING_PAYMENT' && order.expiresAt && (
            <Item label={t('staff.detail.expiresAt')}>{formatDateTime(order.expiresAt, i18n.language)}</Item>
          )}
        </dl>
      </section>

      {order.note && (
        <section>
          <h2 className="mb-1 font-semibold">{t('staff.detail.customerNote')}</h2>
          <p className="whitespace-pre-line text-sm text-gray-700">{order.note}</p>
        </section>
      )}
    </Card>
  )
}
