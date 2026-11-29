import { useTranslation } from 'react-i18next'
import { Badge, type BadgeTone } from '@/components/ui/Badge'
import type { OrderStatus, PaymentStatus, SubscriptionStatus } from '@/types/api'

type Props =
  | { kind: 'order'; status: OrderStatus }
  | { kind: 'payment'; status: PaymentStatus }
  | { kind: 'subscription'; status: SubscriptionStatus }

const TONES: Record<Props['kind'], Record<string, BadgeTone>> = {
  order: {
    PENDING_PAYMENT: 'yellow',
    CONFIRMED: 'blue',
    PAID: 'blue',
    PROCESSING: 'purple',
    OUT_FOR_DELIVERY: 'purple',
    HANDED_TO_COURIER: 'purple',
    DELIVERED: 'green',
    CANCELLED: 'gray',
    REFUNDED: 'red',
  },
  payment: { PENDING: 'yellow', SUCCESS: 'green', FAILED: 'red', CANCELLED: 'gray', REFUNDED: 'red' },
  subscription: { PENDING: 'yellow', ACTIVE: 'green', EXPIRED: 'gray', CANCELLED: 'gray' },
}

/** An order / payment / subscription status as a coloured, translated badge. */
export function StatusBadge({ kind, status }: Props) {
  const { t } = useTranslation()
  return <Badge tone={TONES[kind][status] ?? 'gray'}>{t(`status.${kind}.${status}`)}</Badge>
}
