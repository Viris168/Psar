import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { changeOrderStatus } from '@/api/adminOrders'
import { Button, ConfirmDialog, Field, Textarea } from '@/components/ui'
import { ActionError } from '@/features/admin/components/ActionError'
import type { NextStatus } from '@/features/admin/lib/orderActions'
import { useOrderAction } from '@/features/admin/lib/useOrderAction'
import type { AdminOrderDetail } from '@/types/adminOrders'

/** "Move to <next status>" with an optional note; disabled with the reason while a driver / tracking no. is missing. */
export function StatusAction({ order, next }: { order: AdminOrderDetail; next: NextStatus }) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const [note, setNote] = useState('')
  const label = t('staff.actions.moveTo', { status: t(`status.order.${next.status}`) })
  const mutation = useOrderAction(order.publicId, (text: string) => changeOrderStatus(order.publicId, next.status, text.trim()), t('staff.actions.statusChanged'))

  const close = () => {
    setOpen(false)
    mutation.reset()
  }
  const confirm = () =>
    mutation.mutate(note, {
      onSuccess: () => {
        setOpen(false)
        setNote('')
      },
    })

  return (
    <div className="space-y-1">
      <Button className="w-full" disabled={next.blockedBy !== null} onClick={() => setOpen(true)}>
        {label}
      </Button>
      {next.blockedBy && <p className="text-xs text-amber-700">{t(`staff.actions.blocked.${next.blockedBy}`)}</p>}
      <ConfirmDialog open={open} title={label} confirmLabel={label} pending={mutation.isPending} onConfirm={confirm} onCancel={close}>
        <div className="space-y-3">
          <p>{t('staff.actions.moveConfirm', { orderNo: order.orderNo, status: t(`status.order.${next.status}`) })}</p>
          <Field label={t('staff.actions.note')} hint={t('staff.actions.noteHint')}>
            <Textarea value={note} maxLength={500} onChange={(event) => setNote(event.target.value)} />
          </Field>
          <ActionError error={mutation.error} />
        </div>
      </ConfirmDialog>
    </div>
  )
}
