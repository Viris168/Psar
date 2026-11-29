import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { assignDriver, changeOrderStatus, fetchAdminOrder, refundAdminOrder, setTrackingNumber } from '@/api/adminOrders'
import { fetchDrivers } from '@/api/drivers'
import { AdminOrderDetailPage } from '@/features/admin/pages/AdminOrderDetailPage'
import { adminOrder, provinceOrder } from '@/features/admin/test/fixtures'
import { renderWithProviders, signInAs } from '@/test/render'
import type { AdminOrderDetail } from '@/types/adminOrders'
import type { Role } from '@/types/api'

vi.mock('@/api/adminOrders', () => ({
  fetchAdminOrder: vi.fn(),
  changeOrderStatus: vi.fn(),
  assignDriver: vi.fn(),
  setTrackingNumber: vi.fn(),
  cancelAdminOrder: vi.fn(),
  refundAdminOrder: vi.fn(),
}))
vi.mock('@/api/drivers', () => ({ fetchDrivers: vi.fn() }))

const DRIVER = { publicId: 'drv-1', fullName: 'Sok Driver', phone: '011222333', ordersOutForDelivery: 2 }

function renderPage(order: AdminOrderDetail, role: Role = 'STAFF') {
  signInAs(role)
  vi.mocked(fetchAdminOrder).mockResolvedValue(order)
  vi.mocked(fetchDrivers).mockResolvedValue([DRIVER])
  return renderWithProviders(
    <Routes>
      <Route path="/admin/orders/:publicId" element={<AdminOrderDetailPage />} />
    </Routes>,
    { route: `/admin/orders/${order.publicId}` },
  )
}

function conflict(message: string) {
  const headers = new AxiosHeaders()
  return new AxiosError('409', 'ERR_BAD_REQUEST', { headers }, null, {
    status: 409,
    statusText: 'Conflict',
    headers: {},
    config: { headers },
    data: { code: 'INVALID_STATUS', message, details: {}, timestamp: '' },
  })
}

describe('AdminOrderDetailPage', () => {
  beforeEach(() => vi.clearAllMocks())

  it('detail_paidCityOrder_assignsDriverAndRefreshesTimeline', async () => {
    const user = userEvent.setup()
    const order = adminOrder({ status: 'PAID', paymentMethod: 'KHQR', paymentStatus: 'SUCCESS' })
    renderPage(order)
    vi.mocked(assignDriver).mockResolvedValue({ ...order, assignedDriver: { publicId: 'drv-1', email: 'd@psar.test', fullName: 'Sok Driver' } })

    expect(await screen.findByRole('heading', { name: /Order PS-20261129-0001/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Mark as “Preparing”' })).toBeEnabled()
    expect(screen.queryByLabelText('Courier tracking number')).not.toBeInTheDocument()

    const select = await screen.findByLabelText('Assign a driver')
    await screen.findByRole('option', { name: /Sok Driver · 011222333 · 2 orders out/ })
    await user.selectOptions(select, 'drv-1')
    await user.click(screen.getByRole('button', { name: 'Save driver' }))

    expect(assignDriver).toHaveBeenCalledWith('order-1', 'drv-1')
    expect(await screen.findByLabelText('Change the driver')).toBeInTheDocument()
  })

  it('detail_processingProvinceWithoutTracking_handOverDisabledUntilSaved', async () => {
    const user = userEvent.setup()
    const order = provinceOrder({ status: 'PROCESSING' })
    renderPage(order)
    vi.mocked(setTrackingNumber).mockResolvedValue(provinceOrder({ status: 'PROCESSING' }, { trackingNo: 'JT-998' }))

    const handOver = await screen.findByRole('button', { name: 'Mark as “With the courier”' })
    expect(handOver).toBeDisabled()
    expect(screen.getByText('Enter the tracking number first.')).toBeInTheDocument()
    expect(screen.queryByLabelText(/driver/i)).not.toBeInTheDocument()

    await user.type(screen.getByLabelText('Courier tracking number'), 'JT-998')
    await user.click(screen.getByRole('button', { name: 'Save tracking number' }))

    expect(setTrackingNumber).toHaveBeenCalledWith('order-1', 'JT-998')
    await waitFor(() => expect(screen.getByRole('button', { name: 'Mark as “With the courier”' })).toBeEnabled())
  })

  it('detail_statusRefused_showsBackendMessage', async () => {
    const user = userEvent.setup()
    renderPage(adminOrder({ status: 'CONFIRMED' }))
    vi.mocked(changeOrderStatus).mockRejectedValue(conflict('Order PS-20261129-0001 can\'t move from CANCELLED to PROCESSING'))

    await user.click(await screen.findByRole('button', { name: 'Mark as “Preparing”' }))
    const dialog = screen.getByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: 'Mark as “Preparing”' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent("can't move from CANCELLED to PROCESSING")
  })

  it('detail_deliveredOrder_refundHiddenForStaff', async () => {
    renderPage(adminOrder({ status: 'DELIVERED' }), 'STAFF')

    expect(await screen.findByText('Nothing more to do for this order.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Refund' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Cancel order' })).not.toBeInTheDocument()
  })

  it('detail_deliveredOrder_managerRefundsWithReasonAndRestock', async () => {
    const user = userEvent.setup()
    const order = adminOrder({ status: 'DELIVERED' })
    renderPage(order, 'MANAGER')
    vi.mocked(refundAdminOrder).mockResolvedValue({ ...order, status: 'REFUNDED', paymentStatus: 'REFUNDED' })

    await user.click(await screen.findByRole('button', { name: 'Refund' }))
    const dialog = screen.getByRole('dialog')
    const confirm = within(dialog).getByRole('button', { name: 'Refund' })
    expect(confirm).toBeDisabled()

    await user.type(within(dialog).getByLabelText('Reason'), 'Rice bag was torn')
    await user.click(within(dialog).getByLabelText(/Put the items back in stock/))
    await user.click(confirm)

    expect(refundAdminOrder).toHaveBeenCalledWith('order-1', 'Rice bag was torn', true)
    expect(await screen.findAllByText('Refunded')).not.toHaveLength(0)
    expect(screen.queryByRole('button', { name: 'Refund' })).not.toBeInTheDocument()
  })
})
