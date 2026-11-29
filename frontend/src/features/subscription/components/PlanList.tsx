import { useTranslation } from 'react-i18next'
import { Button, Card, Money } from '@/components/ui'
import type { SubscriptionPlan } from '@/types/account'

interface Props {
  plans: SubscriptionPlan[]
  /** A purchase is already waiting for payment: no second one */
  blocked: boolean
  member: boolean
  buyingPlanId: string | null
  onBuy: (plan: SubscriptionPlan) => void
}

export function PlanList({ plans, blocked, member, buyingPlanId, onBuy }: Props) {
  const { t } = useTranslation()
  return (
    <div className="space-y-3">
      <h2 className="text-lg font-semibold">{t('account.membership.plans')}</h2>
      {blocked && <p className="text-sm text-amber-700">{t('account.membership.blocked')}</p>}
      {member && !blocked && <p className="text-sm text-gray-600">{t('account.membership.extendHint')}</p>}
      <div className="grid gap-4 sm:grid-cols-2">
        {plans.map((plan) => (
          <Card key={plan.publicId} className="flex flex-col gap-3">
            <div className="flex-1">
              <h3 className="text-lg font-semibold">{plan.name}</h3>
              <p className="mt-1">
                <Money amount={plan.price} className="text-2xl font-bold" />{' '}
                <span className="text-sm text-gray-500">{t('account.membership.forMonths', { count: plan.durationMonths })}</span>
              </p>
              {plan.durationMonths > 1 && (
                <p className="text-sm text-emerald-700">
                  <Money amount={plan.pricePerMonth} /> {t('account.membership.perMonth')}
                </p>
              )}
              {plan.description && <p className="mt-2 text-sm text-gray-600">{plan.description}</p>}
            </div>
            <Button onClick={() => onBuy(plan)} disabled={blocked || (buyingPlanId !== null && buyingPlanId !== plan.publicId)} loading={buyingPlanId === plan.publicId}>
              {member ? t('account.membership.extend', { plan: plan.name }) : t('account.membership.buy', { plan: plan.name })}
            </Button>
          </Card>
        ))}
      </div>
    </div>
  )
}
