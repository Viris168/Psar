import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { queryKeys } from '@/api/queryKeys'
import { fetchSales } from '@/api/reports'
import { Button, Card, EmptyState, LoadingState } from '@/components/ui'
import { formatUsd } from '@/lib/money'
import type { ReportGrouping, ReportRange, SalesReportResponse } from '@/types/reports'
import { DataTable, ReportError } from './ReportTable'

function Chart({ buckets, groupBy }: Pick<SalesReportResponse, 'buckets'> & { groupBy: ReportGrouping }) {
  const { t, i18n } = useTranslation()
  const date = new Intl.DateTimeFormat(i18n.language, {
    timeZone: 'UTC', month: 'short', year: 'numeric', day: groupBy === 'DAY' ? 'numeric' : undefined,
  })
  const label = (period: string) => date.format(new Date(period))
  const revenue = t('dashboard.revenue')
  const orders = t('dashboard.delivered')
  const [index, setIndex] = useState(0)
  const active = Math.min(index, buckets.length - 1)
  const selected = buckets[active]
  const series = [
    { key: 'revenueUsd', name: revenue, color: 'bg-emerald-600', format: formatUsd },
    { key: 'deliveredOrders', name: orders, color: 'bg-sky-700', format: String },
  ] as const

  return (
    <>
      <div className="space-y-4" aria-hidden="true">
        {series.map(({ key, name, color, format }) => {
          const peak = Math.max(...buckets.map(row => row[key]))
          return (
            <div key={key}>
              <div className="mb-2 flex flex-wrap justify-between gap-2 text-sm text-gray-600">
                <span><span className={'mr-2 inline-block size-3 rounded-sm ' + color} />{name}</span>
                <span className="font-medium tabular-nums">{label(selected.periodStart)} · {format(selected[key])}</span>
              </div>
              <div className="flex h-24 items-end border-b border-gray-200 bg-gray-50">
                {buckets.map((row, i) => (
                  <div key={row.periodStart} onPointerEnter={() => setIndex(i)} onClick={() => setIndex(i)}
                    className={'flex h-full flex-1 cursor-pointer items-end justify-center ' + (i === active ? 'bg-gray-200' : '')}>
                    <div className={'w-4/5 max-w-12 rounded-t-sm ' + color}
                      style={{ height: peak ? row[key] / peak * 100 + '%' : 0 }} />
                  </div>
                ))}
              </div>
            </div>
          )
        })}
      </div>
      {buckets.length > 1 && (
        <div>
          <input type="range" min={0} max={buckets.length - 1} value={active}
            aria-label={t('dashboard.sales')}
            aria-valuetext={label(selected.periodStart) + ', ' + revenue + ' ' + formatUsd(selected.revenueUsd) + ', ' + orders + ' ' + selected.deliveredOrders}
            className="w-full cursor-pointer accent-emerald-700"
            onChange={event => setIndex(event.target.valueAsNumber)} />
          <div className="flex justify-between text-xs text-gray-600">
            <span>{label(buckets[0].periodStart)}</span>
            <span>{label(buckets[buckets.length - 1].periodStart)}</span>
          </div>
        </div>
      )}
      <details>
        <summary className="cursor-pointer py-2 text-sm font-medium text-emerald-800">{t('dashboard.table')}</summary>
        <DataTable title={t('dashboard.table')} headers={[t('dashboard.' + groupBy), revenue, orders]}
          rows={buckets} rowKey={row => row.periodStart}
          cells={row => [label(row.periodStart), formatUsd(row.revenueUsd), row.deliveredOrders]} />
      </details>
    </>
  )
}

export function Sales({ range }: { range: ReportRange }) {
  const { t } = useTranslation()
  const [groupBy, setGroupBy] = useState<ReportGrouping>('DAY')
  const query = useQuery({
    queryKey: queryKeys.report('sales', { ...range, groupBy }),
    queryFn: () => fetchSales(range, groupBy),
  })
  const { data, isPending, isError, isSuccess } = query
  return (
    <section aria-label={t('dashboard.sales')} className="space-y-5">
      {isSuccess && (
        <dl className="grid gap-4 sm:grid-cols-2">
          <Card>
            <dt className="text-sm text-gray-600">{t('dashboard.revenue')}</dt>
            <dd className="mt-1 wrap-anywhere text-3xl font-bold text-emerald-800">{formatUsd(data.revenueUsd)}</dd>
          </Card>
          <Card>
            <dt className="text-sm text-gray-600">{t('dashboard.delivered')}</dt>
            <dd className="mt-1 text-3xl font-bold">{data.deliveredOrders}</dd>
          </Card>
        </dl>
      )}
      <Card className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-lg font-semibold">{t('dashboard.sales')}</h2>
          <div className="flex gap-1">
            {(['DAY', 'MONTH'] as const).map(unit => (
              <Button key={unit} size="sm" variant={groupBy === unit ? 'primary' : 'secondary'}
                aria-pressed={groupBy === unit} onClick={() => setGroupBy(unit)}>
                {t('dashboard.' + unit)}
              </Button>
            ))}
          </div>
        </div>
        {isPending ? <LoadingState /> : isError ? <ReportError retry={() => void query.refetch()} /> :
          data.deliveredOrders === 0 || !data.buckets.length ? <EmptyState title={t('dashboard.noSales')} /> :
            <Chart key={groupBy + range.from + range.to} buckets={data.buckets} groupBy={groupBy} />}
      </Card>
    </section>
  )
}
