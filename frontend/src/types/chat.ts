import type { ErrorResponse } from './api'

export interface SendMessage {
  clientMessageId: string
  text: string
  language: 'en' | 'km'
}

export interface Citation {
  documentId: string
  chunkIndex: number
  title: string
  page: number
}

export interface Proposal {
  actionId: string
  draft: { supplierId: string; items: { productId: string; quantity: number }[] }
  status: 'WAITING' | 'CONFIRMED' | 'REJECTED' | 'EXPIRED'
  expiresAt: string
  poNo: string | null
}

export type ChatEvent = { turnId: string; seq: number } & (
  | { event: 'start' }
  | { event: 'delta'; text: string }
  | { event: 'citation'; citation: Citation }
  | { event: 'proposal'; proposal: Proposal }
  | { event: 'done' }
  | { event: 'error'; error: ErrorResponse }
)

export interface Thread { id: string; title: string }
export interface ChatMessage {
  id: string
  clientMessageId: string
  role: 'USER' | 'ASSISTANT'
  language: SendMessage['language']
  status: 'STREAMING' | 'FAILED' | 'INTERRUPTED' | 'COMPLETED'
  text: string
  citations: Citation[]
  proposal: Proposal | null
}
