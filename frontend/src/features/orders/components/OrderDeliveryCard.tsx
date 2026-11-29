import { useTranslation } from 'react-i18next'
import { Card } from '@/components/ui'
import type { OrderDelivery } from '@/types/account'

const linkClass = 'font-medium text-emerald-700 hover:underline'

function isWebUrl(url: string): boolean {
  return /^https?:\/\//i.test(url)
}

/** Where the order goes (the address snapshot) and how to follow it. */
export function OrderDeliveryCard({ delivery }: { delivery: OrderDelivery }) {
  const { t } = useTranslation()
  const hasPin = delivery.latitude !== null && delivery.longitude !== null
  return (
    <Card>
      <h2 className="font-semibold">{t('account.order.delivery')}</h2>
      <dl className="mt-3 grid gap-x-4 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
        <dt className="text-gray-500">{t('account.order.deliveryType')}</dt>
        <dd>{t(`account.deliveryType.${delivery.deliveryType}`)}</dd>
        <dt className="text-gray-500">{t('account.order.receiver')}</dt>
        <dd>
          {delivery.receiverName} · <a href={`tel:${delivery.receiverPhone}`} className={linkClass}>{delivery.receiverPhone}</a>
        </dd>
        {delivery.shippingAddress && (
          <>
            <dt className="text-gray-500">{t('account.order.address')}</dt>
            <dd>
              {delivery.shippingAddress}
              {delivery.province && !delivery.shippingAddress.includes(delivery.province) && `, ${delivery.province}`}
            </dd>
          </>
        )}
        {!delivery.shippingAddress && delivery.province && (
          <>
            <dt className="text-gray-500">{t('account.order.province')}</dt>
            <dd>{delivery.province}</dd>
          </>
        )}
        {delivery.landmark && (
          <>
            <dt className="text-gray-500">{t('account.order.landmark')}</dt>
            <dd>{delivery.landmark}</dd>
          </>
        )}
        {hasPin && (
          <>
            <dt className="text-gray-500">{t('account.order.map')}</dt>
            <dd>
              <a
                href={`https://www.openstreetmap.org/?mlat=${delivery.latitude}&mlon=${delivery.longitude}#map=17/${delivery.latitude}/${delivery.longitude}`}
                target="_blank"
                rel="noopener noreferrer"
                className={linkClass}
              >
                {t('account.order.openMap')}
              </a>
            </dd>
          </>
        )}
        {delivery.deliveryCompanyName && (
          <>
            <dt className="text-gray-500">{t('account.order.company')}</dt>
            <dd>
              {delivery.deliveryCompanyName}
              {delivery.courierBranch && ` · ${delivery.courierBranch}`}
            </dd>
          </>
        )}
        {delivery.trackingNo && (
          <>
            <dt className="text-gray-500">{t('account.order.tracking')}</dt>
            <dd>
              <span className="font-mono">{delivery.trackingNo}</span>
              {delivery.trackingUrl && isWebUrl(delivery.trackingUrl) && (
                <>
                  {' · '}
                  <a href={delivery.trackingUrl} target="_blank" rel="noopener noreferrer" className={linkClass}>
                    {t('account.order.trackParcel')}
                  </a>
                </>
              )}
            </dd>
          </>
        )}
      </dl>
    </Card>
  )
}
