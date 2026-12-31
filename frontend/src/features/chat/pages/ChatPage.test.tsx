import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useAuthState } from '@/lib/auth'
import { api } from '@/api/client'
import { sendTurn } from '@/api/chat'
import { ChatPage } from './ChatPage'
import { DocumentsPage } from './DocumentsPage'

vi.mock('@/lib/auth', () => ({ DASHBOARD_ROLES: ['MANAGER','ADMIN'], useAuthState: vi.fn() }))
vi.mock('@/api/client', () => ({ api: { get: vi.fn(), post: vi.fn(), delete: vi.fn(), put: vi.fn(), patch: vi.fn() } }))
vi.mock('@/api/chat', async original => ({ ...await original<typeof import('@/api/chat')>(), sendTurn: vi.fn() }))
const id = '00000000-0000-4000-8000-000000000011'
const page = (content: unknown[]) => ({ data: { content, totalPages: 1, totalElements: content.length, page: 0 } })
function user(role = 'CUSTOMER') {
  vi.mocked(useAuthState).mockReturnValue({ user: { publicId: 'me', role } } as ReturnType<typeof useAuthState>)
}
function show(node: React.ReactNode, path = '/chat') {
  return render(<QueryClientProvider client={new QueryClient()}><MemoryRouter initialEntries={[path]}>{node}</MemoryRouter></QueryClientProvider>)
}
afterEach(() => { vi.restoreAllMocks(); vi.resetAllMocks() })
it('opens an authorized citation from saved history', async () => {
  user()
  vi.mocked(api.get).mockImplementation(async url => {
    if (url.endsWith('/messages')) return page([{ id: 'msg', role: 'ASSISTANT', status: 'COMPLETED', text: 'Seven days',
      citations: [{ documentId: 'doc', title: 'Terms', page: 2, chunkIndex: 3 }] }])
    if (url.endsWith('/citations/3')) return { data: { text: 'Original excerpt' } }
    return page([])
  })
  show(<ChatPage />, '/chat?thread=' + id)
  fireEvent.click(await screen.findByRole('button', { name: /Terms/ }))
  expect(await screen.findByText('Original excerpt')).toBeInTheDocument()
  expect(api.get).toHaveBeenCalledWith('/chat/conversations/' + id + '/messages/msg/citations/3', expect.objectContaining({ params: { documentId: 'doc' } }))
})
it('starts a chat, streams partial text and cancels the server turn', async () => {
  user()
  vi.mocked(api.get).mockResolvedValue(page([]))
  vi.mocked(api.delete).mockResolvedValue({ data: {} })
  vi.mocked(api.post).mockResolvedValue({ data: { id } })
  vi.mocked(sendTurn).mockImplementation((_, input, signal, emit) => new Promise((_, reject) => {
    emit({ event: 'delta', turnId: input.clientMessageId, seq: 2, text: 'Searching' })
    signal.addEventListener('abort', () => reject(new Error('stopped')))
  }))
  show(<ChatPage />)
  fireEvent.click(screen.getByText('Find rice'))
  expect(await screen.findByText('Searching')).toBeInTheDocument()
  fireEvent.click(screen.getByText('Stop'))
  await waitFor(() => expect(api.delete).toHaveBeenCalledWith(expect.stringMatching(/messages\/.+\/stream$/)))
  expect(vi.mocked(sendTurn).mock.calls[0][2].aborted).toBe(true)
})
it('forgets a saved brand and reloads the memory list', async () => {
  user()
  let saved = true
  vi.mocked(api.get).mockImplementation(async url => url.endsWith('/consent') ? { data: { enabled: true, available: true } }
    : page(url.endsWith('/items') && saved ? [{ id: 'brand', kind: 'BRAND', value: 'Dell', revision: 1, expiresAt: '2030-01-01' }] : []))
  vi.mocked(api.delete).mockImplementation(async () => { saved = false; return { data: {} } })
  show(<ChatPage />)
  fireEvent.click(screen.getByText('Chat memory'))
  fireEvent.click(await screen.findByText('Forget'))
  expect(await screen.findByText('No saved memories.')).toBeInTheDocument()
  expect(api.delete).toHaveBeenCalledWith('/chat/memory/items/brand')
})
it('keeps document actions out of manager sessions', () => {
  user('MANAGER')
  show(<DocumentsPage />)
  expect(api.get).not.toHaveBeenCalled()
})
it('uploads a public PDF for indexing', async () => {
  user('ADMIN')
  vi.mocked(api.get).mockResolvedValue(page([]))
  vi.mocked(api.post).mockResolvedValue({ data: {} })
  show(<DocumentsPage />)
  await userEvent.upload(screen.getByLabelText('Upload policy'), new File(['pdf'], 'test.pdf', { type: 'application/pdf' }))
  fireEvent.click(screen.getByRole('button', { name: 'Upload policy' }))
  expect(await screen.findByText('Upload accepted for indexing.')).toBeInTheDocument()
  expect((vi.mocked(api.post).mock.calls[0][1] as FormData).get('audience')).toBe('PUBLIC')
})
it('retries an interrupted saved message with the same id and language', async () => {
  user()
  vi.mocked(api.get).mockImplementation(async url => url.endsWith('/messages') ? page([
    { id: 'q', role: 'USER', clientMessageId: 'same', language: 'km', text: 'សួស្តី', status: 'COMPLETED', citations: [] },
    { id: 'a', role: 'ASSISTANT', clientMessageId: 'same', text: '', status: 'INTERRUPTED', citations: [] },
  ]) : page([]))
  vi.mocked(sendTurn).mockResolvedValue(undefined)
  show(<ChatPage />, '/chat?thread=' + id)
  fireEvent.click(await screen.findByText('Retry'))
  await waitFor(() => expect(sendTurn).toHaveBeenCalledWith(id, { clientMessageId: 'same', text: 'សួស្តី', language: 'km' },
    expect.anything(), expect.anything()))
})
it('revokes memory and hides the saved controls', async () => {
  user()
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  let enabled = true
  vi.mocked(api.get).mockImplementation(async url => url.endsWith('/consent') ? { data: { enabled, available: true } } : page([]))
  vi.mocked(api.put).mockImplementation(async () => { enabled = false; return { data: {} } })
  show(<ChatPage />)
  fireEvent.click(screen.getByText('Chat memory'))
  fireEvent.click(await screen.findByText('Turn off and forget'))
  expect(await screen.findByText('Enable memory')).toBeInTheDocument()
  expect(api.put).toHaveBeenCalledWith('/chat/memory/consent', { enabled: false })
})
