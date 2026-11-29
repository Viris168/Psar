import { useTranslation } from 'react-i18next'
import { Badge, Card, Money } from '@/components/ui'
import type { AdminOrderDetail } from '@/types/adminOrders'

function Row({ label, amount, negative, strong }: { label: string; amount: number; negative?: boolean; strong?: boolean }) {
  return (
    <div className={strong ? 'flex justify-between border-t border-gray-200 pt-2 font-semibold' : 'flex justify-between text-gray-700'}>
      <dt>{label}</dt>
      <dd>
        {negative && '−'}
        <Money amount={amount} />
      </dd>
    </div>
  )
}

/** Lines and the money breakdown exactly as the order stored them (no maths here). */
export function OrderItemsCard({ order }: { order: AdminOrderDetail }) {
  const { t } = useTranslation()
  const { money } = order
  return (
    <Card className="space-y-4">
      <h2 className="font-semibold">{t('staff.detail.items')}</h2>
      <ul className="divide-y divide-gray-100">
        {order.items.map((item) => (
          <li key={item.sku} className="flex justify-between gap-3 py-2 text-sm">
            <div className="min-w-0">
              <p className="font-medium">{item.productName}</p>
              <p className="text-xs text-gray-500">
                {item.sku} · {item.quantity} × <Money amount={item.unitPrice} />
                {item.freeQuantity > 0 && ` · ${t('staff.detail.free', { count: item.freeQuantity })}`}
                {Number(item.discountAmount) > 0 && (
                  <>
                    {' · '}
                    {t('staff.detail.discount')} −<Money amount={item.discountAmount} />
                  </>
                )}
              </p>
            </div>
            <Money amount={item.lineTotal} className="shrink-0 font-medium" />
          </li>
        ))}
      </ul>

      <dl className="space-y-1 text-sm">
        <Row label={t('staff.money.subtotal')} amount={money.subtotal} />
        {Number(money.productDiscount) > 0 && <Row label={t('staff.money.productDiscount')} amount={money.productDiscount} negative />}
        {Number(money.orderDiscount) > 0 && <Row label={t('staff.money.orderDiscount')} amount={money.orderDiscount} negative />}
        {Number(money.rewardDiscount) > 0 && <Row label={t('staff.money.rewardDiscount')} amount={money.rewardDiscount} negative />}
        <Row label={t('staff.money.deliveryFee')} amount={money.deliveryFee} />
        <Row label={t('staff.money.total')} amount={money.totalAmount} strong />
      </dl>

      {(order.promotions.length > 0 || order.voucher || order.memberOrder) && (
        <div className="space-y-2 text-sm">
          {order.promotions.map((promotion) => (
            <p key={`${promotion.promotionName}-${promotion.level}`} className="flex flex-wrap items-center gap-2">
              <Badge tone="blue">{t('staff.detail.promotion')}</Badge>
              {promotion.promotionName}
              {promotion.couponCode && <span className="font-mono text-xs">{promotion.couponCode}</span>}
              <span>
                −<Money amount={promotion.discountAmount} />
              </span>
              {promotion.released && <Badge>{t('staff.detail.released')}</Badge>}
            </p>
          ))}
          {order.voucher && (
            <p className="flex flex-wrap items-center gap-2">
              <Badge tone="purple">{t('staff.detail.voucher')}</Badge>
              {order.voucher.rewardName}
              <span className="font-mono text-xs">{order.voucher.code}</span>
              {order.voucher.released && <Badge>{t('staff.detail.released')}</Badge>}
            </p>
          )}
          {order.memberOrder && (
            <p className="flex flex-wrap items-center gap-2">
              <Badge tone="green">{t('staff.detail.memberOrder')}</Badge>
              {order.freeMemberDelivery && t('staff.detail.freeMemberDelivery')}
            </p>
          )}
        </div>
      )}
    </Card>
  )
}
