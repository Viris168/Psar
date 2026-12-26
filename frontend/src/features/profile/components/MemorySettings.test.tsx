import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { api } from '@/api/client'
import { MemorySettings } from './MemorySettings'

vi.mock('@/api/client', () => ({ api: { get: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() } }))

it('keeps saved items private until consent, then allows review and revocation', async () => {
  let enabled = false
  vi.mocked(api.get).mockImplementation(async url => ({
    data: url.endsWith('/consent') ? { available: true, enabled } :
      { content: [{ id: 'a', kind: 'BRAND', value: 'Dell', revision: 1 }], totalPages: 1 },
  }))
  vi.mocked(api.put).mockImplementation(async (_url, body) => {
    enabled = (body as { enabled: boolean }).enabled
    return { data: { enabled, available: true } }
  })
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><MemorySettings owner="owner" /></QueryClientProvider>)
  const enable = await screen.findByText('Enable memory')
  expect(api.get).toHaveBeenCalledTimes(1)
  fireEvent.click(enable)
  expect(await screen.findByRole('combobox')).toHaveValue('Dell')
  fireEvent.click(screen.getByText('Turn off and forget'))
  await waitFor(() => expect(screen.queryByRole('combobox')).not.toBeInTheDocument())
  expect(api.put).toHaveBeenLastCalledWith('/chat/memory/consent', { enabled: false })
})
