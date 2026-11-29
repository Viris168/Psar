import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router-dom'
import { fetchMyOrders } from '@/api/orders'
import { queryKeys } from '@/api/queryKeys'
import { EmptyState, ErrorState, Field, LoadingState, Pagination, Select } from '@/components/ui'
import { OrderListCard } from '@/features/orders/components/OrderListCard'
import { ORDER_STATUSES } from '@/features/orders/orderRules'
import type { OrderStatus } from '@/types/api'

export function MyOrdersPage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const statusParam = params.get('status')
  const status = ORDER_STATUSES.find((value) => value === statusParam)
  const page = Math.max(0, Number(params.get('page')) || 0)
  const query = { status, page }
  const orders = useQuery({ queryKey: queryKeys.myOrderList(query), queryFn: () => fetchMyOrders(query), placeholderData: keepPreviousData })

  const update = (next: { status?: OrderStatus; page?: number }) => {
    const search = new URLSearchParams()
    if (next.status) search.set('status', next.status)
    if (next.page) search.set('page', String(next.page))
    setParams(search)
  }

  return (
    <section className="space-y-4">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <h1 className="text-2xl font-semibold">{t('account.orders.title')}</h1>
        <Field label={t('account.orders.filter')} className="sm:w-60">
          <Select value={status ?? ''} onChange={(event) => update({ status: (event.target.value || undefined) as OrderStatus | undefined })}>
            <option value="">{t('account.orders.allStatuses')}</option>
            {ORDER_STATUSES.map((value) => (
              <option key={value} value={value}>
                {t(`status.order.${value}`)}
              </option>
            ))}
          </Select>
        </Field>
      </div>

      {orders.isPending && <LoadingState />}
      {orders.isError && <ErrorState error={orders.error} onRetry={() => void orders.refetch()} />}
      {orders.data && orders.data.content.length === 0 && (
        <EmptyState
          title={status ? t('account.orders.emptyFiltered') : t('account.orders.empty')}
          action={
            <Link to="/" className="text-sm font-medium text-emerald-700 hover:underline">
              {t('account.orders.startShopping')}
            </Link>
          }
        />
      )}
      {orders.data && orders.data.content.length > 0 && (
        <>
          <ul className="space-y-3">
            {orders.data.content.map((order) => (
              <li key={order.publicId}>
                <OrderListCard order={order} />
              </li>
            ))}
          </ul>
          <Pagination page={orders.data.page} totalPages={orders.data.totalPages} onChange={(next) => update({ status, page: next })} />
        </>
      )}
    </section>
  )
}
