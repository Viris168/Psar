import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { cancelMyOrder } from '@/api/orders'
import { queryKeys } from '@/api/queryKeys'
import { ConfirmDialog, Field, Textarea, useToast } from '@/components/ui'
import { apiErrorMessage } from '@/lib/apiError'

const REASON_MAX = 300

/** Confirm + optional reason. On success the order, my order lists, points and vouchers are refreshed. */
export function CancelOrderDialog({ orderPublicId, open, onClose }: { orderPublicId: string; open: boolean; onClose: () => void }) {
  const { t } = useTranslation()
  const toast = useToast()
  const queryClient = useQueryClient()
  const [reason, setReason] = useState('')

  const cancel = useMutation({
    mutationFn: () => cancelMyOrder(orderPublicId, reason),
    onSuccess: (order) => {
      queryClient.setQueryData(queryKeys.myOrder(orderPublicId), order)
      void queryClient.invalidateQueries({ queryKey: queryKeys.myOrder(orderPublicId) })
      void queryClient.invalidateQueries({ queryKey: queryKeys.myOrders })
      void queryClient.invalidateQueries({ queryKey: queryKeys.vouchers })
      void queryClient.invalidateQueries({ queryKey: queryKeys.notifications })
      toast.success(t('account.order.cancelled'))
      setReason('')
      onClose()
    },
  })

  return (
    <ConfirmDialog
      open={open}
      title={t('account.order.cancelTitle')}
      confirmLabel={t('account.order.cancelConfirm')}
      tone="danger"
      pending={cancel.isPending}
      onConfirm={() => cancel.mutate()}
      onCancel={() => {
        cancel.reset()
        onClose()
      }}
    >
      <p>{t('account.order.cancelText')}</p>
      <Field label={t('account.order.cancelReason')} hint={t('account.order.cancelReasonHint')} className="mt-3">
        <Textarea maxLength={REASON_MAX} value={reason} onChange={(event) => setReason(event.target.value)} />
      </Field>
      {cancel.isError && (
        <p role="alert" className="mt-3 rounded-lg bg-red-50 px-3 py-2 text-red-700">
          {apiErrorMessage(cancel.error, t('common.errorGeneric'))}
        </p>
      )}
    </ConfirmDialog>
  )
}
