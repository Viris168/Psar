import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { fetchNotifications, markAllNotificationsRead, markNotificationRead } from '@/api/notifications'
import { queryKeys } from '@/api/queryKeys'
import { Button, EmptyState, ErrorState, LoadingState, Pagination, cn, useToast } from '@/components/ui'
import { NotificationItem } from '@/features/notifications/components/NotificationItem'
import { apiErrorMessage } from '@/lib/apiError'
import type { AppNotification } from '@/types/account'

export function NotificationsPage() {
  const { t } = useTranslation()
  const toast = useToast()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [unreadOnly, setUnreadOnly] = useState(false)
  const [page, setPage] = useState(0)
  const query = { unread: unreadOnly, page }
  const list = useQuery({ queryKey: queryKeys.notificationList(query), queryFn: () => fetchNotifications(query), placeholderData: keepPreviousData })

  // queryKeys.notifications is the prefix of the lists and of the header's unread count.
  const refresh = () => queryClient.invalidateQueries({ queryKey: queryKeys.notifications })

  const markOne = useMutation({
    mutationFn: (notification: AppNotification) => markNotificationRead(notification.publicId),
    onSuccess: () => void refresh(),
    onError: (error) => toast.error(apiErrorMessage(error, t('common.errorGeneric'))),
  })

  const markAll = useMutation({
    mutationFn: markAllNotificationsRead,
    onSuccess: (updated) => {
      void refresh()
      toast.success(t('account.notifications.allMarked', { count: updated }))
    },
    onError: (error) => toast.error(apiErrorMessage(error, t('common.errorGeneric'))),
  })

  const open = (notification: AppNotification, target: string | null) => {
    if (!notification.read) markOne.mutate(notification)
    if (target) navigate(target)
  }

  const tab = (value: boolean, label: string) => (
    <button
      type="button"
      role="tab"
      aria-selected={unreadOnly === value}
      onClick={() => {
        setUnreadOnly(value)
        setPage(0)
      }}
      className={cn(
        'rounded-lg px-3 py-1.5 text-sm focus-visible:outline-2 focus-visible:outline-emerald-600',
        unreadOnly === value ? 'bg-emerald-700 text-white' : 'bg-white text-gray-700 hover:bg-gray-100',
      )}
    >
      {label}
    </button>
  )

  return (
    <section className="space-y-4">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <h1 className="text-2xl font-semibold">{t('account.notifications.title')}</h1>
        <Button variant="secondary" size="sm" loading={markAll.isPending} onClick={() => markAll.mutate()}>
          {t('account.notifications.markAll')}
        </Button>
      </div>
      <div role="tablist" aria-label={t('account.notifications.filter')} className="flex gap-2">
        {tab(false, t('account.notifications.all'))}
        {tab(true, t('account.notifications.unreadTab'))}
      </div>

      {list.isPending && <LoadingState />}
      {list.isError && <ErrorState error={list.error} onRetry={() => void list.refetch()} />}
      {list.data && list.data.content.length === 0 && (
        <EmptyState title={unreadOnly ? t('account.notifications.emptyUnread') : t('account.notifications.empty')} />
      )}
      {list.data && list.data.content.length > 0 && (
        <>
          <ul className="space-y-2">
            {list.data.content.map((notification) => (
              <NotificationItem
                key={notification.publicId}
                notification={notification}
                onOpen={open}
                onMarkRead={(item) => markOne.mutate(item)}
                marking={markOne.isPending && markOne.variables?.publicId === notification.publicId}
              />
            ))}
          </ul>
          <Pagination page={list.data.page} totalPages={list.data.totalPages} onChange={setPage} />
        </>
      )}
    </section>
  )
}
