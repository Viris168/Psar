import { useTranslation } from 'react-i18next'
import { Card, StatusBadge } from '@/components/ui'
import { formatDateTime } from '@/features/admin/lib/format'
import type { AdminTimelineEntry } from '@/types/adminOrders'

/** Every status change, oldest first, with who made it (null = the system). */
export function OrderTimeline({ timeline }: { timeline: AdminTimelineEntry[] }) {
  const { t, i18n } = useTranslation()
  return (
    <Card>
      <h2 className="mb-3 font-semibold">{t('staff.detail.timeline')}</h2>
      <ol className="relative space-y-4 border-l border-gray-200 pl-4">
        {timeline.map((entry, index) => (
          <li key={`${entry.status}-${entry.createdAt}-${index}`} className="relative">
            <span aria-hidden className="absolute -left-[21px] top-1.5 h-2.5 w-2.5 rounded-full bg-emerald-600" />
            <div className="flex flex-wrap items-center gap-2">
              <StatusBadge kind="order" status={entry.status} />
              <time dateTime={entry.createdAt} className="text-xs text-gray-500">
                {formatDateTime(entry.createdAt, i18n.language)}
              </time>
            </div>
            <p className="mt-1 text-xs text-gray-500">{entry.changedBy ? entry.changedBy.fullName : t('staff.detail.system')}</p>
            {entry.note && <p className="mt-1 text-sm text-gray-700">{entry.note}</p>}
          </li>
        ))}
      </ol>
    </Card>
  )
}
