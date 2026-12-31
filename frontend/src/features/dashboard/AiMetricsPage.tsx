import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { fetchAiMetrics, type AiReport, type UsageSummary } from '@/api/aiMetrics'
import { useAuthState } from '@/lib/auth'

const card = 'rounded-xl border border-gray-200 bg-white p-4'
const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 9 })
const money = (value: number | null) => value == null ? '—' : usd.format(value)
const percent = (a: number, total: number) => total ? (a / total * 100).toFixed(1) + '%' : '—'

function Breakdown({ heading, rows }: { heading: string; rows: UsageSummary[] }) {
  const { t } = useTranslation()
  return (
    <section className={card}>
      <h2 className="mb-3 font-semibold">{heading}</h2>
      <div className="overflow-x-auto">
        <table className="w-full text-right text-sm tabular-nums" aria-label={heading}>
          <thead className="text-gray-600">
            <tr>{['group', 'requests', 'successes', 'failed', 'blocked', 'limited', 'spend', 'perSuccess', 'p50', 'p95', 'p99'].map(key =>
              <th key={key} className="whitespace-nowrap px-2 py-2 font-medium first:text-left">{t('aiMetrics.' + key)}</th>)}</tr>
          </thead>
          <tbody>{rows.map(row => (
            <tr key={row.name} className="border-t border-gray-100">
              <th scope="row" className="px-2 py-3 text-left font-medium">{row.name}</th>
              {[row.requests, row.successes, row.failures, row.blocked, row.limited,
                money(row.spend) + (row.unknown ? '*' : ''),
                money(!row.unknown && row.successes ? row.spend / row.successes : null),
                row.p50, row.p95, row.p99].map((value, index) =>
                <td className="px-2 py-3" key={index}>{value ?? '—'}</td>)}
            </tr>
          ))}</tbody>
        </table>
      </div>
    </section>
  )
}

// Match the ledger's nine decimal places before subtracting to preserve exact alert boundaries.
function reachedBudget(cap: number, remaining: number, threshold: number) {
  const limit = Math.round(cap * 1e9)
  return limit > 0 && (limit - Math.round(remaining * 1e9)) * 100 >= threshold * limit
}

function Report({ report }: { report: AiReport }) {
  const { t } = useTranslation()
  const { today, thresholds, remaining, dailyLimit, routes, cache, days } = report
  const peak = Math.max(0, ...days.map(day => day.spend))
  const warnings = []
  if (dailyLimit && remaining != null && reachedBudget(dailyLimit, remaining, thresholds.budgetPercent))
    warnings.push(t('aiMetrics.budgetAlert', { percent: thresholds.budgetPercent }))
  if (routes.some(row => row.name !== 'LOCAL' && row.p95 != null && row.p95 > thresholds.providerP95Ms))
    warnings.push(t('aiMetrics.latencyAlert', { ms: thresholds.providerP95Ms }))
  const completed = today.successes + today.failures
  if (completed && today.failures * 100 >= thresholds.failurePercent * completed)
    warnings.push(t('aiMetrics.failureAlert', { percent: thresholds.failurePercent }))
  if (today.unknown) warnings.push(t('aiMetrics.unknown', { count: today.unknown }))

  const stats = {
    requests: today.requests,
    spend: money(today.spend),
    held: money(today.held),
    remaining: dailyLimit ? money(remaining) + ' / ' + money(dailyLimit) : t('aiMetrics.noLimit'),
    input: today.input,
    cached: today.cached ?? '—',
    output: today.output,
    successes: percent(today.successes, completed),
  }
  return <>
    <p className="text-sm text-gray-600">{t('aiMetrics.period')} · {new Date(report.asOf).toISOString().slice(0, 16).replace('T', ' ')} UTC</p>
    {warnings.length > 0 && <ul role="alert" className="rounded-xl bg-amber-50 p-4 text-sm text-amber-900">
      {warnings.map(message => <li key={message}>{message}</li>)}
    </ul>}
    <dl className="grid grid-cols-2 gap-3 xl:grid-cols-4">
      {Object.entries(stats).map(([key, value]) =>
        <div key={key} className={card}>
          <dt className="text-sm text-gray-600">{t('aiMetrics.' + key)}</dt>
          <dd className="mt-1 text-lg font-semibold wrap-anywhere tabular-nums">{value}</dd>
        </div>)}
    </dl>
    <div className="grid gap-4 xl:grid-cols-2">
      <section className={card}>
        <h2 className="font-semibold">{t('aiMetrics.week')}</h2>
        {days.length === 0 && today.requests !== 0 && <p className="mt-3 text-sm text-gray-600">{t('aiMetrics.empty')}</p>}
        {days.map(day => (
          <div key={day.date} className="mt-3 flex items-center gap-3 text-sm tabular-nums">
            <time dateTime={day.date}>{day.date.slice(5)}</time>
            <div className="h-2 grow rounded bg-gray-100"><div className="h-2 rounded bg-emerald-600" style={{ width: peak ? percent(day.spend, peak) : 0 }} /></div>
            <span>{money(day.spend)}{day.unknown ? '*' : ''}</span>
          </div>
        ))}
      </section>
      <section className={card}>
        <h2 className="font-semibold">{t('aiMetrics.cache')}</h2>
        {(['reference', 'vector'] as const).map(kind => {
          const hits = cache[`${kind}Hits`], misses = cache[`${kind}Misses`]
          return <div key={kind} className="mt-3">
            <div className="flex justify-between gap-2"><span>{t('aiMetrics.' + kind)}</span><strong>{percent(hits, hits + misses)}</strong></div>
            <p className="text-sm text-gray-600">{t('aiMetrics.hits', { hits, misses })}</p>
          </div>
        })}
        {report.providerCache && <div className="mt-4 border-t border-gray-100 pt-3">
          <div className="flex justify-between gap-2">
            <span>{t('aiMetrics.providerCache')}</span>
            <strong>{percent(report.providerCache.hits, report.providerCache.hits + report.providerCache.misses)}</strong>
          </div>
          <p className="text-sm text-gray-600">{t('aiMetrics.providerCacheCounts', report.providerCache)}</p>
          <p className="mt-1 text-xs text-gray-600">{t('aiMetrics.providerCacheNote')}</p>
        </div>}
      </section>
    </div>
    <p className="text-sm text-gray-600">{t('aiMetrics.note')}</p>
    {today.requests === 0 ? <p>{t('aiMetrics.empty')}</p> :
      (['routes', 'models', 'cohorts'] as const).map(key => <Breakdown key={key} heading={t('aiMetrics.' + key)} rows={report[key]} />)}
  </>
}

export function AiMetricsPage() {
  const { t } = useTranslation()
  const { user } = useAuthState()
  const query = useQuery({
    queryKey: ['admin', 'ai-metrics', user?.publicId], queryFn: fetchAiMetrics,
    enabled: user?.role === 'ADMIN', gcTime: 0, retry: false,
  })
  return <div className="mx-auto max-w-7xl space-y-4">
    <div className="flex items-center justify-between gap-3">
      <h1 className="text-2xl font-bold">{t('aiMetrics.title')}</h1>
      <button className="rounded-lg bg-emerald-700 px-3 py-2 text-sm font-medium text-white disabled:opacity-60"
        onClick={() => void query.refetch()} disabled={query.isFetching}>{t('aiMetrics.refresh')}</button>
    </div>
    {query.isError ? <p role="alert">{t('aiMetrics.error')}</p> : query.data ?
      <Report report={query.data} /> : <p role="status">{t('aiMetrics.loading')}</p>}
  </div>
}
