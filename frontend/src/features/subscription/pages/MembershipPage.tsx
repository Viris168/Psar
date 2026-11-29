import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { buySubscription, fetchMySubscription, fetchPlans } from '@/api/subscriptions'
import { queryKeys } from '@/api/queryKeys'
import { ErrorState, LoadingState } from '@/components/ui'
import { MembershipStatusCard } from '@/features/subscription/components/MembershipStatusCard'
import { PendingPurchase } from '@/features/subscription/components/PendingPurchase'
import { PlanList } from '@/features/subscription/components/PlanList'
import { SubscriptionHistory } from '@/features/subscription/components/SubscriptionHistory'
import { apiErrorMessage, parseApiError } from '@/lib/apiError'
import type { MySubscription, SubscriptionPlan } from '@/types/account'

export function MembershipPage() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const membership = useQuery({ queryKey: queryKeys.mySubscription, queryFn: fetchMySubscription })
  const plans = useQuery({ queryKey: queryKeys.subscriptionPlans, queryFn: fetchPlans })

  const buy = useMutation({
    mutationFn: (plan: SubscriptionPlan) => buySubscription(plan.publicId),
    onSuccess: (subscription) => {
      queryClient.setQueryData(queryKeys.subscription(subscription.publicId), subscription)
      queryClient.setQueryData<MySubscription>(queryKeys.mySubscription, (old) => (old ? { ...old, pending: subscription } : old))
      void queryClient.invalidateQueries({ queryKey: queryKeys.subscriptions, refetchType: 'all' })
    },
    onError: (error) => {
      // 409 SUBSCRIPTION_PENDING: one is already waiting (another tab?) — show that one
      if (parseApiError(error).code === 'SUBSCRIPTION_PENDING') void queryClient.invalidateQueries({ queryKey: queryKeys.mySubscription })
    },
  })

  const pending = membership.data?.pending ?? null

  return (
    <section className="space-y-4">
      <h1 className="text-2xl font-semibold">{t('account.membership.title')}</h1>

      {membership.isPending && <LoadingState />}
      {membership.isError && <ErrorState error={membership.error} onRetry={() => void membership.refetch()} />}
      {membership.data && <MembershipStatusCard membership={membership.data} />}
      {pending && <PendingPurchase key={pending.publicId} pending={pending} />}

      {buy.isError && (
        <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
          {apiErrorMessage(buy.error, t('common.errorGeneric'))}
        </p>
      )}

      {plans.isPending && <LoadingState />}
      {plans.isError && <ErrorState error={plans.error} onRetry={() => void plans.refetch()} />}
      {plans.data && membership.data && (
        <PlanList
          plans={plans.data}
          blocked={pending !== null}
          member={membership.data.member}
          buyingPlanId={buy.isPending ? (buy.variables?.publicId ?? null) : null}
          onBuy={(plan) => {
            buy.reset()
            buy.mutate(plan)
          }}
        />
      )}

      <SubscriptionHistory />
    </section>
  )
}
