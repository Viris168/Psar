import { useTranslation } from 'react-i18next'
import { Card } from '@/components/ui'
import { useDateFormat } from '@/features/profile/format'
import type { MyPoints } from '@/types/account'

export function PointsSummary({ points }: { points: MyPoints }) {
  const { t } = useTranslation()
  const { date } = useDateFormat()
  return (
    <Card className="grid gap-4 sm:grid-cols-2">
      <div>
        <p className="text-sm text-gray-500">{t('account.points.balance')}</p>
        <p className="text-3xl font-bold text-emerald-700">{t('account.points.count', { count: points.balance })}</p>
      </div>
      <div>
        <p className="text-sm text-gray-500">{t('account.points.expiringSoon')}</p>
        {points.expiringSoon > 0 ? (
          <>
            <p className="text-xl font-semibold text-amber-700">{t('account.points.count', { count: points.expiringSoon })}</p>
            <ul className="mt-1 text-sm text-gray-600">
              {points.expiring.map((lot) => (
                <li key={lot.expiresAt}>{t('account.points.expiresOn', { count: lot.points, date: date(lot.expiresAt) })}</li>
              ))}
            </ul>
          </>
        ) : (
          <p className="text-sm text-gray-600">{t('account.points.nothingExpiring')}</p>
        )}
      </div>
    </Card>
  )
}
