import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Badge, Card, Money } from '@/components/ui'
import type { OrderDetail } from '@/types/account'

function Row({ label, children, strong }: { label: ReactNode; children: ReactNode; strong?: boolean }) {
  return (
    <div className={strong ? 'flex justify-between gap-3 border-t border-gray-200 pt-2 text-base font-semibold' : 'flex justify-between gap-3'}>
      <dt className="min-w-0">{label}</dt>
      <dd className="shrink-0">{children}</dd>
    </div>
  )
}

/** The money breakdown as the backend priced it. Nothing is added up here. */
export function OrderMoneyCard({ order }: { order: OrderDetail }) {
  const { t } = useTranslation()
  const { money } = order
  return (
    <Card>
      <h2 className="font-semibold">{t('account.order.summary')}</h2>
      <dl className="mt-3 space-y-2 text-sm">
        <Row label={t('account.order.subtotal')}>
          <Money amount={money.subtotal} />
        </Row>
        {Number(money.productDiscount) > 0 && (
          <Row label={t('account.order.productDiscount')}>
            −<Money amount={money.productDiscount} />
          </Row>
        )}
        {Number(money.orderDiscount) > 0 && (
          <Row label={t('account.order.orderDiscount')}>
            −<Money amount={money.orderDiscount} />
          </Row>
        )}
        {Number(money.rewardDiscount) > 0 && (
          <Row label={t('account.order.rewardDiscount')}>
            −<Money amount={money.rewardDiscount} />
          </Row>
        )}
        <Row label={t('account.order.deliveryFee')}>
          {order.freeMemberDelivery ? <span className="font-medium text-emerald-700">{t('account.order.freeMemberDelivery')}</span> : <Money amount={money.deliveryFee} />}
        </Row>
        <Row label={t('account.order.total')} strong>
          <Money amount={money.totalAmount} />
        </Row>
      </dl>

      {(order.promotions.length > 0 || order.voucher) && (
        <div className="mt-4 space-y-2 border-t border-gray-100 pt-3 text-sm">
          <h3 className="font-medium">{t('account.order.savings')}</h3>
          <ul className="space-y-1">
            {order.promotions.map((promotion, index) => (
              <li key={`${promotion.promotionName}-${index}`} className="flex flex-wrap items-center justify-between gap-2">
                <span>
                  {promotion.promotionName}
                  {promotion.couponCode && <span className="ml-1 font-mono text-gray-500">({promotion.couponCode})</span>}
                  {promotion.released && (
                    <Badge className="ml-2" tone="gray">
                      {t('account.order.released')}
                    </Badge>
                  )}
                </span>
                <span>
                  −<Money amount={promotion.discountAmount} />
                </span>
              </li>
            ))}
            {order.voucher && (
              <li className="flex flex-wrap items-center justify-between gap-2">
                <span>
                  {t('account.order.voucher', { name: order.voucher.rewardName })}
                  <span className="ml-1 font-mono text-gray-500">({order.voucher.code})</span>
                  {order.voucher.released && (
                    <Badge className="ml-2" tone="gray">
                      {t('account.order.released')}
                    </Badge>
                  )}
                </span>
                {order.voucher.discountAmount !== null && Number(order.voucher.discountAmount) > 0 && (
                  <span>
                    −<Money amount={order.voucher.discountAmount} />
                  </span>
                )}
              </li>
            )}
          </ul>
        </div>
      )}
    </Card>
  )
}
