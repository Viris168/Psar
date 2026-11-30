import { useQuery } from '@tanstack/react-query'
import { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { fetchMyVouchers } from '@/api/loyalty'
import { queryKeys } from '@/api/queryKeys'
import { Listbox, type ListboxOption } from '@/components/ui'
import { rewardBenefit } from '@/features/loyalty/rewardBenefit'

const DAY_MS = 24 * 60 * 60 * 1000
/** The "don't use a voucher" option */
const NONE = ''

interface Props {
  /** The voucher code the quote uses now ('' = none) */
  applied: string
  onChange: (code: string) => void
  /** What the quote said about the applied voucher */
  status?: { applied: boolean; reason: string | null; detail?: string | null } | null
}

/**
 * A dropdown of the customer's AVAILABLE vouchers ("$2.00 off your order · 16 days left") plus "Don't use a voucher".
 * Starts on none: a voucher is used once, so the customer chooses to spend it.
 */
export function VoucherSelect({ applied, onChange, status }: Props) {
  const { t } = useTranslation()
  const labelId = useId()
  // Days left are counted from when checkout opened; enough for a whole-day label.
  const [now] = useState(Date.now)
  const vouchers = useQuery({ queryKey: queryKeys.voucherList('AVAILABLE', 0), queryFn: () => fetchMyVouchers('AVAILABLE', 0, 50) })
  const list = vouchers.data?.content ?? []

  const options: ListboxOption<string>[] = [
    ...list.map((voucher) => ({
      value: voucher.code,
      label: `${rewardBenefit(t, voucher)} · ${t('shop.checkout.daysLeft', { count: Math.max(1, Math.ceil((Date.parse(voucher.expiresAt) - now) / DAY_MS)) })}`,
    })),
    { value: NONE, label: t('shop.checkout.noVoucher') },
  ]
  // A code from the link (?voucherCode=) that isn't in the list still shows, so the quote's reason makes sense.
  if (applied && !list.some((voucher) => voucher.code === applied)) {
    options.unshift({ value: applied, label: applied })
  }

  return (
    <div className="space-y-1">
      <span id={labelId} className="block text-sm font-medium text-gray-800">
        {t('shop.checkout.voucher')}
      </span>
      {vouchers.isSuccess && options.length === 1 ? (
        <p className="flex h-10 items-center rounded-lg border border-gray-200 bg-gray-50 px-3 text-sm text-gray-500">
          {t('shop.checkout.noVouchers')}&nbsp;
          <Link to="/account/rewards" className="font-medium text-emerald-700 hover:underline">
            {t('shop.checkout.goToRewards')}
          </Link>
        </p>
      ) : (
        <Listbox variant="field" className="w-full" value={applied} options={options} onChange={onChange} aria-labelledby={labelId} />
      )}
      {applied && status && (
        <p aria-live="polite" className={status.applied ? 'text-sm text-emerald-700' : 'text-sm text-amber-700'}>
          {status.applied ? t('shop.checkout.codeApplied', { code: applied, detail: status.detail ?? '' }) : (status.reason ?? t('shop.checkout.codeNotApplied'))}
        </p>
      )}
    </div>
  )
}
