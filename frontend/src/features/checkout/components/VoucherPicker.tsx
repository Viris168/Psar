import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { fetchMyVouchers } from '@/api/loyalty'
import { queryKeys } from '@/api/queryKeys'
import { Dialog, ErrorState, LoadingState } from '@/components/ui'
import { rewardBenefit } from '@/features/loyalty/rewardBenefit'
import { useDateFormat } from '@/features/profile/format'

interface Props {
  open: boolean
  onClose: () => void
  onPick: (code: string) => void
}

/** The customer's AVAILABLE vouchers; picking one applies its code. */
export function VoucherPicker({ open, onClose, onPick }: Props) {
  const { t } = useTranslation()
  const { date } = useDateFormat()
  const vouchers = useQuery({
    queryKey: queryKeys.voucherList('AVAILABLE', 0),
    queryFn: () => fetchMyVouchers('AVAILABLE', 0, 50),
    enabled: open,
  })
  const list = vouchers.data?.content ?? []

  return (
    <Dialog open={open} title={t('shop.checkout.pickVoucher')} onClose={onClose}>
      {vouchers.isPending && <LoadingState />}
      {vouchers.isError && <ErrorState error={vouchers.error} onRetry={() => void vouchers.refetch()} />}
      {vouchers.data && list.length === 0 && <p>{t('shop.checkout.noVouchers')}</p>}
      {list.length > 0 && (
        <ul className="max-h-80 space-y-2 overflow-y-auto">
          {list.map((voucher) => (
            <li key={voucher.publicId}>
              <button
                type="button"
                onClick={() => onPick(voucher.code)}
                className="flex w-full items-center justify-between gap-3 rounded-lg border border-gray-200 px-3 py-2.5 text-left transition hover:border-emerald-600 hover:bg-emerald-50 focus-visible:outline-2 focus-visible:outline-emerald-600"
              >
                <span className="min-w-0">
                  <span className="block font-semibold text-gray-900">{voucher.rewardName}</span>
                  <span className="block text-emerald-800">{rewardBenefit(t, voucher)}</span>
                  <span className="block text-xs text-gray-500">
                    <code className="font-bold tracking-wider">{voucher.code}</code>
                    {' · '}
                    {t('account.vouchers.expires', { date: date(voucher.expiresAt) })}
                  </span>
                </span>
                <span className="shrink-0 text-sm font-semibold text-emerald-700">{t('shop.checkout.useVoucher')}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </Dialog>
  )
}
