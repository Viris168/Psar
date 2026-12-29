import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api } from '@/api/client'
import { pageOf } from '@/api/chat'
import { Button, Card, Input, Pagination } from '@/components/ui'
import { useAuthState } from '@/lib/auth'

const root = '/admin/ai/documents'
interface DocumentRow {
  id: string
  fileName: string
  version: number
  status: 'READY' | 'PROCESSING' | 'FAILED'
  current: boolean
  errorCode?: string
}

export function DocumentsPage() {
  const { user } = useAuthState()
  return user?.role === 'ADMIN' ? <Documents key={user.publicId} owner={user.publicId} /> : null
}

function Documents({ owner }: { owner: string }) {
  const { t } = useTranslation()
  const [page, setPage] = useState(0)
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [base, setBase] = useState<DocumentRow>()
  const [file, setFile] = useState<File>()
  const [revision, setRevision] = useState(0)
  const docs = useQuery({
    queryKey: ['policies', owner, page], retry: false, gcTime: 0, refetchInterval: 10000,
    queryFn: ({ signal }) => pageOf<DocumentRow>(root, page, signal),
  })
  function reset(row?: DocumentRow) {
    setBase(row)
    setRevision(v => v + 1)
    setFile(undefined)
  }
  async function run(path: string, data?: FormData) {
    setBusy(true)
    setNotice('')
    try {
      if (data) await api.post(path, data, { headers: { 'Content-Type': 'multipart/form-data' } })
      else await api.post(path)
      reset()
      setPage(0)
      await docs.refetch()
      setNotice(data ? 'assistant.accepted' : 'assistant.updated')
    } catch { setNotice('assistant.error') }
    finally { setBusy(false) }
  }
  return <section className="mx-auto max-w-4xl space-y-5">
    <h1 className="text-2xl font-bold">{t('assistant.docs')}</h1>
    <Card className="space-y-3">
      <h2 className="break-words font-semibold">{base ? t('assistant.replace') + ' · ' + base.fileName : t('assistant.upload')}</h2>
      <p className="text-sm text-gray-600">{t('assistant.limits')}</p>
      <form className="flex flex-wrap items-center gap-3" onSubmit={e => {
        e.preventDefault()
        if (!file || busy) return
        if (file.size > 10 * 1024 * 1024 || !file.name.toLowerCase().endsWith('.pdf')) return setNotice('assistant.limits')
        const data = new FormData()
        data.append('file', file)
        data.append('audience', 'PUBLIC')
        void run(base ? root + '/' + base.id + '/replace' : root, data)
      }}>
        <Input key={revision} type="file" accept="application/pdf,.pdf" aria-label={t('assistant.upload')}
          disabled={busy} onChange={e => setFile(e.target.files?.[0])} />
        <Button type="submit" disabled={!file} loading={busy}>{t(base ? 'assistant.replace' : 'assistant.upload')}</Button>
        {base && <Button variant="secondary" disabled={busy} onClick={() => reset()}>{t('assistant.cancel')}</Button>}
      </form>
      {notice && <p role="status">{t(notice)}</p>}
    </Card>
    <div className="flex items-center justify-between"><h2 className="font-semibold">{t('assistant.versions')}</h2>
      <Button variant="ghost" onClick={() => void docs.refetch()}>{t('approvals.refresh')}</Button></div>
    {docs.isError && <p role="alert">{t('assistant.error')}</p>}
    {docs.data?.totalElements === 0 && <p>{t('assistant.noDocs')}</p>}
    {docs.data?.content.map(row => <Card key={row.id} className="flex flex-wrap items-center justify-between gap-3">
      <div className="min-w-0"><h3 className="break-all font-medium">{row.fileName} · v{row.version}</h3>
        <p className={row.current ? 'text-emerald-800' : 'text-gray-600'}>
          {t('assistant.' + (row.current ? 'current' : row.status))} {row.errorCode}</p></div>
      <div className="flex flex-wrap gap-2">
        {row.current && <>
          <Button disabled={busy} variant="secondary" onClick={() => { reset(row); window.scrollTo(0, 0) }}>{t('assistant.replace')}</Button>
          <Button disabled={busy} variant="danger" onClick={() => {
            if (window.confirm(t('assistant.withdrawCheck', { name: row.fileName }))) void run(root + '/' + row.id + '/withdraw')
          }}>{t('assistant.withdraw')}</Button>
        </>}
        {row.status === 'FAILED' && row.errorCode !== 'SUPERSEDED' && <Button disabled={busy}
          onClick={() => void run(root + '/' + row.id + '/retry')}>{t('assistant.retry')}</Button>}
      </div>
    </Card>)}
    <Pagination page={page} totalPages={docs.data?.totalPages ?? 0} onChange={setPage} />
  </section>
}
