import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { fetchSubscriptions } from '@/api/subscriptions'
import { queryKeys } from '@/api/queryKeys'
import { Card, EmptyState, ErrorState, LoadingState, Money, Pagination, StatusBadge } from '@/components/ui'
import { useDateFormat } from '@/features/profile/format'

export function SubscriptionHistory() {
  const { t } = useTranslation()
  const { date, dateTime } = useDateFormat()
  const [page, setPage] = useState(0)
  const history = useQuery({ queryKey: queryKeys.subscriptionList(page), queryFn: () => fetchSubscriptions(page), placeholderData: keepPreviousData })

  return (
    <Card>
      <h2 className="font-semibold">{t('account.membership.history')}</h2>
      <div className="mt-3">
        {history.isPending && <LoadingState />}
        {history.isError && <ErrorState error={history.error} onRetry={() => void history.refetch()} />}
        {history.data && history.data.content.length === 0 && <EmptyState title={t('account.membership.emptyHistory')} />}
        {history.data && history.data.content.length > 0 && (
          <>
            <ul className="divide-y divide-gray-100">
              {history.data.content.map((item) => (
                <li key={item.publicId} className="flex flex-col gap-1 py-3 sm:flex-row sm:items-center sm:justify-between">
                  <div>
                    <p className="font-medium">
                      {item.planName} · <Money amount={item.pricePaid} />
                    </p>
                    <p className="text-xs text-gray-500">
                      {item.startDate && item.endDate
                        ? t('account.membership.period', { start: date(item.startDate), end: date(item.endDate) })
                        : t('account.membership.boughtAt', { date: dateTime(item.createdAt) })}
                    </p>
                  </div>
                  <StatusBadge kind="subscription" status={item.status} />
                </li>
              ))}
            </ul>
            <Pagination page={history.data.page} totalPages={history.data.totalPages} onChange={setPage} />
          </>
        )}
      </div>
    </Card>
  )
}
