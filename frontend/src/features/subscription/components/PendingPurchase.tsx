import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { cancelSubscription, fetchSubscription } from '@/api/subscriptions'
import { queryKeys } from '@/api/queryKeys'
import { Button, Card, ConfirmDialog, Money, useToast } from '@/components/ui'
import { KhqrPaymentPanel } from '@/components/payment/KhqrPaymentPanel'
import { apiErrorMessage } from '@/lib/apiError'
import type { Subscription } from '@/types/account'

/**
 * My unpaid purchase: its KHQR, polled until the subscription is ACTIVE (or closed), and "cancel" while unpaid.
 * Starts from the copy in GET /subscriptions/me, then follows GET /subscriptions/{id}.
 */
export function PendingPurchase({ pending }: { pending: Subscription }) {
  const { t } = useTranslation()
  const toast = useToast()
  const queryClient = useQueryClient()
  const [confirming, setConfirming] = useState(false)

  const subscription = useQuery({
    queryKey: queryKeys.subscription(pending.publicId),
    queryFn: () => fetchSubscription(pending.publicId),
    initialData: pending,
    // paid but not yet active: keep asking until the period is activated
    refetchInterval: (query) => (query.state.data?.payment?.status === 'SUCCESS' && query.state.data.status === 'PENDING' ? 2000 : false),
  })
  const current = subscription.data
  const status = current.status

  // Paid and activated (or closed by the backend): reload my membership; this card then goes away.
  const handled = useRef(false)
  useEffect(() => {
    if (status === 'PENDING' || handled.current) return
    handled.current = true
    if (status === 'ACTIVE') toast.success(t('account.membership.activated'))
    void queryClient.invalidateQueries({ queryKey: queryKeys.subscriptions })
    void queryClient.invalidateQueries({ queryKey: queryKeys.notifications })
  }, [status, queryClient, toast, t])

  const cancel = useMutation({
    mutationFn: () => cancelSubscription(pending.publicId),
    onSuccess: () => {
      setConfirming(false)
      toast.success(t('account.membership.purchaseCancelled'))
      void queryClient.invalidateQueries({ queryKey: queryKeys.subscriptions })
    },
  })

  return (
    <Card className="space-y-4 border-amber-300">
      <div>
        <h2 className="font-semibold">{t('account.membership.pendingTitle')}</h2>
        <p className="mt-1 text-sm text-gray-700">
          {t('account.membership.pendingText', { plan: current.planName })} <Money amount={current.pricePaid} className="font-semibold" />
        </p>
      </div>
      {current.payment ? (
        <KhqrPaymentPanel payment={current.payment} refetch={() => subscription.refetch()} onPaid={() => void subscription.refetch()} />
      ) : (
        <p className="text-sm text-gray-600">{t('account.membership.noPayment')}</p>
      )}
      {status === 'PENDING' && current.payment?.status !== 'SUCCESS' && (
        <div className="text-center">
          <Button variant="ghost" onClick={() => setConfirming(true)}>
            {t('account.membership.cancelPurchase')}
          </Button>
        </div>
      )}
      <ConfirmDialog
        open={confirming}
        title={t('account.membership.cancelTitle')}
        confirmLabel={t('account.membership.cancelConfirm')}
        tone="danger"
        pending={cancel.isPending}
        onConfirm={() => cancel.mutate()}
        onCancel={() => {
          cancel.reset()
          setConfirming(false)
        }}
      >
        <p>{t('account.membership.cancelText')}</p>
        {cancel.isError && (
          <p role="alert" className="mt-3 rounded-lg bg-red-50 px-3 py-2 text-red-700">
            {apiErrorMessage(cancel.error, t('common.errorGeneric'))}
          </p>
        )}
      </ConfirmDialog>
    </Card>
  )
}
