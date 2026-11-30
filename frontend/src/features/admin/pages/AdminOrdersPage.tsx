import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { fetchAdminOrders } from '@/api/adminOrders'
import { queryKeys } from '@/api/queryKeys'
import { EmptyState, ErrorState, LoadingState, Pagination, Spinner } from '@/components/ui'
import { OrderFilters } from '@/features/admin/components/OrderFilters'
import { OrdersTable } from '@/features/admin/components/OrdersTable'
import { toQuery, type OrderFilterValues } from '@/features/admin/lib/filters'

export const ORDERS_REFRESH_MS = 30_000

export function AdminOrdersPage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const values: OrderFilterValues = {
    status: params.get('status') ?? '',
    type: params.get('type') ?? '',
    payment: params.get('payment') ?? '',
    from: params.get('from') ?? '',
    to: params.get('to') ?? '',
    q: params.get('q') ?? '',
  }
  const page = Math.max(0, Number(params.get('page')) || 0)
  const query = toQuery(values, page)

  const orders = useQuery({
    queryKey: queryKeys.adminOrders(query),
    queryFn: () => fetchAdminOrders(query),
    refetchInterval: ORDERS_REFRESH_MS,
    placeholderData: keepPreviousData,
  })

  const update = (next: OrderFilterValues, nextPage = 0) => {
    const search = new URLSearchParams()
    Object.entries(next).forEach(([key, value]) => value && search.set(key, value))
    if (nextPage > 0) search.set('page', String(nextPage))
    setParams(search)
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-3">
        <h1 className="text-2xl font-bold">{t('staff.list.title')}</h1>
        <span className="flex items-center gap-2 text-xs text-gray-500">
          {orders.isFetching && !orders.isPending && <Spinner size="sm" />}
          {t('staff.list.autoRefresh')}
        </span>
      </div>

      <OrderFilters key={values.q} values={values} onChange={(next) => update(next)} />

      {orders.isPending && <LoadingState />}
      {orders.isError && <ErrorState error={orders.error} onRetry={() => void orders.refetch()} />}
      {orders.data && orders.data.content.length === 0 && <EmptyState title={t('staff.list.empty')} description={t('staff.list.emptyHint')} />}
      {orders.data && orders.data.content.length > 0 && (
        <>
          <p className="text-sm text-gray-500" aria-live="polite">
            {t('staff.list.count', { count: orders.data.totalElements })}
          </p>
          <OrdersTable orders={orders.data.content} />
          <Pagination page={orders.data.page} totalPages={orders.data.totalPages} onChange={(next) => update(values, next)} />
        </>
      )}
    </div>
  )
}
