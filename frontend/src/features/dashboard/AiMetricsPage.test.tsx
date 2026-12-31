import { fireEvent, screen } from '@testing-library/react'
import { useRoutes } from 'react-router-dom'
import { afterEach, expect, it, vi } from 'vitest'
import { api } from '@/api/client'
import { router } from '@/app/router'
import i18n from '@/i18n'
import { clearAuth } from '@/lib/auth'
import { renderWithProviders, signInAs } from '@/test/render'
import type { AiReport, UsageSummary } from '@/api/aiMetrics'

const sample: UsageSummary = {
  name: 'DEFAULT', requests: 10, successes: 8, failures: 1, blocked: 1, limited: 1,
  input: 200, cached: null, output: 4, spend: 0.000519, held: 0.02,
  unknown: 1, unreserved: 0, p50: 50, p95: 3100, p99: 4100,
}
const report: AiReport = {
  asOf: '2026-12-29T00:30:00Z', dailyLimit: 0.025, remaining: 0.004481,
  today: sample, routes: [sample], models: [{ ...sample, name: 'model-a' }],
  cohorts: [{ ...sample, name: 'CONTROL' }], days: [{ date: '2026-12-29', spend: 0.000519, unknown: 1 }],
  cache: { referenceHits: 3, referenceMisses: 1, vectorHits: 0, vectorMisses: 0 },
  providerCache: { hits: 2, misses: 3, unknown: 4 },
  thresholds: { budgetPercent: 80, failurePercent: 5, providerP95Ms: 3000 },
}

function Routes() {
  return useRoutes([...router.routes.filter(route => route.path === '/admin'),
    { path: '/', element: <p>Shop</p> }, { path: '/login', element: <p>Login</p> }])
}

afterEach(async () => {
  vi.restoreAllMocks()
  clearAuth()
  await i18n.changeLanguage('en')
})

it.each(['MANAGER', 'STAFF', 'CUSTOMER', null] as const)('blocks %s without requesting data', async role => {
  const get = vi.spyOn(api, 'get')
  if (role) signInAs(role)
  renderWithProviders(<Routes />, { route: '/admin/ai-metrics' })
  expect(await screen.findByText(role ? 'Shop' : 'Login')).toBeVisible()
  expect(get).not.toHaveBeenCalled()
})

it('renders admin costs, cache counters, warnings and experiment groups with Khmer support', async () => {
  signInAs('ADMIN')
  const get = vi.spyOn(api, 'get').mockImplementation(async () => ({ data: report }))
  renderWithProviders(<Routes />, { route: '/admin/ai-metrics' })
  expect(await screen.findByText('CONTROL')).toBeVisible()
  expect(get).toHaveBeenCalledWith('/admin/ai/metrics')
  expect(screen.getByText('$0.000519')).toBeVisible()
  expect(screen.getByText('75.0%')).toBeVisible()
  expect(screen.getByText('40.0%')).toBeVisible()
  expect(screen.getByText('2 hits · 3 misses · 4 unknown')).toBeVisible()
  expect(screen.getByRole('alert')).toHaveTextContent('3000 ms')
  expect(screen.getByRole('alert')).toHaveTextContent('80%')
  expect(screen.getByRole('alert')).toHaveTextContent('5%')
  expect(screen.getByRole('alert')).toHaveTextContent('partial')
  await i18n.changeLanguage('km')
  expect(await screen.findByRole('heading', { name: 'ការប្រើប្រាស់ AI' })).toBeVisible()
})

it('hides stale values after denied refresh', async () => {
  signInAs('ADMIN')
  const get = vi.spyOn(api, 'get').mockImplementation(async () => ({ data: report }))
  renderWithProviders(<Routes />, { route: '/admin/ai-metrics' })
  expect(await screen.findByText('model-a')).toBeVisible()
  get.mockRejectedValueOnce(new Error('private'))
  fireEvent.click(screen.getByRole('button', { name: 'Refresh' }))
  expect(await screen.findByText(/unavailable/)).toBeVisible()
  expect(screen.queryByText('model-a')).toBeNull()
  expect(screen.queryByText('private')).toBeNull()
})

it.each([[0.022, true], [0.022000001, false]] as const)(
  'handles the exact budget threshold with %s remaining',
  async (remaining, expected) => {
    signInAs('ADMIN')
    const today = { ...sample, held: 0, spend: 0.11 - remaining, unknown: 0 }
    vi.spyOn(api, 'get').mockResolvedValue({ data: { ...report, today, dailyLimit: 0.11, remaining } })
    renderWithProviders(<Routes />, { route: '/admin/ai-metrics' })
    expect(await screen.findByText('model-a')).toBeVisible()
    expect(screen.getByRole('alert').textContent?.includes('80%')).toBe(expected)
  },
)
