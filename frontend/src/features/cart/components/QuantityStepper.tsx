import { useTranslation } from 'react-i18next'
import { cn } from '@/components/ui/cn'

export const MAX_QUANTITY = 99

interface Props {
  value: number
  onChange: (value: number) => void
  disabled?: boolean
  /** Accessible name, e.g. "Quantity of Rice 5 kg" */
  label?: string
  className?: string
}

const step = 'flex h-10 w-10 items-center justify-center text-lg text-gray-700 hover:bg-gray-100 disabled:cursor-not-allowed disabled:text-gray-300 focus-visible:outline-2 focus-visible:outline-emerald-600'

/** − [n] + between 1 and 99 (the cart API's limits). */
export function QuantityStepper({ value, onChange, disabled, label, className }: Props) {
  const { t } = useTranslation()
  const set = (next: number) => onChange(Math.min(MAX_QUANTITY, Math.max(1, next)))
  return (
    <div role="group" aria-label={label ?? t('shop.quantity')} className={cn('inline-flex items-center overflow-hidden rounded-lg border border-gray-300 bg-white', className)}>
      <button type="button" className={step} disabled={disabled || value <= 1} onClick={() => set(value - 1)} aria-label={t('shop.decrease')}>
        −
      </button>
      <input
        type="number"
        inputMode="numeric"
        min={1}
        max={MAX_QUANTITY}
        value={value}
        disabled={disabled}
        aria-label={t('shop.quantity')}
        onChange={(event) => {
          const parsed = Number.parseInt(event.target.value, 10)
          if (!Number.isNaN(parsed)) set(parsed)
        }}
        className="h-10 w-12 border-x border-gray-300 text-center text-sm [appearance:textfield] focus:outline-2 focus:outline-emerald-600 [&::-webkit-inner-spin-button]:appearance-none"
      />
      <button type="button" className={step} disabled={disabled || value >= MAX_QUANTITY} onClick={() => set(value + 1)} aria-label={t('shop.increase')}>
        +
      </button>
    </div>
  )
}
