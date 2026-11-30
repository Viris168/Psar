import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Badge, Button, Money } from '@/components/ui'
import { QuantityStepper } from '@/features/cart/components/QuantityStepper'
import { localizedName } from '@/lib/localized'
import type { CartItem } from '@/types/api'

interface Props {
  item: CartItem
  busy: boolean
  onQuantity: (quantity: number) => void
  onRemove: () => void
}

/** One cart line: image, name, unit price, quantity, line total — all as the API priced them. */
export function CartLine({ item, busy, onQuantity, onRemove }: Props) {
  const { t, i18n } = useTranslation()
  const name = localizedName(item, i18n.language)
  const problem = !item.available ? t('shop.cart.unavailable') : !item.inStock ? t('shop.cart.outOfStock') : null

  return (
    <li className="flex gap-3 py-4">
      <Link to={`/products/${item.slug}`} className="h-20 w-20 shrink-0 overflow-hidden rounded-lg bg-emerald-50">
        {item.imageUrl ? (
          <img src={item.imageUrl} alt={name} className="h-full w-full object-cover" />
        ) : (
          <span aria-hidden className="flex h-full items-center justify-center text-2xl font-bold text-emerald-200">
            {item.name.charAt(0)}
          </span>
        )}
      </Link>
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        <div className="flex items-start justify-between gap-2">
          <div className="min-w-0">
            <Link to={`/products/${item.slug}`} className="line-clamp-2 font-medium hover:underline">
              {name}
            </Link>
            <p className="text-sm text-gray-500">
              <Money amount={item.unitPrice} />
              {item.unit && ` / ${item.unit}`}
            </p>
          </div>
          <p className="shrink-0 font-semibold">
            <Money amount={item.lineTotal} />
          </p>
        </div>
        {problem && (
          <p className="flex items-center gap-2 text-sm text-amber-800">
            <Badge tone="yellow">{t('shop.cart.problem')}</Badge>
            {problem}
          </p>
        )}
        <div className="flex items-center justify-between gap-2">
          <QuantityStepper value={item.quantity} onChange={onQuantity} disabled={busy || !item.available} label={t('shop.quantityOf', { name })} />
          <Button variant="ghost" size="sm" onClick={onRemove} disabled={busy} aria-label={t('shop.cart.removeItem', { name })}>
            {t('shop.cart.remove')}
          </Button>
        </div>
      </div>
    </li>
  )
}
