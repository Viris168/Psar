import { useTranslation } from 'react-i18next'
import { Card, Money } from '@/components/ui'
import type { OrderItem } from '@/types/account'

/** The order lines exactly as the order stored them (snapshots). */
export function OrderItemsCard({ items }: { items: OrderItem[] }) {
  const { t } = useTranslation()
  return (
    <Card>
      <h2 className="font-semibold">{t('account.order.items')}</h2>
      <ul className="mt-3 divide-y divide-gray-100">
        {items.map((item, index) => (
          <li key={`${item.sku ?? item.productName}-${index}`} className="flex items-start justify-between gap-3 py-3">
            <div className="min-w-0">
              <p className="font-medium">{item.productName}</p>
              <p className="text-sm text-gray-500">
                {t('account.order.qtyTimesPrice', { qty: item.quantity })} <Money amount={item.unitPrice} />
              </p>
              {item.freeQuantity > 0 && <p className="text-sm text-emerald-700">{t('account.order.freeQty', { n: item.freeQuantity })}</p>}
              {Number(item.discountAmount) > 0 && (
                <p className="text-sm text-emerald-700">
                  {t('account.order.lineDiscount')} −<Money amount={item.discountAmount} />
                </p>
              )}
            </div>
            <Money amount={item.lineTotal} className="shrink-0 font-medium" />
          </li>
        ))}
      </ul>
    </Card>
  )
}
