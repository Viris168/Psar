import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { cancelMyOrder, fetchMyOrder } from '@/api/orders'
import { MyOrderDetailPage } from '@/features/orders/pages/MyOrderDetailPage'
import { renderWithProviders, signInAs } from '@/test/render'
import type { OrderDetail } from '@/types/account'
import type { OrderStatus, PaymentMethod } from '@/types/api'

vi.mock('@/api/orders', () => ({ fetchMyOrder: vi.fn(), cancelMyOrder: vi.fn() }))

const ID = '11111111-1111-4111-8111-111111111111'

function order(status: OrderStatus, paymentMethod: PaymentMethod = 'KHQR'): OrderDetail {
  return {
    publicId: ID,
    orderNo: 'PS-0001',
    status,
    paymentMethod,
    paymentStatus: status === 'PENDING_PAYMENT' ? 'PENDING' : 'SUCCESS',
    expiresAt: status === 'PENDING_PAYMENT' ? '2026-11-29T10:15:00Z' : null,
    note: null,
    createdAt: '2026-11-29T10:00:00Z',
    items: [{ productName: 'Jasmine rice 5 kg', sku: 'RICE-5', quantity: 2, freeQuantity: 0, unitPrice: 6.5, discountAmount: 0, lineTotal: 13 }],
    money: { subtotal: 13, productDiscount: 0, orderDiscount: 1, rewardDiscount: 0, deliveryFee: 1.5, totalAmount: 13.5 },
    promotions: [{ promotionName: 'Opening week', couponCode: 'HELLO', level: 'ORDER', discountAmount: 1, released: false }],
    voucher: null,
    memberOrder: false,
    freeMemberDelivery: false,
    // as the backend computes them
    cancellable: status === 'PENDING_PAYMENT' || status === 'CONFIRMED',
    payable: status === 'PENDING_PAYMENT' && paymentMethod === 'KHQR',
    delivery: {
      deliveryType: 'CITY',
      receiverName: 'Dara',
      receiverPhone: '012345678',
      province: 'Phnom Penh',
      shippingAddress: '12 St 51, Boeung Keng Kang',
      latitude: 11.55,
      longitude: 104.92,
      landmark: null,
      deliveryCompanyName: null,
      courierBranch: null,
      trackingNo: null,
      trackingUrl: null,
    },
    timeline: [{ status: 'PENDING_PAYMENT', note: null, createdAt: '2026-11-29T10:00:00Z' }],
  }
}

function renderPage() {
  return renderWithProviders(
    <Routes>
      <Route path="/account/orders/:publicId" element={<MyOrderDetailPage />} />
    </Routes>,
    { route: `/account/orders/${ID}` },
  )
}

describe('MyOrderDetailPage', () => {
  beforeEach(() => {
    signInAs('CUSTOMER')
  })

  it('render_pendingPaymentKhqr_offersPayNowAndCancel', async () => {
    vi.mocked(fetchMyOrder).mockResolvedValue(order('PENDING_PAYMENT'))
    renderPage()

    expect(await screen.findByRole('link', { name: 'Pay now' })).toHaveAttribute('href', `/orders/${ID}/pay`)
    expect(screen.getByRole('button', { name: 'Cancel order' })).toBeInTheDocument()
    // the money exactly as the API sent it
    expect(screen.getByText('$13.50')).toBeInTheDocument()
    expect(fetchMyOrder).toHaveBeenCalledWith(ID)
  })

  it('render_confirmedCod_offersCancelButNotPay', async () => {
    vi.mocked(fetchMyOrder).mockResolvedValue(order('CONFIRMED', 'CASH_ON_DELIVERY'))
    renderPage()

    expect(await screen.findByRole('button', { name: 'Cancel order' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Pay now' })).not.toBeInTheDocument()
  })

  it.each<OrderStatus>(['PAID', 'PROCESSING', 'OUT_FOR_DELIVERY', 'HANDED_TO_COURIER', 'DELIVERED', 'CANCELLED', 'REFUNDED'])(
    'render_%s_offersNeitherPayNorCancel',
    async (status) => {
      vi.mocked(fetchMyOrder).mockResolvedValue(order(status))
      renderPage()

      expect(await screen.findByRole('heading', { name: 'Order PS-0001' })).toBeInTheDocument()
      expect(screen.queryByRole('link', { name: 'Pay now' })).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'Cancel order' })).not.toBeInTheDocument()
    },
  )

  it('cancel_confirmedWithReason_callsApiAndShowsCancelledOrder', async () => {
    vi.mocked(fetchMyOrder).mockResolvedValueOnce(order('CONFIRMED', 'CASH_ON_DELIVERY')).mockResolvedValue(order('CANCELLED', 'CASH_ON_DELIVERY'))
    vi.mocked(cancelMyOrder).mockResolvedValue(order('CANCELLED', 'CASH_ON_DELIVERY'))
    const user = userEvent.setup()
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Cancel order' }))
    const dialog = screen.getByRole('dialog')
    await user.type(screen.getByLabelText('Reason (optional)'), 'Ordered twice')
    await user.click(within(dialog).getByRole('button', { name: 'Cancel order' }))

    expect(cancelMyOrder).toHaveBeenCalledWith(ID, 'Ordered twice')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.queryByRole('button', { name: 'Cancel order' })).not.toBeInTheDocument()
    expect(screen.getAllByText('Cancelled').length).toBeGreaterThan(0)
  })
})
