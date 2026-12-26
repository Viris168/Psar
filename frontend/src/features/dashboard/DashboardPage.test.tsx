import { fireEvent, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useRoutes } from 'react-router-dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { api } from '@/api/client'
import { router } from '@/app/router'
import i18n from '@/i18n'
import { clearAuth } from '@/lib/auth'
import { renderWithProviders, signInAs } from '@/test/render'
import examples from '@/test/reportExamples.json'
import type { Role } from '@/types/api'
import type { ReportExamples } from '@/types/reports'

// Exercise the production admin route tree, with simple destinations for redirects.
function Routes() {
  return useRoutes([
    ...router.routes.filter(route => route.path === '/admin'),
    { path: '/', element: <p>Shop</p> },
    { path: '/login', element: <p>Login</p> },
  ])
}

const fixture = examples as ReportExamples
const sales = '/admin/reports/sales'
const products = '/admin/reports/top-products'
const province = '/admin/reports/by-province'
const delivery = '/admin/reports/by-delivery-type'
const stock = '/admin/inventory/low-stock'
let responses: Record<string, unknown>

beforeEach(() => {
  vi.setSystemTime(new Date('2024-01-31T17:01:00Z'))
  responses = {
    [sales]: fixture.sales, [products]: fixture.topProducts, [province]: fixture.byProvince,
    [delivery]: fixture.byDeliveryType, [stock]: fixture.lowStock,
    '/admin/orders': { ...fixture.topProducts, content: [], totalElements: 0 },
  }
  vi.spyOn(api, 'get').mockImplementation(async path => {
    const data = responses[path]
    if (data instanceof Error) throw data
    return { data: await data }
  })
})

afterEach(async () => {
  vi.restoreAllMocks()
  vi.useRealTimers()
  clearAuth()
  await i18n.changeLanguage('en')
})

function open(role: Role | null = 'MANAGER', route = '/admin/dashboard') {
  if (role) signInAs(role)
  else clearAuth()
  renderWithProviders(<Routes />, { route })
}

function apply(from: string, to: string) {
  fireEvent.change(screen.getByLabelText('From'), { target: { value: from } })
  fireEvent.change(screen.getByLabelText('To'), { target: { value: to } })
  fireEvent.click(screen.getByRole('button', { name: 'Apply dates' }))
}

it.each(['ADMIN', 'MANAGER'] as const)('allows %s direct access and shows dashboard alongside orders', async role => {
  open(role)
  expect(screen.getByRole('link', { name: 'Dashboard' })).toHaveAttribute('href', '/admin/dashboard')
  expect(screen.getByRole('link', { name: 'Orders' })).toHaveAttribute('href', '/admin/orders')
  expect(await screen.findByText('$20.50')).toBeVisible()
  expect(api.get).toHaveBeenCalledWith(sales, { params: { from: '2024-02-01', to: '2024-02-01', groupBy: 'DAY' } })
})

it.each(['STAFF', 'CUSTOMER', null] as const)('redirects %s without fetching dashboard data', async role => {
  open(role)
  expect(await screen.findByText(role ? 'Shop' : 'Login')).toBeVisible()
  expect(screen.queryByRole('link', { name: 'Dashboard' })).toBeNull()
  expect(api.get).not.toHaveBeenCalled()
})

it('keeps orders accessible to staff without dashboard navigation', async () => {
  open('STAFF', '/admin/orders')
  expect(await screen.findByRole('link', { name: 'Orders' })).toBeVisible()
  expect(screen.queryByRole('link', { name: 'Dashboard' })).toBeNull()
  expect(vi.mocked(api.get).mock.calls.map(([path]) => path)).toEqual(['/admin/orders'])
})

it('renders the M0 ranking, breakdowns, stock and accessible daily and monthly values', async () => {
  const user = userEvent.setup()
  open()
  const { from, to } = fixture.range
  apply(from, to)
  expect(await screen.findByText('$20.50')).toBeVisible()
  expect(screen.getByText('2', { selector: 'dd' })).toBeVisible()
  for (const path of [products, province, delivery]) {
    expect(api.get).toHaveBeenCalledWith(path, { params: { from, to, page: 0, size: 20 } })
  }
  const ranked = within(await screen.findByRole('table', { name: 'Top-selling products' })).getAllByRole('row')
  expect(ranked[1]).toHaveTextContent('1.B3')
  expect(ranked[2]).toHaveTextContent('2.A2')
  expect(screen.getByRole('row', { name: 'Phnom Penh 2' })).toBeVisible()
  expect(screen.getByRole('row', { name: 'Phnom Penh delivery 2' })).toBeVisible()
  expect(screen.getByRole('row', { name: /SKU-A 2 2/ })).toBeVisible()
  const slider = screen.getByRole('slider', { name: 'Sales trends' })
  expect(slider).toHaveAttribute('aria-valuetext', 'Jan 31, 2024, Revenue (USD) $12.50, Delivered orders 1')
  fireEvent.change(slider, { target: { value: '1' } })
  expect(slider).toHaveAttribute('aria-valuetext', 'Feb 1, 2024, Revenue (USD) $8.00, Delivered orders 1')
  await user.click(screen.getByText('Sales data table'))
  expect(screen.getByRole('row', { name: 'Jan 31, 2024 $12.50 1' })).toBeVisible()
  expect(screen.getByRole('row', { name: 'Feb 1, 2024 $8.00 1' })).toBeVisible()
  responses[sales] = { ...fixture.sales, buckets: fixture.sales.buckets.map(row => ({
    ...row, periodStart: row.periodStart.slice(0, 8) + '01',
  })) }
  screen.getByRole('button', { name: 'Monthly' }).focus()
  await user.keyboard('{Enter}')
  expect(api.get).toHaveBeenLastCalledWith(sales, { params: { from, to, groupBy: 'MONTH' } })
  expect(await screen.findByText('$20.50')).toBeVisible()
  await user.click(screen.getByText('Sales data table'))
  expect(screen.getByRole('row', { name: 'Jan 2024 $12.50 1' })).toBeVisible()
  expect(screen.getByRole('row', { name: 'Feb 2024 $8.00 1' })).toBeVisible()
})

