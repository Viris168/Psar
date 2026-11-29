import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { fetchMyPoints, fetchRewards } from '@/api/loyalty'
import { queryKeys } from '@/api/queryKeys'
import { EmptyState, ErrorState, LoadingState, Pagination } from '@/components/ui'
import { RedeemDialog } from '@/features/loyalty/components/RedeemDialog'
import { RewardCard } from '@/features/loyalty/components/RewardCard'
import type { Reward } from '@/types/account'

export function RewardsPage() {
  const { t } = useTranslation()
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<Reward | null>(null)
  const points = useQuery({ queryKey: queryKeys.points, queryFn: fetchMyPoints })
  const rewards = useQuery({ queryKey: queryKeys.rewardList(page), queryFn: () => fetchRewards(page), placeholderData: keepPreviousData })

  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h1 className="text-2xl font-semibold">{t('account.rewards.title')}</h1>
        {points.data && (
          <p className="text-sm" aria-live="polite">
            {t('account.rewards.balance')} <strong data-testid="points-balance">{t('account.points.count', { count: points.data.balance })}</strong>
          </p>
        )}
      </div>

      {rewards.isPending && <LoadingState />}
      {rewards.isError && <ErrorState error={rewards.error} onRetry={() => void rewards.refetch()} />}
      {rewards.data && rewards.data.content.length === 0 && <EmptyState title={t('account.rewards.empty')} />}
      {rewards.data && rewards.data.content.length > 0 && (
        <>
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
            {rewards.data.content.map((reward) => (
              <RewardCard key={reward.publicId} reward={reward} onRedeem={setSelected} />
            ))}
          </div>
          <Pagination page={rewards.data.page} totalPages={rewards.data.totalPages} onChange={setPage} />
        </>
      )}

      {selected && <RedeemDialog key={selected.publicId} reward={selected} balance={points.data?.balance} onClose={() => setSelected(null)} />}
    </section>
  )
}
