import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Badge, type BadgeTone, Card } from '@/components/ui'
import { CopyButton } from '@/features/loyalty/components/CopyButton'
import { rewardBenefit } from '@/features/loyalty/rewardBenefit'
import { useDateFormat } from '@/features/profile/format'
import type { Voucher, VoucherStatus } from '@/types/account'

const TONES: Record<VoucherStatus, BadgeTone> = { AVAILABLE: 'green', USED: 'blue', EXPIRED: 'gray' }

export function VoucherCard({ voucher }: { voucher: Voucher }) {
  const { t } = useTranslation()
  const { date } = useDateFormat()
  return (
    <Card className="flex flex-col gap-2">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <h2 className="font-semibold">{voucher.rewardName}</h2>
          <p className="text-sm text-emerald-800">{rewardBenefit(t, voucher)}</p>
        </div>
        <Badge tone={TONES[voucher.status]}>{t(`account.vouchers.status.${voucher.status}`)}</Badge>
      </div>
      <div className="flex items-center justify-between gap-2 rounded-lg border border-dashed border-gray-300 px-3 py-2">
        <code className="font-bold tracking-wider">{voucher.code}</code>
        {voucher.status === 'AVAILABLE' && <CopyButton text={voucher.code} />}
      </div>
      <p className="text-xs text-gray-500">
        {t('account.vouchers.redeemed', { date: date(voucher.redeemedAt), count: voucher.pointsUsed })}
        {' · '}
        {voucher.status === 'EXPIRED' ? t('account.vouchers.expiredOn', { date: date(voucher.expiresAt) }) : t('account.vouchers.expires', { date: date(voucher.expiresAt) })}
      </p>
      {voucher.usedOrderNumber && voucher.usedOrderPublicId && (
        <p className="text-sm">
          {t('account.vouchers.usedOn')}{' '}
          <Link to={`/account/orders/${voucher.usedOrderPublicId}`} className="font-medium text-emerald-700 hover:underline">
            {t('account.orders.number', { no: voucher.usedOrderNumber })}
          </Link>
        </p>
      )}
    </Card>
  )
}
