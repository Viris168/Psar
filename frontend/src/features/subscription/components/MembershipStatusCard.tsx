import { useTranslation } from 'react-i18next'
import { Badge, Card } from '@/components/ui'
import { useDateFormat } from '@/features/profile/format'
import type { MySubscription } from '@/types/account'

export function MembershipStatusCard({ membership }: { membership: MySubscription }) {
  const { t } = useTranslation()
  const { date } = useDateFormat()
  return (
    <Card className={membership.member ? 'border-emerald-300 bg-emerald-50' : undefined}>
      <div className="flex flex-wrap items-center gap-2">
        <h2 className="font-semibold">{t('account.membership.status')}</h2>
        {membership.member ? <Badge tone="green">{t('account.membership.member')}</Badge> : <Badge>{t('account.membership.notMember')}</Badge>}
      </div>
      {membership.member ? (
        <>
          <p className="mt-2 text-sm">
            {t('account.membership.memberUntil', { plan: membership.planName ?? '', date: date(membership.memberUntil) })}
          </p>
          <ul className="mt-3 list-inside list-disc space-y-1 text-sm text-gray-700">
            {membership.freeCityDelivery && <li>{t('account.membership.benefits.delivery')}</li>}
            <li>{t('account.membership.benefits.points')}</li>
            <li>{t('account.membership.benefits.promotions')}</li>
          </ul>
        </>
      ) : (
        <p className="mt-2 text-sm text-gray-700">{t('account.membership.pitch')}</p>
      )}
    </Card>
  )
}
