import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Button, Field, Input, Select } from '@/components/ui'
import { DELIVERY_TYPES, ORDER_STATUSES, PAYMENT_METHODS, type OrderFilterValues } from '@/features/admin/lib/filters'

interface Props {
  values: OrderFilterValues
  onChange: (values: OrderFilterValues) => void
}

/** Selects and dates apply at once; the search applies on submit (Enter or the button). */
export function OrderFilters({ values, onChange }: Props) {
  const { t } = useTranslation()
  const [q, setQ] = useState(values.q)
  const set = (patch: Partial<OrderFilterValues>) => onChange({ ...values, ...patch })
  const submit = (event: FormEvent) => {
    event.preventDefault()
    set({ q: q.trim() })
  }
  const clear = () => {
    setQ('')
    onChange({ status: '', type: '', payment: '', from: '', to: '', q: '' })
  }
  const active = Object.values(values).some(Boolean)

  return (
    <form role="search" onSubmit={submit} className="grid grid-cols-2 gap-3 rounded-xl border border-gray-200 bg-white p-4 md:grid-cols-3 lg:grid-cols-6 lg:items-end">
      <Field label={t('staff.filters.search')} className="col-span-2 md:col-span-3 lg:col-span-2">
        <Input type="search" value={q} onChange={(event) => setQ(event.target.value)} placeholder={t('staff.filters.searchPlaceholder')} />
      </Field>
      <Field label={t('staff.filters.status')}>
        <Select value={values.status} onChange={(event) => set({ status: event.target.value })}>
          <option value="">{t('staff.filters.any')}</option>
          {ORDER_STATUSES.map((status) => (
            <option key={status} value={status}>
              {t(`status.order.${status}`)}
            </option>
          ))}
        </Select>
      </Field>
      <Field label={t('staff.filters.deliveryType')}>
        <Select value={values.type} onChange={(event) => set({ type: event.target.value })}>
          <option value="">{t('staff.filters.any')}</option>
          {DELIVERY_TYPES.map((type) => (
            <option key={type} value={type}>
              {t(`staff.deliveryType.${type}`)}
            </option>
          ))}
        </Select>
      </Field>
      <Field label={t('staff.filters.paymentMethod')}>
        <Select value={values.payment} onChange={(event) => set({ payment: event.target.value })}>
          <option value="">{t('staff.filters.any')}</option>
          {PAYMENT_METHODS.map((method) => (
            <option key={method} value={method}>
              {t(`staff.paymentMethod.${method}`)}
            </option>
          ))}
        </Select>
      </Field>
      <Field label={t('staff.filters.from')}>
        <Input type="date" value={values.from} max={values.to || undefined} onChange={(event) => set({ from: event.target.value })} />
      </Field>
      <Field label={t('staff.filters.to')}>
        <Input type="date" value={values.to} min={values.from || undefined} onChange={(event) => set({ to: event.target.value })} />
      </Field>
      <div className="col-span-2 flex gap-2 md:col-span-3 lg:col-span-6">
        <Button type="submit">{t('staff.filters.apply')}</Button>
        {active && (
          <Button variant="ghost" onClick={clear}>
            {t('staff.filters.clear')}
          </Button>
        )}
      </div>
    </form>
  )
}
