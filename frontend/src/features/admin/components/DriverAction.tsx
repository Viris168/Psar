import { useQuery } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { assignDriver } from '@/api/adminOrders'
import { fetchDrivers } from '@/api/drivers'
import { queryKeys } from '@/api/queryKeys'
import { Button, Field, Select } from '@/components/ui'
import { ActionError } from '@/features/admin/components/ActionError'
import { useOrderAction } from '@/features/admin/lib/useOrderAction'
import { apiErrorMessage } from '@/lib/apiError'
import type { AdminOrderDetail } from '@/types/adminOrders'

/** CITY orders: pick a driver (with how many orders they have out now) or change the one assigned. */
export function DriverAction({ order }: { order: AdminOrderDetail }) {
  const { t } = useTranslation()
  const drivers = useQuery({ queryKey: queryKeys.drivers, queryFn: fetchDrivers })
  const [driver, setDriver] = useState(order.assignedDriver?.publicId ?? '')
  const mutation = useOrderAction(order.publicId, (id: string) => assignDriver(order.publicId, id), t('staff.actions.driverAssigned'))

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (driver) mutation.mutate(driver)
  }
  const unchanged = driver === (order.assignedDriver?.publicId ?? '')

  return (
    <form onSubmit={submit} className="space-y-2">
      <Field
        label={order.assignedDriver ? t('staff.actions.changeDriver') : t('staff.actions.assignDriver')}
        error={drivers.isError ? apiErrorMessage(drivers.error, t('common.errorGeneric')) : undefined}
        hint={drivers.data?.length === 0 ? t('staff.actions.noDrivers') : undefined}
      >
        <Select value={driver} disabled={!drivers.data} onChange={(event) => setDriver(event.target.value)}>
          <option value="">{drivers.isPending ? t('common.loading') : t('staff.actions.pickDriver')}</option>
          {drivers.data?.map((item) => (
            <option key={item.publicId} value={item.publicId}>
              {t('staff.actions.driverOption', { name: item.fullName, phone: item.phone ?? '—', count: item.ordersOutForDelivery })}
            </option>
          ))}
        </Select>
      </Field>
      <Button type="submit" variant="secondary" className="w-full" disabled={!driver || unchanged} loading={mutation.isPending}>
        {t('staff.actions.saveDriver')}
      </Button>
      <ActionError error={mutation.error} />
    </form>
  )
}
