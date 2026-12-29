import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { api } from '@/api/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { PurchaseApprovalsPage, ReviewCard } from './PurchaseApprovalsPage'

vi.mock('@/api/client', () => ({ api: { get: vi.fn(), post: vi.fn() } }))
vi.mock('@/lib/auth', () => ({ useAuthState: () => ({ user: { publicId: 'manager' } }) }))
const review = {
  supplier: 'Farm', products: { rice: 'Rice' },
  proposal: { actionId: 'proposal', status: 'WAITING' as const, expiresAt: '2030-01-01T10:00:00Z', poNo: null,
    draft: { supplierId: 'farm', items: [{ productId: 'rice', quantity: 5 }] } },
}
afterEach(() => { vi.restoreAllMocks(); vi.clearAllMocks() })

it('requires the exact private cost and a separate confirmation before committing', async () => {
  const decided = vi.fn()
  const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true)
  vi.mocked(api.post).mockResolvedValue({ data: { ...review.proposal, status: 'CONFIRMED', poNo: 'PO1' } })
  render(<ReviewCard review={review} decided={decided} />)
  const button = screen.getByRole('button', { name: 'Confirm purchase' })
  const cost = screen.getByLabelText('Unit cost (USD)')
  expect(button).toBeDisabled()
  fireEvent.change(cost, { target: { value: '2.501' } })
  expect(button).toBeDisabled()
  fireEvent.change(cost, { target: { value: '2.50' } })
  expect(screen.getByText(/Order total/)).toHaveTextContent('$12.50')
  fireEvent.click(button)
  expect(confirm).toHaveBeenCalledWith(expect.stringContaining('Farm'))
  expect(api.post).not.toHaveBeenCalled()
  fireEvent.click(button)
  await waitFor(() => expect(decided).toHaveBeenCalledWith(expect.objectContaining({ poNo: 'PO1' })))
  expect(api.post).toHaveBeenCalledWith('/chat/actions/proposal/confirm', { costs: [{ productId: 'rice', unitCost: '2.50' }] })
  expect(cost).toHaveValue('')
})

it('rejects without sending typed prices', async () => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  vi.mocked(api.post).mockResolvedValue({ data: { ...review.proposal, status: 'REJECTED' } })
  const decided = vi.fn()
  render(<ReviewCard review={review} decided={decided} />)
  fireEvent.change(screen.getByLabelText('Unit cost (USD)'), { target: { value: '88' } })
  fireEvent.click(screen.getByRole('button', { name: 'Reject' }))
  await waitFor(() => expect(decided).toHaveBeenCalled())
  expect(api.post).toHaveBeenCalledWith('/chat/actions/proposal/reject', {})
})

it('prepares a price-free draft from selected public IDs and refreshes the queue', async () => {
  vi.mocked(api.get).mockImplementation(async (url, config) => ({
    data: url === '/chat/actions' ? [] : (config?.params as { kind: string } | undefined)?.kind === 'supplier'
      ? [{ id: 'farm', name: 'Farm' }] : [{ id: 'rice', name: 'Rice' }],
  }))
  vi.mocked(api.post).mockResolvedValueOnce({ data: { id: 'chat' } })
    .mockResolvedValueOnce({ data: 'event:proposal\ndata:{}\n\n' })
  render(<QueryClientProvider client={new QueryClient()}><PurchaseApprovalsPage /></QueryClientProvider>)
  await screen.findByRole('option', { name: 'Farm' })
  await screen.findByRole('option', { name: 'Rice' })
  fireEvent.change(screen.getByRole('combobox', { name: 'Supplier' }), { target: { value: 'farm' } })
  fireEvent.change(screen.getByRole('combobox', { name: 'Product' }), { target: { value: 'rice' } })
  fireEvent.change(screen.getByLabelText('Quantity'), { target: { value: '5' } })
  fireEvent.click(screen.getByRole('button', { name: 'Prepare for review' }))
  await waitFor(() => expect(api.post).toHaveBeenCalledWith('/chat/conversations/chat/messages', {
    text: 'propose purchase farm rice 5', language: 'en', clientMessageId: expect.any(String),
  }, expect.anything()))
  expect(vi.mocked(api.get).mock.calls.filter(([url]) => url === '/chat/actions')).toHaveLength(2)
})