it('rejects invalid ranges and accepts 366 inclusive days', async () => {
  open()
  await screen.findByText('$20.50')
  for (const [from, to] of [['', '2024-01-01'], ['2024-02-01', '2024-01-31'], ['2024-01-01', '2025-01-01']]) {
    apply(from, to)
    expect(screen.getByRole('alert')).toHaveTextContent('366')
    expect(api.get).toHaveBeenCalledTimes(5)
  }
  apply('2024-01-01', '2024-12-31')
  expect(await screen.findByText('$20.50')).toBeVisible()
  expect(api.get).toHaveBeenCalledTimes(9)
})

it('resets dated pages, hides previous sales during loading and refreshes stock independently', async () => {
  responses[products] = { ...fixture.topProducts, totalPages: 2 }
  open()
  await screen.findByText('$20.50')
  responses[products] = { ...fixture.topProducts, page: 1, totalPages: 2 }
  fireEvent.click(await screen.findByRole('button', { name: 'Next' }))
  expect(await screen.findByText('21.')).toBeVisible()
  expect(api.get).toHaveBeenLastCalledWith(products, { params: expect.objectContaining({ page: 1 }) })
  responses[products] = fixture.topProducts
  responses[sales] = new Promise(() => {})
  apply('2024-01-01', '2024-01-31')
  expect(await screen.findByText('1.')).toBeVisible()
  expect(screen.queryByText('$20.50')).toBeNull()
  expect(screen.getByRole('status')).toHaveTextContent('Loading')
  expect(screen.getByText('SKU-A')).toBeVisible()
  expect(vi.mocked(api.get).mock.calls.filter(([path]) => path === stock)).toEqual([[stock, { params: { page: 0, size: 20 } }]])
  responses[stock] = { ...fixture.lowStock, content: [], totalPages: 0 }
  fireEvent.click(screen.getByRole('button', { name: 'Refresh stock' }))
  expect(await screen.findByText('All products are above minimum stock.')).toBeVisible()
})

it('retries only failed sales and distinguishes failure from zero deliveries', async () => {
  responses[sales] = new Error()
  open()
  expect(await screen.findByRole('alert')).toHaveTextContent('Could not load this report.')
  expect(screen.queryByText('$0.00')).toBeNull()
  expect(screen.getByText('SKU-A')).toBeVisible()
  responses[sales] = { deliveredOrders: 0, revenueUsd: 0, buckets: [] }
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByText('$0.00')).toBeVisible()
  expect(screen.getByText('No delivered orders in this period.')).toBeVisible()
  expect(api.get).toHaveBeenCalledTimes(6)
})

it('localizes controls, table values, empty states and panel retries in Khmer', async () => {
  await i18n.changeLanguage('km')
  responses[products] = new Error()
  open('ADMIN')
  expect(screen.getByRole('heading', { name: 'ផ្ទាំងគ្រប់គ្រង' })).toBeVisible()
  expect(screen.getByRole('button', { name: 'ប្រចាំខែ' })).toBeVisible()
  expect(await screen.findByText('$20.50')).toBeVisible()
  expect(screen.getByRole('alert')).toHaveTextContent('មិនអាចទាញយករបាយការណ៍នេះបានទេ។')
  responses[products] = { ...fixture.topProducts, content: [] }
  fireEvent.click(within(screen.getByRole('alert')).getByRole('button'))
  expect(await screen.findByText(i18n.t('dashboard.noProducts'))).toBeVisible()
  fireEvent.click(screen.getByText('តារាងទិន្នន័យលក់'))
  expect(screen.getByRole('cell', { name: '$12.50' })).toBeVisible()
})

it('keeps the current stock page through range changes and recovers when replenishment removes it', async () => {
  responses[stock] = { ...fixture.lowStock, totalPages: 2 }
  open()
  await screen.findByText('SKU-A')
  responses[stock] = {
    ...fixture.lowStock, page: 1, totalPages: 2,
    content: [{ ...fixture.lowStock.content[0], sku: 'SKU-B' }],
  }
  fireEvent.click(screen.getByRole('button', { name: 'Next' }))
  expect(await screen.findByText('SKU-B')).toBeVisible()
  apply('2024-01-01', '2024-01-31')
  await screen.findByText('$20.50')
  expect(screen.getByText('SKU-B')).toBeVisible()
  responses[stock] = { ...fixture.lowStock, page: 1, content: [] }
  fireEvent.click(screen.getByRole('button', { name: 'Refresh stock' }))
  expect(api.get).toHaveBeenLastCalledWith(stock, { params: { page: 1, size: 20 } })
  responses[stock] = fixture.lowStock
  fireEvent.click(await screen.findByRole('button', { name: 'First page' }))
  expect(await screen.findByText('SKU-A')).toBeVisible()
})
