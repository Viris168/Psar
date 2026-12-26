import type { ChatEvent } from '../types/chat'

const turnId = '00000000-0000-4000-8000-000000000011'
const partial = [
  { turnId, seq: 1, event: 'start' },
  { turnId, seq: 2, event: 'delta', text: 'បង្វិលទំនិញ' },
] satisfies ChatEvent[]

export const success = [
  ...partial,
  { turnId, seq: 3, event: 'delta', text: 'ក្នុងរយៈពេល ៧ ថ្ងៃ។' },
  { turnId, seq: 4, event: 'citation', citation: {
    documentId: '00000000-0000-4000-8000-000000000012', chunkIndex: 0, title: 'Demo returns', page: 1,
  } },
  { turnId, seq: 5, event: 'done' },
] satisfies ChatEvent[]

export const failure = [
  ...partial,
  { turnId, seq: 3, event: 'error', error: {
    code: 'AI_UNAVAILABLE', message: 'Try again', details: {}, timestamp: '1970-01-01T00:00:00Z',
  } },
] satisfies ChatEvent[]

export const purchase = [
  { turnId, seq: 1, event: 'start' },
  { turnId, seq: 2, event: 'proposal', proposal: {
    actionId: '00000000-0000-4000-8000-000000000013',
    draft: {
      supplierId: '00000000-0000-4000-8000-000000000014',
      items: [{ productId: '00000000-0000-4000-8000-000000000015', quantity: 5 }],
    },
    status: 'WAITING', expiresAt: '2027-01-01T00:15:00Z', poNo: null,
  } },
  { turnId, seq: 3, event: 'done' },
] satisfies ChatEvent[]

export function streamFixture(events: ChatEvent[], chunkSize = 1) {
  if (!Number.isSafeInteger(chunkSize) || chunkSize < 1) throw new RangeError('Invalid chunk size')
  const bytes = new TextEncoder().encode(events.map(({ event, ...data }) =>
    `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`).join(''))
  return new ReadableStream<Uint8Array>({
    start(controller) {
      for (let i = 0; i < bytes.length; i += chunkSize) controller.enqueue(bytes.slice(i, i + chunkSize))
      controller.close()
    },
  })
}
