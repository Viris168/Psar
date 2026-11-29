import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { setTrackingNumber } from '@/api/adminOrders'
import { Button, Field, Input } from '@/components/ui'
import { ActionError } from '@/features/admin/components/ActionError'
import { useOrderAction } from '@/features/admin/lib/useOrderAction'
import { parseApiError } from '@/lib/apiError'
import type { AdminOrderDetail } from '@/types/adminOrders'

/** PROVINCE orders: the courier's tracking number (needed before "handed to courier"; can be corrected). */
export function TrackingAction({ order }: { order: AdminOrderDetail }) {
  const { t } = useTranslation()
  const current = order.delivery.trackingNo ?? ''
  const [value, setValue] = useState(current)
  const mutation = useOrderAction(order.publicId, (trackingNo: string) => setTrackingNumber(order.publicId, trackingNo), t('staff.actions.trackingSaved'))
  const fieldError = mutation.error ? parseApiError(mutation.error).fieldErrors.trackingNo : undefined

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (value.trim()) mutation.mutate(value.trim())
  }

  return (
    <form onSubmit={submit} className="space-y-2">
      <Field label={t('staff.actions.trackingNo')} error={fieldError} hint={order.delivery.deliveryCompanyName ?? undefined}>
        <Input value={value} maxLength={100} autoComplete="off" onChange={(event) => setValue(event.target.value)} />
      </Field>
      <Button type="submit" variant="secondary" className="w-full" disabled={!value.trim() || value.trim() === current} loading={mutation.isPending}>
        {t('staff.actions.saveTracking')}
      </Button>
      {!fieldError && <ActionError error={mutation.error} />}
    </form>
  )
}
