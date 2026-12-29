import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api } from '@/api/client'
import { conversations, messages, pageOf, sendTurn } from '@/api/chat'
import { Button, Dialog, Pagination, Textarea } from '@/components/ui'
import { DASHBOARD_ROLES, useAuthState } from '@/lib/auth'
import type { ChatMessage, Citation, Proposal, SendMessage, Thread } from '@/types/chat'
import { ReviewCard } from '@/features/admin/pages/PurchaseApprovalsPage'
import { MemoryPanel } from '../components/MemoryPanel'

export function ChatPage() {
  const { user } = useAuthState()
  if (!user) return null
  const scope = user.publicId + '/' + user.role
  return <Workspace key={scope} scope={scope} manager={DASHBOARD_ROLES.includes(user.role)} />
}

function Approval({ proposal, scope }: { proposal: Proposal; scope: string }) {
  const { t } = useTranslation()
  const [result, setResult] = useState(proposal)
  const queue = useQuery({
    queryKey: ['chat-review', scope], gcTime: 0, retry: false, enabled: result.status === 'WAITING',
    queryFn: async ({ signal }) => (await api.get<Array<Parameters<typeof ReviewCard>[0]['review']>>('/chat/actions', { signal })).data,
  })
  const match = queue.data?.find(r => r.proposal.actionId === proposal.actionId)
  if (result.status !== 'WAITING') return <p>{t('approvals.' + result.status)} {result.poNo}</p>
  return match ? <ReviewCard review={match} decided={setResult} /> :
    <Link className="underline" to="/admin/purchase-approvals">{t('approvals.title')}</Link>
}

interface Source { path: string; citation: Citation }
function Excerpt({ source, scope }: { source: Source; scope: string }) {
  const { t } = useTranslation()
  const excerpt = useQuery({
    queryKey: ['chat-source', scope, source.path, source.citation.documentId], retry: false, gcTime: 0,
    queryFn: async ({ signal }) => (await api.get<{ text: string }>(source.path, {
      signal, params: { documentId: source.citation.documentId },
    })).data,
  })
  return <p className="max-h-[60dvh] overflow-y-auto whitespace-pre-wrap break-words">{excerpt.isError ? t('assistant.hidden') : excerpt.data?.text ?? t('assistant.wait')}</p>
}

