import { useTranslation } from 'react-i18next'
import { Card } from '@/components/ui'
import { useDateFormat } from '@/features/profile/format'
import type { OrderTimelineEntry } from '@/types/account'

/** Status history, oldest first (as the API returns it). */
export function OrderTimeline({ entries }: { entries: OrderTimelineEntry[] }) {
  const { t } = useTranslation()
  const { dateTime } = useDateFormat()
  return (
    <Card>
      <h2 className="font-semibold">{t('account.order.timeline')}</h2>
      {entries.length === 0 ? (
        <p className="mt-3 text-sm text-gray-500">{t('account.order.noTimeline')}</p>
      ) : (
        <ol className="mt-3 space-y-3 border-l-2 border-emerald-100 pl-4">
          {entries.map((entry, index) => (
            <li key={`${entry.status}-${entry.createdAt}-${index}`} className="relative">
              <span aria-hidden className="absolute -left-[1.45rem] top-1.5 h-2.5 w-2.5 rounded-full bg-emerald-600" />
              <p className="text-sm font-medium">{t(`status.order.${entry.status}`)}</p>
              <p className="text-xs text-gray-500">
                <time dateTime={entry.createdAt}>{dateTime(entry.createdAt)}</time>
              </p>
              {entry.note && <p className="mt-0.5 text-sm text-gray-700">{entry.note}</p>}
            </li>
          ))}
        </ol>
      )}
    </Card>
  )
}
