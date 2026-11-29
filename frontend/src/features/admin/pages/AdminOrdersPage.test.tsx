import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fetchAdminOrders } from '@/api/adminOrders'
import { AdminOrdersPage } from '@/features/admin/pages/AdminOrdersPage'
import { listItem } from '@/features/admin/test/fixtures'
import { renderWithProviders, signInAs } from '@/test/render'

vi.mock('@/api/adminOrders', () => ({ fetchAdminOrders: vi.fn() }))

const page = (content = [listItem()]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 })

describe('AdminOrdersPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    signInAs('STAFF')
  })

  it('list_rendersOrdersWithDriverOrTracking', async () => {
    vi.mocked(fetchAdminOrders).mockResolvedValue(
      page([
        listItem({ assignedDriver: { publicId: 'drv-1', email: 'd@psar.test', fullName: 'Sok Driver' } }),
        listItem({ publicId: 'order-2', orderNo: 'PS-2', deliveryType: 'PROVINCE', paymentMethod: 'KHQR', status: 'HANDED_TO_COURIER', trackingNo: 'JT-1' }),
      ]),
    )
    renderWithProviders(<AdminOrdersPage />, { route: '/admin/orders' })

    expect(await screen.findByText('2 orders')).toBeInTheDocument()
    expect(screen.getAllByText('Sok Driver')).not.toHaveLength(0)
    expect(screen.getAllByText('JT-1')).not.toHaveLength(0)
    expect(screen.getAllByRole('link', { name: 'PS-2' })[0]).toHaveAttribute('href', '/admin/orders/order-2')
  })

  it('list_filters_sendStatusTypeSearchAndInclusiveDates', async () => {
    const user = userEvent.setup()
    vi.mocked(fetchAdminOrders).mockResolvedValue(page())
    renderWithProviders(<AdminOrdersPage />, { route: '/admin/orders?from=2026-11-01&to=2026-11-29' })
    await screen.findByText('1 order')

    await user.selectOptions(screen.getByLabelText('Status'), 'PROCESSING')
    await user.selectOptions(screen.getByLabelText('Delivery'), 'CITY')
    await user.type(screen.getByRole('searchbox'), '0123{Enter}')

    const last = vi.mocked(fetchAdminOrders).mock.lastCall?.[0]
    expect(last).toMatchObject({ status: 'PROCESSING', deliveryType: 'CITY', q: '0123', page: 0 })
    expect(new Date(last?.from ?? '').getTime()).toBe(new Date('2026-11-01T00:00:00').getTime())
    expect(new Date(last?.to ?? '').getTime()).toBe(new Date('2026-11-30T00:00:00').getTime())
  })

  it('list_noOrders_showsEmptyState', async () => {
    vi.mocked(fetchAdminOrders).mockResolvedValue(page([]))
    renderWithProviders(<AdminOrdersPage />, { route: '/admin/orders' })
    expect(await screen.findByText('No orders found')).toBeInTheDocument()
  })
})
