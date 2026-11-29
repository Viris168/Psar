import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, type RenderOptions } from '@testing-library/react'
import type { ReactElement, ReactNode } from 'react'
import { MemoryRouter } from 'react-router-dom'
import { ToastProvider } from '@/components/ui/Toast'
import { setUser } from '@/lib/auth'
import type { Me, Role } from '@/types/api'

export function testQueryClient(): QueryClient {
  return new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: Infinity }, mutations: { retry: false } } })
}

interface Options extends Omit<RenderOptions, 'wrapper'> {
  /** Initial URL, e.g. '/products/rice?x=1' */
  route?: string
  queryClient?: QueryClient
}

/**
 * Renders with TanStack Query, a MemoryRouter and toasts. For routes, render your own <Routes> inside `ui`.
 * Mock the API by mocking the src/api module: vi.mock('@/api/cart', () => ({ fetchCart: vi.fn() })).
 */
export function renderWithProviders(ui: ReactElement, { route = '/', queryClient = testQueryClient(), ...options }: Options = {}) {
  const Wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <MemoryRouter initialEntries={[route]}>{children}</MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>
  )
  return { queryClient, ...render(ui, { wrapper: Wrapper, ...options }) }
}

/** A logged-in user in the auth store (no tokens: mock the API). */
export function signInAs(role: Role, overrides: Partial<Me> = {}): Me {
  const me: Me = {
    publicId: '00000000-0000-0000-0000-000000000001',
    email: `${role.toLowerCase()}@psar.test`,
    role,
    emailVerified: true,
    fullName: `Test ${role.toLowerCase()}`,
    fullNameKh: null,
    gender: null,
    dateOfBirth: null,
    phone: null,
    avatarUrl: null,
    position: null,
    telegramChatId: null,
    language: 'EN',
    pointsBalance: 0,
    ...overrides,
  }
  setUser(me)
  return me
}
