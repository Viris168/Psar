import { formatKhr, formatUsd } from '@/lib/money'

/** An amount exactly as the API returned it. Never compute money in the browser. */
export function Money({ amount, currency = 'USD', className }: { amount: number | string; currency?: string; className?: string }) {
  return <span className={className}>{currency === 'KHR' ? formatKhr(amount) : formatUsd(amount)}</span>
}
