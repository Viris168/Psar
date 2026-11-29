import { useQuery } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { fetchMyPoints } from '@/api/loyalty'
import { fetchMyOrders } from '@/api/orders'
import { queryKeys } from '@/api/queryKeys'
import { fetchMySubscription } from '@/api/subscriptions'
import { Badge, Card, ErrorState, Spinner } from '@/components/ui'
import { OrderListCard } from '@/features/orders/components/OrderListCard'
import { useDateFormat } from '@/features/profile/format'
import { useAuthState } from '@/lib/auth'

const link = 'text-sm font-medium text-emerald-700 hover:underline'

function Tile({ title, to, linkLabel, children }: { title: string; to: string; linkLabel: string; children: ReactNode }) {
  return (
    <Card className="flex flex-col gap-2">
      <h2 className="text-sm text-gray-500">{title}</h2>
      <div className="flex-1">{children}</div>
      <Link to={to} className={link}>
        {linkLabel} →
      </Link>
    </Card>
  )
}

/** /account: name, points, membership and the latest order. */
export function AccountHomePage() {
  const { t, i18n } = useTranslation()
  const { date } = useDateFormat()
  const { user } = useAuthState()
  const points = useQuery({ queryKey: queryKeys.points, queryFn: fetchMyPoints })
  const membership = useQuery({ queryKey: queryKeys.mySubscription, queryFn: fetchMySubscription })
  const latestQuery = { page: 0, size: 1 }
  const latest = useQuery({ queryKey: queryKeys.myOrderList(latestQuery), queryFn: () => fetchMyOrders(latestQuery) })

  const name = user ? (i18n.language === 'km' && user.fullNameKh ? user.fullNameKh : user.fullName) : ''

  return (
    <section className="space-y-4">
      <h1 className="text-2xl font-semibold">{t('account.home.hello', { name })}</h1>

      <div className="grid gap-4 sm:grid-cols-2">
        <Tile title={t('account.points.balance')} to="/account/points" linkLabel={t('account.home.seePoints')}>
          {points.isPending && <Spinner />}
          {points.isError && <ErrorState error={points.error} onRetry={() => void points.refetch()} />}
          {points.data && (
            <>
              <p className="text-3xl font-bold text-emerald-700">{t('account.points.count', { count: points.data.balance })}</p>
              {points.data.expiringSoon > 0 && (
                <p className="text-sm text-amber-700">{t('account.home.expiring', { count: points.data.expiringSoon, date: date(points.data.nextExpiryAt) })}</p>
              )}
            </>
          )}
        </Tile>

        <Tile title={t('account.membership.title')} to="/account/membership" linkLabel={t('account.home.seeMembership')}>
          {membership.isPending && <Spinner />}
          {membership.isError && <ErrorState error={membership.error} onRetry={() => void membership.refetch()} />}
          {membership.data && (
            <div className="space-y-1">
              {membership.data.member ? (
                <>
                  <Badge tone="green">{t('account.membership.member')}</Badge>
                  <p className="text-sm">{t('account.membership.memberUntil', { plan: membership.data.planName ?? '', date: date(membership.data.memberUntil) })}</p>
                </>
              ) : (
                <>
                  <Badge>{t('account.membership.notMember')}</Badge>
                  <p className="text-sm text-gray-600">{t('account.membership.pitch')}</p>
                </>
              )}
              {membership.data.pending && <p className="text-sm text-amber-700">{t('account.home.pendingPurchase')}</p>}
            </div>
          )}
        </Tile>
      </div>

      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-semibold">{t('account.home.latestOrder')}</h2>
          <Link to="/account/orders" className={link}>
            {t('account.home.allOrders')} →
          </Link>
        </div>
        {latest.isPending && <Spinner />}
        {latest.isError && <ErrorState error={latest.error} onRetry={() => void latest.refetch()} />}
        {latest.data && latest.data.content.length === 0 && <p className="text-sm text-gray-600">{t('account.orders.empty')}</p>}
        {latest.data?.content[0] && <OrderListCard order={latest.data.content[0]} />}
      </div>
    </section>
  )
}
