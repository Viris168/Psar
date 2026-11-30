import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Money } from '@/components/ui'
import { localizedName } from '@/lib/localized'
import { formatUsd } from '@/lib/money'
import type { CheckoutQuote } from '@/types/shop'

function Row({ label, children, strong, testId }: { label: ReactNode; children: ReactNode; strong?: boolean; testId?: string }) {
  return (
    <div className={strong ? 'flex justify-between gap-4 text-lg font-semibold' : 'flex justify-between gap-4 text-sm'}>
      <dt>{label}</dt>
      <dd data-testid={testId}>{children}</dd>
    </div>
  )
}

const Discount = ({ amount }: { amount: number }) => (
  <span className="text-emerald-700">
    −<Money amount={amount} />
  </span>
)

/** The quote exactly as the backend priced it. Nothing here is computed in the browser. */
export function QuoteSummary({ quote }: { quote: CheckoutQuote }) {
  const { t, i18n } = useTranslation()
  const member = quote.member

  return (
    <div className="space-y-4">
      <ul className="divide-y divide-gray-100">
        {quote.lines.map((line) => (
          <li key={line.productPublicId} className="flex justify-between gap-3 py-2 text-sm">
            <div className="min-w-0">
              <Link to={`/products/${line.slug}`} className="font-medium hover:underline">
                {localizedName(line, i18n.language)}
              </Link>
              <p className="text-gray-500">
                {line.quantity} × <Money amount={line.unitPrice} />
                {line.freeQuantity > 0 && <span className="ml-1 text-emerald-700">{t('shop.checkout.freeItems', { count: line.freeQuantity })}</span>}
              </p>
              {line.discountAmount > 0 && (
                <p className="text-xs text-emerald-700">
                  {line.promotionName ?? t('shop.checkout.lineDiscount')} <Discount amount={line.discountAmount} />
                </p>
              )}
            </div>
            <Money amount={line.lineTotal} className="shrink-0 font-medium" />
          </li>
        ))}
      </ul>

      <dl className="space-y-2 border-t border-gray-200 pt-3">
        <Row label={t('shop.subtotal')} testId="quote-subtotal">
          <Money amount={quote.subtotal} />
        </Row>
        {quote.productDiscount > 0 && (
          <Row label={t('shop.checkout.productDiscount')} testId="quote-product-discount">
            <Discount amount={quote.productDiscount} />
          </Row>
        )}
        {quote.orderDiscount > 0 && (
          <Row label={t('shop.checkout.orderDiscount')} testId="quote-order-discount">
            <Discount amount={quote.orderDiscount} />
          </Row>
        )}
        {quote.rewardDiscount > 0 && (
          <Row label={t('shop.checkout.rewardDiscount')} testId="quote-reward-discount">
            <Discount amount={quote.rewardDiscount} />
          </Row>
        )}
        <Row label={quote.deliveryCompanyName ? t('shop.checkout.deliveryVia', { company: quote.deliveryCompanyName }) : t('shop.checkout.delivery')} testId="quote-delivery">
          <Money amount={quote.deliveryFee} />
        </Row>
        <div className="border-t border-gray-200 pt-2">
          <Row label={t('shop.checkout.total')} strong testId="quote-total">
            <Money amount={quote.total} />
          </Row>
        </div>
      </dl>

      {quote.promotions.length > 0 && (
        <div className="rounded-lg bg-emerald-50 px-3 py-2 text-sm text-emerald-900">
          <p className="font-medium">{t('shop.checkout.promotions')}</p>
          <ul className="mt-1 space-y-0.5">
            {quote.promotions.map((promotion) => (
              <li key={`${promotion.level}-${promotion.name}`} className="flex justify-between gap-2">
                <span>{promotion.name}</span>
                <Discount amount={promotion.discountAmount} />
              </li>
            ))}
          </ul>
        </div>
      )}

      {member?.freeDelivery && (
        <p className="rounded-lg bg-violet-50 px-3 py-2 text-sm text-violet-900" data-testid="member-saving">
          {member.saving != null && member.saving > 0 ? t('shop.checkout.memberSaved', { amount: formatUsd(member.saving) }) : t('shop.checkout.memberFree')}
        </p>
      )}
      {member && !member.member && quote.deliveryType === 'CITY' && (
        <p className="text-xs text-gray-500">
          {t('shop.checkout.memberPitch')}{' '}
          <Link to="/account/membership" className="text-emerald-700 hover:underline">
            {t('shop.checkout.memberLink')}
          </Link>
        </p>
      )}
    </div>
  )
}