function Workspace({ scope, manager }: { scope: string; manager: boolean }) {
  const { t, i18n } = useTranslation()
  const [params, setParams] = useSearchParams()
  const thread = params.get('thread') ?? ''
  const id = /^[\da-f-]{36}$/i.test(thread) ? thread : ''
  const [page, setPage] = useState(0)
  const [historyPage, setHistoryPage] = useState<number>()
  const state = useLocation().state as { order?: string; owner?: string } | null
  const [text, setText] = useState(() => !id && state?.owner + '/CUSTOMER' === scope && state?.order && /^[a-f0-9-]{36}$/i.test(state.order)
    ? t('assistant.orderPrompt', { id: state.order }) : '')
  const [pending, setPending] = useState<SendMessage & { thread: string }>()
  const [partial, setPartial] = useState('')
  const [retry, setRetry] = useState<SendMessage>()
  const [memory, setMemory] = useState(false)
  const [source, setSource] = useState<Source>()
  const active = useRef<{ controller: AbortController; thread: string; turn: string } | null>(null)
  const log = useRef<HTMLDivElement>(null)
  const client = useQueryClient()
  const threads = useQuery({
    queryKey: ['chat-threads', scope, page], retry: false, gcTime: 0,
    queryFn: ({ signal }) => pageOf<Thread>(conversations, page, signal),
  })
  const history = useQuery({
    queryKey: ['chat-history', scope, id, historyPage], retry: false, gcTime: 0, enabled: !!id && !pending,
    queryFn: async ({ signal }) => {
      const data = await pageOf<ChatMessage>(messages(id), historyPage ?? 0, signal)
      return historyPage === undefined && data.totalPages > 1
        ? pageOf<ChatMessage>(messages(id), data.totalPages - 1, signal) : data
    },
    refetchInterval: query => query.state.data?.content.some(m => m.status === 'STREAMING') ? 3000 : false,
  })
  useEffect(() => {
    if (log.current) log.current.scrollTop = log.current.scrollHeight
  }, [partial, history.data, pending])
  useEffect(() => () => { active.current?.controller.abort(); active.current = null }, [])
  const [previousId, setPreviousId] = useState(id)
  if (previousId !== id) {
    setPreviousId(id)
    setRetry(undefined)
    setSource(undefined)
    setHistoryPage(undefined)
    setText('')
    if (pending?.thread !== id) setPending(undefined)
  }
  useEffect(() => {
    if (active.current && active.current.thread !== id) {
      active.current.controller.abort()
      active.current = null
    }
  }, [id])
  function open(next: string) {
    setParams(next ? { thread: next } : {})
    setText('')
    setRetry(undefined)
  }
  function stop() {
    const run = active.current
    if (!run) return
    run.controller.abort()
    if (run.thread) void api.delete(messages(run.thread) + '/' + run.turn + '/stream').catch(() => {})
  }
  async function send(input: SendMessage) {
    if (active.current) return
    const run = { controller: new AbortController(), thread: id, turn: input.clientMessageId }
    active.current = run
    const signal = run.controller.signal
    setRetry(undefined)
    setPending({ ...input, thread: id })
    setPartial('')
    setText('')
    setHistoryPage(undefined)
    try {
      if (!run.thread) {
        const { data } = await api.post<Thread>(conversations, {}, { signal })
        if (signal.aborted) return
        run.thread = data.id
        setPending({ ...input, thread: data.id })
        setParams({ thread: data.id }, { replace: true })
      }
      await sendTurn(run.thread, input, signal, event => {
        if (event.event === 'delta' && !signal.aborted) setPartial(previous => previous + event.text)
      })
    } catch {
      if (active.current === run) setRetry(input)
    } finally {
      if (active.current === run) {
        active.current = null
        setPending(undefined)
        setPartial('')
        setPage(0)
        void client.invalidateQueries({ queryKey: ['chat-history', scope, run.thread] })
        void client.invalidateQueries({ queryKey: ['chat-threads', scope] })
      }
    }
  }
  function submit(value: string) {
    if (!value.trim() || last?.status === 'STREAMING') return
    void send({ text: value.trim(), language: i18n.language.startsWith('km') ? 'km' : 'en', clientMessageId: crypto.randomUUID() })
  }
  const rows = history.data?.content ?? []
  const last = rows.at(-1)
  const failed = retry ?? (last && ['FAILED', 'INTERRUPTED'].includes(last.status)
    ? rows.find(m => m.role === 'USER' && m.clientMessageId === last.clientMessageId) : undefined)
  const suggestions = ['assistant.returns', manager ? 'assistant.stock' : 'assistant.promos', 'assistant.catalog']
  return <section className="mx-auto max-w-5xl space-y-4">
    <header className="flex flex-wrap items-center justify-between gap-2">
      <h1 className="text-2xl font-bold">{t('assistant.title')}</h1>
      <Button variant="secondary" onClick={() => setMemory(true)}>{t('memory.title')}</Button>
    </header>
    <div className="grid overflow-hidden rounded-2xl border border-gray-200 bg-white shadow-sm md:grid-cols-[14rem_minmax(0,1fr)]">
      <aside className="min-w-0 border-b border-gray-200 bg-gray-50 p-3 md:border-r md:border-b-0">
        <Button className="w-full" disabled={!!pending} onClick={() => open('')}>＋ {t('assistant.new')}</Button>
        <nav aria-label={t('assistant.history')} className="mt-3 flex gap-1 overflow-auto md:max-h-[55vh] md:flex-col">
          {threads.data?.content.map(c => <button key={c.id} disabled={!!pending} aria-current={id === c.id}
            className="shrink-0 cursor-pointer truncate rounded-lg px-3 py-2 text-left text-sm hover:bg-gray-100 aria-current:bg-emerald-100 aria-current:text-emerald-900"
            onClick={() => open(c.id)}>{c.title || t('assistant.thread') + ' · ' + c.id.slice(0, 8)}</button>)}
        </nav>
        <Pagination page={page} totalPages={threads.data?.totalPages ?? 0} onChange={setPage} />
      </aside>
      <div className="flex min-w-0 flex-col">
        <div ref={log} role="log" aria-label={t('assistant.history')} className="h-[49dvh] space-y-4 overflow-y-auto p-4 [overflow-wrap:anywhere] md:h-[57vh] md:p-6">
          {(threads.isError || history.isError) && <p role="alert">{t('assistant.error')}</p>}
          {!id && !pending && <div className="mx-auto mt-8 max-w-lg space-y-5 text-center">
            <div aria-hidden className="mx-auto grid size-12 place-items-center rounded-2xl bg-emerald-100 text-2xl text-emerald-800">✦</div>
            <h2 className="text-xl font-semibold">{t('assistant.welcome')}</h2>
            <p className="text-sm text-gray-600">{t('assistant.intro')}</p>
            <div className="flex flex-wrap justify-center gap-2">{suggestions.map(key =>
              <button key={key} className="cursor-pointer rounded-full border border-emerald-200 px-4 py-2 text-sm text-emerald-800 hover:bg-emerald-50"
                onClick={() => submit(t(key))}>{t(key)}</button>)}</div>
          </div>}
          {history.data && !pending && <Pagination page={history.data.page} totalPages={history.data.totalPages} onChange={setHistoryPage} />}
          {!history.isError && rows.map(m => <article key={m.id} className={m.role === 'USER' ? 'ml-auto w-fit max-w-[90%] rounded-2xl rounded-br-sm bg-emerald-800 px-4 py-2 text-white' : 'space-y-2'}>
            <span className="sr-only">{t(m.role === 'USER' ? 'assistant.you' : 'assistant.title')}</span>
            <p className="whitespace-pre-wrap leading-7">{m.text || t(m.status === 'STREAMING' ? 'assistant.wait' : m.status === 'COMPLETED' ? 'assistant.hidden' : 'assistant.interrupted')}</p>
            {m.citations.map((c, i) => <button key={i} className="mr-2 cursor-pointer rounded-lg bg-emerald-50 px-3 py-1 text-left text-sm text-emerald-900 underline"
              onClick={() => setSource({ path: messages(id) + '/' + m.id + '/citations/' + c.chunkIndex, citation: c })}>
              [{i + 1}] {c.title} · {t('assistant.page')} {c.page}</button>)}
            {manager && m.proposal && <Approval key={m.proposal.actionId + m.proposal.status} proposal={m.proposal} scope={scope} />}
          </article>)}
          {pending && <><p className="ml-auto w-fit rounded-2xl bg-emerald-800 px-4 py-2 text-white">{pending.text}</p>
            <p className="whitespace-pre-wrap">{partial || t('assistant.wait')}</p></>}
          {!pending && failed && !history.isFetching && last?.status !== 'STREAMING' &&
            !(last?.status === 'COMPLETED' && last.clientMessageId === failed.clientMessageId) &&
            <div role="alert" className="space-y-2"><p>{t('assistant.failed')}</p>
              <Button variant="secondary" onClick={() => void send({ text: failed.text, language: failed.language, clientMessageId: failed.clientMessageId })}>{t('assistant.retry')}</Button></div>}
        </div>
        <form className="border-t border-gray-100 p-3" onSubmit={e => { e.preventDefault(); submit(text) }}>
          <div className="flex items-end gap-2">
            <Textarea rows={2} maxLength={4000} value={text} aria-label={t('assistant.ask')} placeholder={t('assistant.ask')}
              onChange={e => setText(e.target.value)} onKeyDown={e => {
                if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) { e.preventDefault(); if (!pending) e.currentTarget.form?.requestSubmit() }
              }} />
            {pending ? <Button variant="secondary" onClick={stop}>{t('assistant.stop')}</Button>
              : <Button type="submit" disabled={!text.trim() || last?.status === 'STREAMING'}>{t('assistant.send')}</Button>}
          </div>
          <p className="mt-2 text-xs text-gray-500">{t('assistant.privacy')}</p>
        </form>
      </div>
    </div>
    <Dialog open={memory} footer={<Button onClick={() => setMemory(false)}>{t('assistant.close')}</Button>} title={t('memory.title')} onClose={() => setMemory(false)}>{memory && <MemoryPanel scope={scope} />}</Dialog>
    <Dialog open={!!source} footer={<Button onClick={() => setSource(undefined)}>{t('assistant.close')}</Button>} title={source?.citation.title} onClose={() => setSource(undefined)}>{source && <Excerpt source={source} scope={scope} />}</Dialog>
  </section>
}
