import { useMutation } from '@tanstack/react-query'
import { QRCodeSVG } from 'qrcode.react'
import { useEffect, useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { simulatePayment } from '@/api/payments'
import { Button } from '@/components/ui/Button'
import { Money } from '@/components/ui/Money'
import { StatusBadge } from '@/components/ui/StatusBadge'
import { useNow } from '@/hooks/useNow'
import { apiErrorMessage } from '@/lib/apiError'
import type { CustomerPayment } from '@/types/api'

export const PAYMENT_POLL_MS = 3000

interface Props {
  /** An order's payment (GET /api/orders/{id}/payment) or a subscription's (SubscriptionResponse.payment) */
  payment: CustomerPayment
  /** Re-fetches whatever query `payment` came from; called every 3 s while the payment is open */
  refetch: () => unknown
  /** Called once when the payment turns SUCCESS */
  onPaid?: () => void
}

function formatRemaining(ms: number): string {
  const seconds = Math.max(0, Math.ceil(ms / 1000))
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
}

/**
 * The KHQR screen: QR, amount, countdown to expiresAt, and polling until the payment is SUCCESS, cancelled or
 * expired. The browser never decides a payment is paid: it only shows what the API says.
 */
export function KhqrPaymentPanel({ payment, refetch, onPaid }: Props) {
  const { t } = useTranslation()
  const open = payment.status === 'PENDING'
  const now = useNow(1000, open)
  const expiresAt = payment.expiresAt ? Date.parse(payment.expiresAt) : null
  const expired = open && expiresAt !== null && now >= expiresAt
  const polling = open && !expired

  const refetchRef = useRef(refetch)
  useEffect(() => {
    refetchRef.current = refetch
  })

  useEffect(() => {
    if (!polling) return
    const timer = setInterval(() => refetchRef.current(), PAYMENT_POLL_MS)
    return () => clearInterval(timer)
  }, [polling])

  // One last look when the countdown ends: the backend may have confirmed it, or cancelled it.
  useEffect(() => {
    if (expired) refetchRef.current()
  }, [expired])

  const paidReported = useRef(false)
  useEffect(() => {
    if (payment.status === 'SUCCESS' && !paidReported.current) {
      paidReported.current = true
      onPaid?.()
    }
  }, [payment.status, onPaid])

  const simulate = useMutation({
    mutationFn: () => simulatePayment(payment.publicId),
    onSettled: () => refetchRef.current(),
  })

  let statusText: string
  if (payment.status === 'SUCCESS') statusText = t('payment.paid')
  else if (expired) statusText = t('payment.expired')
  else if (open && payment.verificationDelayed) statusText = t('payment.delayed')
  else if (open) statusText = t('payment.waiting')
  else statusText = t(`payment.closed.${payment.status}`)

  return (
    <section className="mx-auto flex w-full max-w-sm flex-col items-center gap-4 rounded-2xl border border-gray-200 bg-white p-6 text-center shadow-sm">
      <div className="flex w-full items-center justify-between">
        <span className="text-sm font-semibold tracking-wide text-red-700">KHQR</span>
        <StatusBadge kind="payment" status={payment.status} />
      </div>

      <p className="text-3xl font-bold">
        <Money amount={payment.amount} currency={payment.currency} />
      </p>

      {polling && payment.qrString ? (
        <>
          <div className="rounded-xl border border-gray-200 bg-white p-3">
            <QRCodeSVG value={payment.qrString} size={220} marginSize={1} title={t('payment.qrAlt')} />
          </div>
          <p className="text-sm text-gray-600">{t('payment.scan')}</p>
          {expiresAt !== null && (
            <p className="text-sm">
              {t('payment.expiresIn')}{' '}
              <time className="font-mono font-semibold" dateTime={payment.expiresAt ?? undefined}>
                {formatRemaining(expiresAt - now)}
              </time>
            </p>
          )}
        </>
      ) : (
        <div aria-hidden className="flex h-56 w-56 items-center justify-center rounded-xl bg-gray-100 text-5xl">
          {payment.status === 'SUCCESS' ? '✓' : '—'}
        </div>
      )}

      <p
        role="status"
        aria-live="polite"
        className={payment.status === 'SUCCESS' ? 'font-semibold text-emerald-700' : open && !expired ? 'text-gray-700' : 'text-gray-600'}
      >
        {statusText}
      </p>

      {import.meta.env.DEV && payment.simulationEnabled && polling && (
        <div className="w-full border-t border-dashed border-gray-300 pt-4">
          <Button variant="secondary" size="sm" loading={simulate.isPending} onClick={() => simulate.mutate()}>
            {t('payment.simulate')}
          </Button>
          <p className="mt-1 text-xs text-gray-500">{t('payment.simulateHint')}</p>
          {simulate.isError && (
            <p role="alert" className="mt-1 text-xs text-red-600">
              {apiErrorMessage(simulate.error, t('common.errorGeneric'))}
            </p>
          )}
        </div>
      )}
    </section>
  )
}
