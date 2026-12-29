import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api } from '@/api/client'
import { pageOf } from '@/api/chat'
import { Button, Pagination, Select } from '@/components/ui'

const root = '/chat/memory'
interface Item { id: string; kind: string; revision: number; value: string; expiresAt: string }
const brands = ['Samsung', 'Lenovo', 'Apple', 'Dell', 'Asus', 'Acer', 'HP', 'Xiaomi']

export function MemoryPanel({ scope }: { scope: string }) {
  const { t, i18n } = useTranslation()
  const [page, setPage] = useState(0)
  const [busy, setBusy] = useState(false)
  const [failed, setFailed] = useState(false)
  const client = useQueryClient()
  const key = ['chat-memory', scope]
  const consent = useQuery({
    queryKey: [...key, 'consent'], retry: false, gcTime: 0,
    queryFn: async ({ signal }) => (await api.get<{enabled: boolean; available: boolean}>(root + '/consent', { signal })).data,
  })
  const items = useQuery({
    queryKey: [...key, 'items', page], enabled: !!consent.data?.enabled, retry: false, gcTime: 0,
    queryFn: ({ signal }) => pageOf<Item>(root + '/items', page, signal),
  })
  async function update(call: () => Promise<unknown>) {
    setBusy(true)
    setFailed(false)
    try {
      await call()
      setPage(0)
      await client.invalidateQueries({ queryKey: key })
    } catch { setFailed(true) }
    finally { setBusy(false) }
  }
  const enabled = consent.data?.enabled
  return <div className="max-h-[60dvh] space-y-4 overflow-y-auto text-sm">
    <p>{t('memory.help')}</p>
    {consent.data && <Button disabled={busy || (!enabled && !consent.data.available)} onClick={() => {
      if (!enabled || window.confirm(t('assistant.revokeCheck')))
        void update(() => api.put(root + '/consent', { enabled: !enabled }))
    }}>{t(enabled ? 'memory.revoke' : 'memory.enable')}</Button>}
    {consent.data && !consent.data.available && <p>{t('assistant.disabled')}</p>}
    {(failed || consent.isError || items.isError) && <p role="alert">{t('assistant.error')}</p>}
    {busy && <p role="status">{t('assistant.wait')}</p>}
    {enabled && !busy && !items.isError && items.data && <>
      {items.data.content.length === 0 && <p>{t('assistant.noMemory')}</p>}
      {items.data.content.map(item => <div key={item.id} className="space-y-2 rounded-lg border border-gray-200 p-3">
        {item.kind === 'BRAND' ? <label>{t('memory.brand')}
          <Select value={item.value} disabled={!consent.data?.available} onChange={e => {
            const value = e.target.value
            void update(() => api.patch(root + '/items/' + item.id, { value, revision: item.revision }))
          }}>{brands.map(b => <option key={b}>{b}</option>)}</Select>
        </label> : <p>{t(item.value.includes('Java') ? 'memory.java' : 'memory.laptop')}</p>}
        <p className="text-xs text-gray-600">{t('assistant.expires')} {new Date(item.expiresAt).toLocaleDateString(i18n.language)}</p>
        <Button size="sm" variant="secondary" onClick={() => void update(() => api.delete(root + '/items/' + item.id))}>
          {t('memory.remove')}</Button>
      </div>)}
      <Pagination page={page} totalPages={items.data.totalPages} onChange={setPage} />
      {items.data.totalElements > 0 && <Button variant="danger" onClick={() => {
        if (window.confirm(t('memory.confirm'))) void update(() => api.delete(root + '/items'))
      }}>{t('memory.clear')}</Button>}
    </>}
  </div>
}
