import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Button, ConfirmDialog, Field, Textarea } from '@/components/ui'
import { ActionError } from '@/features/admin/components/ActionError'
import { useOrderAction } from '@/features/admin/lib/useOrderAction'
import { parseApiError } from '@/lib/apiError'
import type { AdminOrderDetail } from '@/types/adminOrders'

interface Props {
  order: AdminOrderDetail
  /** i18n keys: staff.actions.{kind}, {kind}Title, {kind}Confirm, {kind}Done */
  kind: 'cancel' | 'refund'
  /** Show the "put the stock back" checkbox (refund of a delivered order) */
  asksRestock?: boolean
  run: (variables: { reason: string; restock: boolean }) => Promise<AdminOrderDetail>
}

/** Cancel / refund: a danger button → confirm dialog with a required reason (shown to the customer). */
export function ReasonAction({ order, kind, asksRestock = false, run }: Props) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const [reason, setReason] = useState('')
  const [restock, setRestock] = useState(false)
  const mutation = useOrderAction(order.publicId, run, t(`staff.actions.${kind}Done`))
  const fieldError = mutation.error ? parseApiError(mutation.error).fieldErrors.reason : undefined

  const close = () => {
    setOpen(false)
    mutation.reset()
  }
  const confirm = () =>
    mutation.mutate(
      { reason: reason.trim(), restock: asksRestock && restock },
      {
        onSuccess: () => {
          setOpen(false)
          setReason('')
        },
      },
    )

  return (
    <>
      <Button variant="danger" className="w-full" onClick={() => setOpen(true)}>
        {t(`staff.actions.${kind}`)}
      </Button>
      <ConfirmDialog
        open={open}
        title={t(`staff.actions.${kind}Title`, { orderNo: order.orderNo })}
        confirmLabel={t(`staff.actions.${kind}`)}
        tone="danger"
        pending={mutation.isPending}
        confirmDisabled={!reason.trim()}
        onConfirm={confirm}
        onCancel={close}
      >
        <div className="space-y-3">
          <p>{t(`staff.actions.${kind}Confirm`)}</p>
          <Field label={t('staff.actions.reason')} hint={t('staff.actions.reasonHint')} error={fieldError}>
            <Textarea value={reason} maxLength={300} required onChange={(event) => setReason(event.target.value)} />
          </Field>
          {asksRestock && (
            <label className="flex items-start gap-2">
              <input type="checkbox" className="mt-1 h-4 w-4 accent-emerald-700" checked={restock} onChange={(event) => setRestock(event.target.checked)} />
              <span>
                {t('staff.actions.restock')}
                <span className="block text-xs text-gray-500">{t('staff.actions.restockHint')}</span>
              </span>
            </label>
          )}
          {!fieldError && <ActionError error={mutation.error} />}
        </div>
      </ConfirmDialog>
    </>
  )
}
