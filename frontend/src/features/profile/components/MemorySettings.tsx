import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api } from '@/api/client'
import { Button, Card, Select } from '@/components/ui'
import type { PageResponse } from '@/types/api'

interface SavedItem { id: string; kind: 'BRAND' | 'EPISODE'; value: string; revision: number }
const path = '/chat/memory'
const brands = ['Samsung', 'Lenovo', 'Apple', 'Dell', 'Asus', 'Acer', 'HP', 'Xiaomi']

export function MemorySettings({ owner }: { owner: string }) {
  const { t } = useTranslation()
  const client = useQueryClient()
  const [page, setPage] = useState(0)
  const key = ['memory', owner]
  const consent = useQuery({
    queryKey: [...key, 'consent'],
    queryFn: async () => (await api.get<{ enabled: boolean; available: boolean }>(path + '/consent')).data,
    retry: false,
    gcTime: 0,
  })
  const items = useQuery({
    queryKey: [...key, 'items', page],
    queryFn: async () => (await api.get<PageResponse<SavedItem>>(path + '/items', { params: { page, size: 5 } })).data,
    enabled: consent.data?.enabled === true,
    gcTime: 0,
  })
  const update = useMutation({
    mutationFn: (action: () => Promise<unknown>) => action(),
    onSuccess: async () => {
      client.removeQueries({ queryKey: [...key, 'items'], type: 'inactive' })
      setPage(0)
      await client.invalidateQueries({ queryKey: key })
    },
  })
  const active = consent.data?.enabled
  if (consent.isError) return <p role="alert">{t('memory.error')}</p>
  if (!active && !consent.data?.available) return null
  return <Card className="space-y-3">
    <h2 className="font-semibold">{t('memory.title')}</h2>
    <p className="text-sm">{t('memory.help')}</p>
    <Button disabled={update.isPending} onClick={() => {
      if (!active || window.confirm(t('memory.confirm'))) {
        update.mutate(() => api.put(path + '/consent', { enabled: !active }))
      }
    }}>{t(active ? 'memory.revoke' : 'memory.enable')}</Button>
    {active && <>
      {items.data?.content.map(item => <div key={item.id} className="flex flex-wrap items-center gap-3">
        {item.kind === 'BRAND' ? <Select aria-label={t('memory.brand')} value={item.value} disabled={update.isPending || !consent.data?.available}
          onChange={event => {
            const value = event.target.value
            update.mutate(() => api.patch(path + '/items/' + item.id, { value, revision: item.revision }))
          }}>{brands.map(brand => <option key={brand}>{brand}</option>)}</Select>
          : <span>{t(item.value.includes('Java') ? 'memory.java' : 'memory.laptop')}</span>}
        <Button disabled={update.isPending} onClick={() => update.mutate(() => api.delete(path + '/items/' + item.id))}>
          {t('memory.remove')}
        </Button>
      </div>)}
      <div className="flex flex-wrap gap-2">
        {page > 0 && <Button onClick={() => setPage(page - 1)}>{t('memory.previous')}</Button>}
        {page + 1 < (items.data?.totalPages ?? 0) && <Button onClick={() => setPage(page + 1)}>{t('memory.next')}</Button>}
        <Button disabled={update.isPending} onClick={() => {
          if (window.confirm(t('memory.confirm'))) update.mutate(() => api.delete(path + '/items'))
        }}>{t('memory.clear')}</Button>
      </div>
    </>}
    {(update.isError || items.isError) && <p role="alert">{t('memory.error')}</p>}
    {update.isSuccess && <p role="status">{t('memory.saved')}</p>}
  </Card>
}
