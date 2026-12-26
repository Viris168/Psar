import { useQuery } from '@tanstack/react-query'
import { useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { queryKeys } from '@/api/queryKeys'
import { Button, Card, EmptyState, LoadingState, Pagination } from '@/components/ui'
import type { PageResponse } from '@/types/api'
import type { ReportRange } from '@/types/reports'

export function ReportError({ retry }: { retry: () => void }) {
  const { t } = useTranslation()
  return (
    <div role="alert" className="space-y-3 rounded-lg bg-red-50 p-4 text-center text-sm text-red-800">
      <p>{t('dashboard.failed')}</p>
      <Button variant="secondary" size="sm" onClick={retry}>{t('common.retry')}</Button>
    </div>
  )
}

interface TableProps<T> {
  title: string
  headers: string[]
  rows: T[]
  rowKey: (row: T) => string
  cells: (row: T, index: number) => ReactNode[]
}

export function DataTable<T>({ title, headers, rows, rowKey, cells }: TableProps<T>) {
  return (
    <div className="max-h-96 overflow-auto rounded-lg border border-gray-200" tabIndex={0}>
      <table aria-label={title} className="w-full text-right text-sm tabular-nums">
        <thead className="sticky top-0 bg-gray-50 text-gray-600">
          <tr>{headers.map(header => (
            <th key={header} scope="col" className="px-3 py-2 font-medium first:text-left">{header}</th>
          ))}</tr>
        </thead>
        <tbody className="divide-y divide-gray-100">
          {rows.map((row, index) => (
            <tr key={rowKey(row)}>
              {cells(row, index).map((value, i) => (
                <td key={headers[i]} className="px-3 py-3 first:min-w-28 first:text-left first:wrap-anywhere">{value}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

interface ReportProps<T> extends Omit<TableProps<T>, 'rows'> {
  name: string
  range?: ReportRange
  load: (page: number) => Promise<PageResponse<T>>
  empty: string
}

export function ReportTable<T>({ name, range, load, empty, ...table }: ReportProps<T>) {
  const { t } = useTranslation()
  const [page, setPage] = useState(0)
  const query = useQuery({
    queryKey: queryKeys.report(name, { ...range, page }),
    queryFn: () => load(page),
  })
  const { data, isPending, isError } = query
  return (
    <Card role="region" aria-label={table.title} className="min-w-0 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-lg font-semibold">{table.title}</h2>
        {!range && (
          <Button size="sm" variant="secondary" loading={query.isFetching} onClick={() => void query.refetch()}>
            {t('dashboard.refresh')}
          </Button>
        )}
      </div>
      {isPending ? <LoadingState /> : isError ? <ReportError retry={() => void query.refetch()} /> : (
        <>
          {page > 0 && page >= data.totalPages ? (
            <Button variant="secondary" onClick={() => setPage(0)}>{t('dashboard.firstPage')}</Button>
          ) : data.content.length ? (
            <DataTable {...table} rows={data.content} cells={(row, i) => table.cells(row, data.page * data.size + i)} />
          ) : <EmptyState title={empty} />}
          {page < data.totalPages && <Pagination page={page} totalPages={data.totalPages} onChange={setPage} />}
        </>
      )}
    </Card>
  )
}
