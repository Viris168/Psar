import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { fetchPointTransactions } from '@/api/loyalty'
import { queryKeys } from '@/api/queryKeys'
import { Badge, type BadgeTone, Card, EmptyState, ErrorState, LoadingState, Pagination, cn } from '@/components/ui'
import { useDateFormat } from '@/features/profile/format'
import type { PointTransactionType } from '@/types/account'

const TONES: Record<PointTransactionType, BadgeTone> = { EARN: 'green', REDEEM: 'blue', EXPIRE: 'gray', REFUND: 'red', ADJUST: 'purple' }

export function PointHistory() {
  const { t } = useTranslation()
  const { dateTime } = useDateFormat()
  const [page, setPage] = useState(0)
  const history = useQuery({ queryKey: queryKeys.pointTransactions(page), queryFn: () => fetchPointTransactions(page), placeholderData: keepPreviousData })

  return (
    <Card>
      <h2 className="font-semibold">{t('account.points.history')}</h2>
      <div className="mt-3">
        {history.isPending && <LoadingState />}
        {history.isError && <ErrorState error={history.error} onRetry={() => void history.refetch()} />}
        {history.data && history.data.content.length === 0 && <EmptyState title={t('account.points.emptyHistory')} description={t('account.points.howToEarn')} />}
        {history.data && history.data.content.length > 0 && (
          <>
            <ul className="divide-y divide-gray-100">
              {history.data.content.map((entry, index) => (
                <li key={`${entry.createdAt}-${index}`} className="flex items-start justify-between gap-3 py-3">
                  <div className="min-w-0 space-y-0.5">
                    <Badge tone={TONES[entry.type]}>{t(`account.points.types.${entry.type}`)}</Badge>
                    <p className="text-sm">
                      {entry.orderNo && entry.orderPublicId && (
                        <Link to={`/account/orders/${entry.orderPublicId}`} className="text-emerald-700 hover:underline">
                          {t('account.orders.number', { no: entry.orderNo })}
                        </Link>
                      )}
                      {entry.rewardName && <span>{entry.rewardName}</span>}
                      {entry.note && <span className="block text-gray-600">{entry.note}</span>}
                    </p>
                    <p className="text-xs text-gray-500">{dateTime(entry.createdAt)}</p>
                  </div>
                  <span className={cn('shrink-0 font-semibold', entry.points > 0 ? 'text-emerald-700' : entry.points < 0 ? 'text-red-700' : 'text-gray-500')}>
                    {entry.points > 0 ? `+${entry.points}` : entry.points}
                  </span>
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
