import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api } from '@/api/client'
import { Button, Card, Input, Select } from '@/components/ui'
import { useAuthState } from '@/lib/auth'
import type { Proposal } from '@/types/chat'

interface Option { id: string; name: string }
interface Review { proposal: Proposal; supplier: string; products: Record<string, string> }
const path = '/chat/actions'

function Picker({ kind, owner, value, change }: {
  kind: 'supplier' | 'product'; owner: string; value: string; change: (id: string) => void
}) {
  const { t } = useTranslation()
  const [q, setQ] = useState('')
  const options = useQuery({
    queryKey: ['approval-options', owner, kind, q],
    queryFn: async () => (await api.get<Option[]>(path + '/choices', { params: { kind, q } })).data,
    gcTime: 0, retry: false,
  })
  const label = t('approvals.' + kind)
  return <div className="space-y-2">
    <label className="block text-sm font-medium">{label}
      <Input className="mt-1" maxLength={100} type="search" placeholder={t('approvals.search')}
        value={q} onChange={e => { change(''); setQ(e.target.value) }} />
    </label>
    <Select required aria-label={label} value={value} onChange={e => change(e.target.value)}>
      <option value="">{t('approvals.pick')}</option>
      {options.data?.map(o => <option key={o.id} value={o.id}>{o.name}</option>)}
    </Select>
    {options.isError && <p role="alert">{t('approvals.error')}</p>}
  </div>
}

function ProposalForm({ owner, refresh }: { owner: string; refresh: () => void }) {
  const { t, i18n } = useTranslation()
  const [supplier, setSupplier] = useState('')
  const [product, setProduct] = useState('')
  const [quantity, setQuantity] = useState('1')
  const [busy, setBusy] = useState(false)
  const [failed, setFailed] = useState(false)
  async function create() {
    if (busy) return
    setBusy(true)
    setFailed(false)
    try {
      const { data } = await api.post<{ id: string }>('/chat/conversations', {})
      const response = await api.post<string>('/chat/conversations/' + data.id + '/messages', {
        clientMessageId: crypto.randomUUID(), language: i18n.language === 'km' ? 'km' : 'en',
        text: ['propose purchase', supplier, product, quantity].join(' '),
      }, { responseType: 'text', headers: { Accept: 'text/event-stream' } })
      if (!/^event:\s*proposal\s*$/m.test(response.data)) throw new Error('Proposal unavailable')
      setProduct('')
      setQuantity('1')
    } catch { setFailed(true) }
    finally { refresh(); setBusy(false) }
  }
  return <Card>
    <h2 className="font-semibold">{t('approvals.new')}</h2>
    <form onSubmit={e => { e.preventDefault(); void create() }}>
      <fieldset disabled={busy} className="mt-4 grid gap-3 md:grid-cols-[1fr_1fr_8rem]">
        <Picker kind="supplier" owner={owner} value={supplier} change={setSupplier} />
        <Picker kind="product" owner={owner} value={product} change={setProduct} />
        <label className="text-sm font-medium">{t('approvals.quantity')}
          <Input className="mt-1" required type="number" min="1" max="1000000" step="1"
            value={quantity} onChange={e => setQuantity(e.target.value)} />
        </label>
      </fieldset>
      <Button className="mt-4" type="submit" loading={busy}>{t('approvals.prepare')}</Button>
      {failed && <p role="alert">{t('approvals.error')}</p>}
    </form>
  </Card>
}

export function ReviewCard({ review, decided }: { review: Review; decided: (result: Proposal) => void }) {
  const { t, i18n } = useTranslation()
  const { proposal, supplier, products } = review
  const [prices, setPrices] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)
  const [failed, setFailed] = useState(false)
  const lines = proposal.draft.items
  const valid = lines.every(l => /^\d{1,10}(\.\d{1,2})?$/.test(prices[l.productId] ?? ''))
  const cents = valid ? lines.reduce((sum, l) => sum + Math.round(Number(prices[l.productId]) * 100) * l.quantity, 0) : 0
  const total = (cents / 100).toFixed(2)
  async function decide(confirm: boolean) {
    if (busy || (confirm && (!valid || cents > 999999999999))) return
    if (!window.confirm(confirm ? t('approvals.check', { supplier, total }) : t('approvals.rejectCheck'))) return
    setBusy(true)
    setFailed(false)
    try {
      const body = confirm ? { costs: lines.map(({ productId }) => ({ productId, unitCost: prices[productId] })) } : {}
      const { data } = await api.post<Proposal>(path + '/' + proposal.actionId + (confirm ? '/confirm' : '/reject'), body)
      setPrices({})
      decided(data)
    } catch { setFailed(true) }
    finally { setBusy(false) }
  }
  return <Card className="space-y-4">
    <h3 className="font-semibold">{supplier}</h3>
    <p className="text-sm text-gray-600">{t('approvals.expires')} {new Date(proposal.expiresAt).toLocaleString(i18n.language)}</p>
    {lines.map(l => <div key={l.productId} className="grid items-center gap-2 sm:grid-cols-[1fr_12rem]">
      <div><strong>{products[l.productId]}</strong> × {l.quantity}
        <p className="break-all text-xs text-gray-500">{l.productId}</p></div>
      <label className="text-sm">{t('approvals.cost')}
        <Input autoComplete="off" inputMode="decimal" disabled={busy} maxLength={13}
          value={prices[l.productId] ?? ''} onChange={e => setPrices({ ...prices, [l.productId]: e.target.value })} />
      </label>
    </div>)}
    <p className="font-medium">{t('approvals.total')} {valid ? '$' + total : '—'}</p>
    <div className="flex flex-wrap gap-3">
      <Button disabled={!valid || cents > 999999999999 || busy} onClick={() => void decide(true)}>{t('approvals.confirm')}</Button>
      <Button variant="secondary" disabled={busy} onClick={() => void decide(false)}>{t('approvals.reject')}</Button>
    </div>
    {failed && <p role="alert">{t('approvals.error')}</p>}
  </Card>
}

export function PurchaseApprovalsPage() {
  const { user } = useAuthState()
  return user ? <Approvals key={user.publicId} owner={user.publicId} /> : null
}

function Approvals({ owner }: { owner: string }) {
  const { t } = useTranslation()
  const [result, setResult] = useState<Proposal>()
  const queue = useQuery({
    queryKey: ['purchase-approvals', owner],
    queryFn: async () => (await api.get<Review[]>(path)).data,
    gcTime: 0, retry: false, refetchInterval: 30000,
  })
  return <section className="mx-auto max-w-4xl space-y-5">
    <h1 className="text-2xl font-semibold">{t('approvals.title')}</h1>
    <p className="text-sm text-gray-600">{t('approvals.help')}</p>
    {queue.isError ? <p role="alert">{t('approvals.error')}</p> : queue.data && <>
      <ProposalForm owner={owner} refresh={() => void queue.refetch()} />
      {result && <p role="status">{t('approvals.' + result.status)} {result.poNo}</p>}
      <div className="flex items-center justify-between"><h2 className="font-medium">{t('approvals.waiting')}</h2>
        <Button variant="ghost" onClick={() => void queue.refetch()}>{t('approvals.refresh')}</Button></div>
      {queue.data.length === 0 && <p>{t('approvals.empty')}</p>}
      {queue.data.map(review => <ReviewCard key={review.proposal.actionId} review={review}
        decided={p => { setResult(p); void queue.refetch() }} />)}
    </>}
  </section>
}
