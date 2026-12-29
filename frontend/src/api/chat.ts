import { api, refreshAccessToken } from '@/api/client'
import { getAccessToken, getAuthState } from '@/lib/auth'
import type { ChatEvent, SendMessage } from '@/types/chat'
import type { PageResponse } from '@/types/api'

export const conversations = '/chat/conversations'
export const messages = (id: string) => conversations + '/' + id + '/messages'

export async function pageOf<T>(path: string, page: number, signal: AbortSignal) {
  return (await api.get<PageResponse<T>>(path, { params: { page, size: 50 }, signal })).data
}

// Decode before splitting frames. Both a Khmer code point and the CRLF separator may span reads.
export async function readEvents(body: ReadableStream<Uint8Array>, turn: string, emit: (e: ChatEvent) => void) {
  const reader = body.getReader()
  const decoder = new TextDecoder('utf-8', { fatal: true })
  let buffer = ''
  let seq = 1
  try {
    while (true) {
      const part = await reader.read()
      buffer += decoder.decode(part.value, { stream: !part.done })
      const frames = buffer.split(/\r?\n\r?\n/)
      buffer = frames.pop()!
      for (const frame of frames) {
        const lines = frame.split(/\r?\n/)
        const event = lines.find(l => l.startsWith('event:'))?.slice(6).trim()
        const data = lines.filter(l => l.startsWith('data:')).map(l => l.slice(5)).join('\n')
        if (!data) continue
        const value: ChatEvent = { ...JSON.parse(data), event }
        if (!event || !['start', 'delta', 'citation', 'proposal', 'error', 'done'].includes(event)
          || value.turnId !== turn || value.seq !== seq || (seq === 1) !== (event === 'start')) {
          throw new Error('Unexpected chat frame')
        }
        seq++
        if (value.event === 'error') throw new Error(value.error.code)
        emit(value)
        if (value.event === 'done') return
      }
      if (part.done || buffer.length > 1_000_000) throw new Error('Incomplete chat stream')
    }
  } finally {
    await reader.cancel().catch(() => {})
  }
}

export async function sendTurn(id: string, input: SendMessage, signal: AbortSignal, emit: (e: ChatEvent) => void) {
  const owner = getAuthState().user
  const request = () => {
    const user = getAuthState().user
    if (!owner || user?.publicId !== owner.publicId || user.role !== owner.role || signal.aborted)
      throw new Error('Session changed')
    return fetch(api.getUri({ url: messages(id) }), {
      method: 'POST', body: JSON.stringify(input), signal,
      headers: { Authorization: 'Bearer ' + getAccessToken(), Accept: 'text/event-stream', 'Content-Type': 'application/json' },
    })
  }
  let response = await request()
  if (response.status === 401 && !signal.aborted && await refreshAccessToken()) response = await request()
  if (!response.ok || !response.body) throw new Error(String(response.status))
  await readEvents(response.body, input.clientMessageId, emit)
}
