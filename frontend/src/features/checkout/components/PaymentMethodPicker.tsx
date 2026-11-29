import { useTranslation } from 'react-i18next'
import { Card } from '@/components/ui'
import { cn } from '@/components/ui/cn'
import type { DeliveryType, PaymentMethod } from '@/types/api'

interface Props {
  deliveryType: DeliveryType | null
  value: PaymentMethod
  onChange: (method: PaymentMethod) => void
}

/** KHQR always; cash on delivery only for CITY (our own driver collects it). */
export function PaymentMethodPicker({ deliveryType, value, onChange }: Props) {
  const { t } = useTranslation()
  const methods: PaymentMethod[] = deliveryType === 'PROVINCE' ? ['KHQR'] : ['KHQR', 'CASH_ON_DELIVERY']

  return (
    <Card className="space-y-3">
      <fieldset className="space-y-2">
        <legend className="mb-2 text-lg font-semibold">{t('shop.checkout.payment')}</legend>
        {methods.map((method) => (
          <label
            key={method}
            className={cn(
              'flex cursor-pointer items-start gap-3 rounded-lg border p-3 focus-within:outline-2 focus-within:outline-emerald-600',
              value === method ? 'border-emerald-700 bg-emerald-50' : 'border-gray-200 hover:bg-gray-50',
            )}
          >
            <input type="radio" name="paymentMethod" className="mt-1 h-4 w-4 accent-emerald-700" checked={value === method} onChange={() => onChange(method)} />
            <span>
              <span className="block text-sm font-medium">{t(`shop.paymentMethod.${method}`)}</span>
              <span className="block text-xs text-gray-500">{t(`shop.paymentMethodHint.${method}`)}</span>
            </span>
          </label>
        ))}
      </fieldset>
      {deliveryType === 'PROVINCE' && <p className="text-sm text-gray-600">{t('shop.checkout.provinceKhqrOnly')}</p>}
    </Card>
  )
}
