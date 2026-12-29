import { afterEach, expect, it, vi } from 'vitest'
import { readEvents, sendTurn } from './chat'
import { refreshAccessToken } from './client'
import { getAuthState } from '@/lib/auth'

vi.mock('./client', () => ({ api: { getUri: () => '/api/chat' }, refreshAccessToken: vi.fn() }))
vi.mock('@/lib/auth', () => ({ getAccessToken: () => 'test', getAuthState: vi.fn() }))
afterEach(() => { vi.resetAllMocks(); vi.unstubAllGlobals() })

function stream(value: string) {
  return new ReadableStream<Uint8Array>({ start(controller) {
    for (const byte of new TextEncoder().encode(value)) controller.enqueue(Uint8Array.of(byte))
    controller.close()
  } })
}
const start = 'event:start\r\ndata:{"seq":1,"turnId":"turn"}\r\n\r\n'
const delta = 'event: delta\ndata: {"seq":2,"turnId":"turn","text":"បង្វិលទំនិញ"}\n\n'
const done = 'event:done\ndata:{"seq":3,"turnId":"turn"}\n\n'
it('decodes Khmer one byte at a time across CRLF boundaries', async () => {
  const emit = vi.fn()
  await readEvents(stream(start + delta + done), 'turn', emit)
  expect(emit.mock.calls[1][0].text).toBe('បង្វិលទំនិញ')
  expect(emit).toHaveBeenCalledTimes(3)
})
it('rejects dropped, cross-turn and unfinished streams', async () => {
  for (const value of [start + done, start + delta, start + delta.replace('turn"', 'other"') + done])
    await expect(readEvents(stream(value), 'turn', vi.fn())).rejects.toThrow()
})
it('refreshes once and preserves the original message id', async () => {
  vi.mocked(getAuthState).mockReturnValue({ user: { publicId: 'a', role: 'CUSTOMER' } } as ReturnType<typeof getAuthState>)
  vi.mocked(refreshAccessToken).mockResolvedValue('new')
  const request = vi.fn().mockResolvedValueOnce({ status: 401 }).mockResolvedValueOnce({ ok: true, body: stream(start + delta + done) })
  vi.stubGlobal('fetch', request)
  await sendTurn('chat', { clientMessageId: 'turn', language: 'km', text: 'សួស្តី' }, new AbortController().signal, vi.fn())
  expect(request).toHaveBeenCalledTimes(2)
  expect(request.mock.calls[0][1].body).toBe(request.mock.calls[1][1].body)
})
it('does not replay a turn under a different account after refresh', async () => {
  const state = (publicId: string) => ({ user: { publicId, role: 'CUSTOMER' } } as ReturnType<typeof getAuthState>)
  vi.mocked(getAuthState).mockReturnValue(state('old'))
  vi.mocked(refreshAccessToken).mockImplementation(async () => {
    vi.mocked(getAuthState).mockReturnValue(state('new'))
    return 'new-token'
  })
  const request = vi.fn().mockResolvedValue({ status: 401 })
  vi.stubGlobal('fetch', request)
  await expect(sendTurn('chat', { clientMessageId: 'turn', language: 'en', text: 'hello' }, new AbortController().signal, vi.fn())).rejects.toThrow('Session changed')
  expect(request).toHaveBeenCalledTimes(1)
})
