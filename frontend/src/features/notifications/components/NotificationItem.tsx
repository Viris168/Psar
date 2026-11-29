import { useTranslation } from 'react-i18next'
import { Button, cn } from '@/components/ui'
import { notificationTarget } from '@/features/notifications/notificationLink'
import { useDateFormat } from '@/features/profile/format'
import type { AppNotification } from '@/types/account'

interface Props {
  notification: AppNotification
  /** Marks it read (and opens the link, if any) */
  onOpen: (notification: AppNotification, target: string | null) => void
  onMarkRead: (notification: AppNotification) => void
  marking: boolean
}

export function NotificationItem({ notification, onOpen, onMarkRead, marking }: Props) {
  const { t } = useTranslation()
  const { dateTime } = useDateFormat()
  const target = notificationTarget(notification.link)
  return (
    <li className={cn('flex flex-col gap-2 rounded-xl border p-4 sm:flex-row sm:items-start sm:justify-between', notification.read ? 'border-gray-200 bg-white' : 'border-emerald-200 bg-emerald-50/50')}>
      <div className="min-w-0">
        <p className="flex items-center gap-2 font-medium">
          {!notification.read && <span aria-hidden className="h-2 w-2 shrink-0 rounded-full bg-emerald-600" />}
          <span>{notification.title}</span>
          {!notification.read && <span className="sr-only">({t('account.notifications.unread')})</span>}
        </p>
        <p className="mt-0.5 text-sm text-gray-700">{notification.message}</p>
        <p className="mt-1 text-xs text-gray-500">
          <time dateTime={notification.createdAt}>{dateTime(notification.createdAt)}</time>
        </p>
      </div>
      <div className="flex shrink-0 gap-2">
        {target && (
          <Button size="sm" onClick={() => onOpen(notification, target)}>
            {t('account.notifications.open')}
          </Button>
        )}
        {!notification.read && (
          <Button size="sm" variant="secondary" loading={marking} onClick={() => onMarkRead(notification)}>
            {t('account.notifications.markRead')}
          </Button>
        )}
      </div>
    </li>
  )
}
