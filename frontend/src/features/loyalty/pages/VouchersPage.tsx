import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { fetchMyVouchers } from '@/api/loyalty'
import { queryKeys } from '@/api/queryKeys'
import { EmptyState, ErrorState, LoadingState, Pagination, cn } from '@/components/ui'
import { VoucherCard } from '@/features/loyalty/components/VoucherCard'
import type { VoucherStatus } from '@/types/account'

const TABS: Array<VoucherStatus | undefined> = ['AVAILABLE', 'USED', 'EXPIRED', undefined]

export function VouchersPage() {
  const { t } = useTranslation()
  const [status, setStatus] = useState<VoucherStatus | undefined>('AVAILABLE')
  const [page, setPage] = useState(0)
  const vouchers = useQuery({
    queryKey: queryKeys.voucherList(status, page),
    queryFn: () => fetchMyVouchers(status, page),
    placeholderData: keepPreviousData,
  })

  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-2xl font-semibold">{t('account.vouchers.title')}</h1>
        <Link to="/account/rewards" className="text-sm font-medium text-emerald-700 hover:underline">
          {t('account.points.seeRewards')} →
        </Link>
      </div>
      <div role="tablist" aria-label={t('account.vouchers.filter')} className="flex flex-wrap gap-2">
        {TABS.map((value) => (
          <button
            key={value ?? 'ALL'}
            type="button"
            role="tab"
            aria-selected={status === value}
            onClick={() => {
              setStatus(value)
              setPage(0)
            }}
            className={cn(
              'rounded-lg px-3 py-1.5 text-sm focus-visible:outline-2 focus-visible:outline-emerald-600',
              status === value ? 'bg-emerald-700 text-white' : 'bg-white text-gray-700 hover:bg-gray-100',
            )}
          >
            {value ? t(`account.vouchers.status.${value}`) : t('account.vouchers.all')}
          </button>
        ))}
      </div>

      {vouchers.isPending && <LoadingState />}
      {vouchers.isError && <ErrorState error={vouchers.error} onRetry={() => void vouchers.refetch()} />}
      {vouchers.data && vouchers.data.content.length === 0 && <EmptyState title={t('account.vouchers.empty')} />}
      {vouchers.data && vouchers.data.content.length > 0 && (
        <>
          <div className="grid gap-4 sm:grid-cols-2">
            {vouchers.data.content.map((voucher) => (
              <VoucherCard key={voucher.publicId} voucher={voucher} />
            ))}
          </div>
          <Pagination page={vouchers.data.page} totalPages={vouchers.data.totalPages} onChange={setPage} />
        </>
      )}
    </section>
  )
}
