import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { fetchMyPoints } from '@/api/loyalty'
import { queryKeys } from '@/api/queryKeys'
import { ErrorState, LoadingState } from '@/components/ui'
import { PointHistory } from '@/features/loyalty/components/PointHistory'
import { PointsSummary } from '@/features/loyalty/components/PointsSummary'

export function PointsPage() {
  const { t } = useTranslation()
  const points = useQuery({ queryKey: queryKeys.points, queryFn: fetchMyPoints })
  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-2xl font-semibold">{t('account.points.title')}</h1>
        <Link to="/account/rewards" className="text-sm font-medium text-emerald-700 hover:underline">
          {t('account.points.seeRewards')} →
        </Link>
      </div>
      {points.isPending && <LoadingState />}
      {points.isError && <ErrorState error={points.error} onRetry={() => void points.refetch()} />}
      {points.data && <PointsSummary points={points.data} />}
      <PointHistory />
    </section>
  )
}
