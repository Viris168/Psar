import { api } from '@/api/client'

export interface UsageSummary {
  name: string
  requests: number
  successes: number
  failures: number
  blocked: number
  limited: number
  input: number
  cached: number | null
  output: number
  spend: number
  held: number
  unknown: number
  unreserved: number
  p50: number | null
  p95: number | null
  p99: number | null
}

export interface AiReport {
  asOf: string
  dailyLimit: number | null
  remaining: number | null
  today: UsageSummary
  routes: UsageSummary[]
  models: UsageSummary[]
  cohorts: UsageSummary[]
  days: { date: string; spend: number; unknown: number }[]
  cache: { referenceHits: number; referenceMisses: number; vectorHits: number; vectorMisses: number }
  providerCache?: { hits: number; misses: number; unknown: number }
  thresholds: { budgetPercent: number; failurePercent: number; providerP95Ms: number }
}

export async function fetchAiMetrics() {
  return (await api.get<AiReport>('/admin/ai/metrics')).data
}
