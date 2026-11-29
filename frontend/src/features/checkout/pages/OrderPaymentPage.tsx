import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation, useParams } from 'react-router-dom'
import { fetchOrderPayment } from '@/api/payments'
import { queryKeys } from '@/api/queryKeys'
import { EmptyState, ErrorState, LoadingState } from '@/components/ui'
import { KhqrPaymentPanel } from '@/components/payment/KhqrPaymentPanel'
import { parseApiError } from '@/lib/apiError'

const linkButton = 'inline-flex h-10 items-center justify-center rounded-lg px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-600'

/** /orders/:publicId/pay — the order's KHQR (polled until paid, cancelled or expired), then "View order". */
export function OrderPaymentPage() {
  const { publicId = '' } = useParams()
  const { t } = useTranslation()
  const location = useLocation()
  const queryClient = useQueryClient()
  const orderNo = (location.state as { orderNo?: string } | null)?.orderNo

  const payment = useQuery({ queryKey: queryKeys.orderPayment(publicId), queryFn: () => fetchOrderPayment(publicId) })

  const onPaid = useCallback(() => {
    // The order (B's pages) and the notification bell change once the payment is confirmed.
    void queryClient.invalidateQueries({ queryKey: ['orders'] })
    void queryClient.invalidateQueries({ queryKey: queryKeys.notifications })
  }, [queryClient])

  if (payment.isPending) return <LoadingState />
  if (payment.isError) {
    if (parseApiError(payment.error).status === 404) return <EmptyState title={t('shop.pay.notFound')} action={<Link to="/account/orders" className="text-emerald-700 hover:underline">{t('nav.myOrders')}</Link>} />
    return <ErrorState error={payment.error} onRetry={() => void payment.refetch()} />
  }

  const orderLink = `/account/orders/${publicId}`
  const paid = payment.data.status === 'SUCCESS'

  return (
    <div className="mx-auto max-w-md space-y-4">
      <div className="text-center">
        <h1 className="text-2xl font-semibold">{t('shop.pay.title')}</h1>
        {orderNo && <p className="text-sm text-gray-600">{t('shop.placed.orderNo', { orderNo })}</p>}
      </div>

      {payment.data.method === 'KHQR' ? (
        <KhqrPaymentPanel payment={payment.data} refetch={payment.refetch} onPaid={onPaid} />
      ) : (
        <EmptyState title={t('shop.pay.cashOnDelivery')} />
      )}

      <div className="flex flex-col gap-2 sm:flex-row sm:justify-center">
        <Link to={orderLink} className={`${linkButton} ${paid ? 'bg-emerald-700 text-white hover:bg-emerald-800' : 'border border-gray-300 bg-white hover:bg-gray-50'}`}>
          {t('shop.placed.viewOrder')}
        </Link>
        {paid && (
          <Link to="/" className={`${linkButton} border border-gray-300 bg-white hover:bg-gray-50`}>
            {t('shop.placed.keepShopping')}
          </Link>
        )}
      </div>
      {!paid && <p className="text-center text-xs text-gray-500">{t('shop.pay.later')}</p>}
    </div>
  )
}
