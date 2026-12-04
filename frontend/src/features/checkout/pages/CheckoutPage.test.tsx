import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fetchAddresses } from '@/api/addresses'
import { fetchCart } from '@/api/cart'
import { fetchQuote, placeOrder } from '@/api/checkout'
import { fetchMyVouchers } from '@/api/loyalty'
import { CheckoutPage } from '@/features/checkout/pages/CheckoutPage'
import { clearAuth } from '@/lib/auth'
import { renderWithProviders, signInAs } from '@/test/render'
import type { Cart } from '@/types/api'
import type { Address, CheckoutQuote, CheckoutResponse } from '@/types/shop'

vi.mock('@/api/addresses', () => ({ fetchAddresses: vi.fn(), createAddress: vi.fn(), updateAddress: vi.fn() }))
vi.mock('@/api/cart', () => ({ fetchCart: vi.fn() }))
vi.mock('@/api/checkout', () => ({ fetchQuote: vi.fn(), placeOrder: vi.fn() }))
vi.mock('@/api/loyalty', () => ({ fetchMyVouchers: vi.fn() }))
vi.mock('@/api/deliveryCompanies', () => ({ fetchDeliveryCompanies: vi.fn().mockResolvedValue([{ publicId: 'company-7', name: 'Vireak Buntham', logoUrl: null, phone: null, trackingUrl: null, baseFee: 1.5, active: true }]) }))
vi.mock('@/features/profile/components/AddressMap', () => ({ AddressMap: () => <div>map</div> }))

const CART: Cart = {
  items: [{ productPublicId: 'rice-id', slug: 'rice', name: 'Jasmine rice', nameKh: 'អង្ករម្លិះ', unit: 'bag', imageUrl: null, unitPrice: 7.5, quantity: 2, lineTotal: 15, available: true, inStock: true }],
  totalQuantity: 2,
  subtotal: 15,
}

function address(overrides: Partial<Address>): Address {
  return {
    publicId: 'addr-city', label: 'Home', receiverName: 'Dara', phone: '012 345 678', deliveryType: 'CITY', province: 'Phnom Penh',
    latitude: 11.55, longitude: 104.92, mapAddress: null, district: 'Daun Penh', commune: 'Wat Phnom', houseNo: '12', street: '19',
    landmark: null, deliveryCompanyPublicId: null, courierBranch: null, note: null, isDefault: true, createdAt: '2026-11-01T00:00:00Z',
    ...overrides,
  }
}
const CITY = address({})
const PROVINCE = address({ publicId: 'addr-prov', label: 'Mum', deliveryType: 'PROVINCE', province: 'Siem Reap', latitude: null, longitude: null, deliveryCompanyPublicId: 'company-7', courierBranch: 'Sivatha', isDefault: false })

/** Numbers that don't add up on purpose: the page must show them, not recompute them. */
const QUOTE: CheckoutQuote = {
  lines: [{ productPublicId: 'rice-id', slug: 'rice', name: 'Jasmine rice', nameKh: 'អង្ករម្លិះ', unit: 'bag', imageUrl: null, quantity: 2, freeQuantity: 1, unitPrice: 7.5, discountAmount: 1.11, lineTotal: 13.89, promotionName: 'Rice week' }],
  subtotal: 15,
  productDiscount: 1.11,
  orderDiscount: 2.22,
  rewardDiscount: 0.33,
  deliveryFee: 0,
  total: 42.42,
  deliveryType: 'CITY',
  deliveryCompanyName: null,
  paymentMethod: 'KHQR',
  promotions: [{ name: 'Rice week', level: 'PRODUCT', discountAmount: 1.11 }],
  coupon: null,
  voucher: null,
  member: { member: true, planName: 'Monthly', memberUntil: '2026-12-29T00:00:00Z', freeDelivery: true, saving: 1.25 },
}

const ORDER: CheckoutResponse = {
  publicId: 'order-1', orderNo: 'PS-0001', status: 'CONFIRMED', paymentMethod: 'CASH_ON_DELIVERY', deliveryType: 'CITY', deliveryCompanyName: null,
  items: [], subtotal: 15, productDiscount: 1.11, orderDiscount: 2.22, rewardDiscount: 0.33, deliveryFee: 0, totalAmount: 42.42,
  expiresAt: null, createdAt: '2026-11-29T10:00:00Z', payment: null,
}

function axiosError(status: number, message: string) {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('failed', 'ERR_BAD_REQUEST', config, null, { status, statusText: '', data: { code: 'X', message, details: {} }, headers: {}, config })
}

const renderCheckout = (route = '/checkout') =>
  renderWithProviders(
    <Routes>
      <Route path="/checkout" element={<CheckoutPage />} />
      <Route path="/orders/:publicId/pay" element={<p>pay page</p>} />
    </Routes>,
    { route },
  )

describe('CheckoutPage', () => {
  beforeEach(() => {
    signInAs('CUSTOMER')
    vi.mocked(fetchCart).mockResolvedValue(CART)
    vi.mocked(fetchAddresses).mockResolvedValue([CITY, PROVINCE])
    vi.mocked(fetchQuote).mockResolvedValue(QUOTE)
    vi.mocked(fetchMyVouchers).mockResolvedValue({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 })
  })

  afterEach(() => clearAuth())

  it('render_quote_showsTheQuoteNumbersExactly', async () => {
    renderCheckout()

    expect(await screen.findByTestId('quote-total')).toHaveTextContent('$42.42')
    expect(screen.getByTestId('quote-subtotal')).toHaveTextContent('$15.00')
    expect(screen.getByTestId('quote-product-discount')).toHaveTextContent('−$1.11')
    expect(screen.getByTestId('quote-order-discount')).toHaveTextContent('−$2.22')
    expect(screen.getByTestId('quote-reward-discount')).toHaveTextContent('−$0.33')
    expect(screen.getByTestId('quote-delivery')).toHaveTextContent('$0.00')
    expect(screen.getByTestId('member-saving')).toHaveTextContent('Free member delivery — you saved $1.25.')
    expect(screen.getByText('$13.89')).toBeInTheDocument()
    expect(screen.getByText('+1 free')).toBeInTheDocument()
    expect(fetchQuote).toHaveBeenCalledWith({ addressPublicId: 'addr-city', paymentMethod: 'KHQR', couponCode: undefined, voucherCode: undefined })
  })

  it('changeInputs_requotesWithMethodAndCodes', async () => {
    const user = userEvent.setup()
    renderCheckout('/checkout?voucherCode=rw-abc')
    await screen.findByTestId('quote-total')
    expect(fetchQuote).toHaveBeenLastCalledWith(expect.objectContaining({ voucherCode: 'RW-ABC' }))

    await user.click(screen.getByLabelText(/Cash on delivery/))
    await waitFor(() => expect(fetchQuote).toHaveBeenLastCalledWith(expect.objectContaining({ paymentMethod: 'CASH_ON_DELIVERY' })))

    await user.type(screen.getByLabelText('Coupon code'), 'save10')
    await user.click(within(screen.getByLabelText('Coupon code').closest('form')!).getByRole('button', { name: 'Apply' }))
    await waitFor(() => expect(fetchQuote).toHaveBeenLastCalledWith(expect.objectContaining({ couponCode: 'SAVE10' })))
  })

  it('couponNotApplied_showsTheReasonAndBlocksPlacing', async () => {
    vi.mocked(fetchQuote).mockResolvedValue({ ...QUOTE, coupon: { code: 'OLD', applied: false, reason: 'This coupon has expired' } })
    const user = userEvent.setup()
    renderCheckout()
    await screen.findByTestId('quote-total')
    await user.type(screen.getByLabelText('Coupon code'), 'old')
    await user.click(within(screen.getByLabelText('Coupon code').closest('form')!).getByRole('button', { name: 'Apply' }))

    expect(await screen.findByText('This coupon has expired')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Place order/ })).toBeDisabled()
  })

  it('provinceAddress_hidesCashOnDelivery', async () => {
    const user = userEvent.setup()
    renderCheckout()
    await screen.findByTestId('quote-total')
    expect(screen.getByLabelText(/Cash on delivery/)).toBeInTheDocument()

    await user.click(screen.getByLabelText(/Mum/))

    await waitFor(() => expect(screen.queryByLabelText(/Cash on delivery/)).not.toBeInTheDocument())
    expect(screen.getByText(/Cash on delivery is only for Phnom Penh/)).toBeInTheDocument()
    await waitFor(() => expect(fetchQuote).toHaveBeenLastCalledWith(expect.objectContaining({ addressPublicId: 'addr-prov', paymentMethod: 'KHQR' })))
  })

  it('placeOrder_whilePending_buttonDisabledAndPlacedOnce', async () => {
    let resolve: (order: CheckoutResponse) => void = () => {}
    vi.mocked(placeOrder).mockImplementation(() => new Promise((r) => (resolve = r)))
    const user = userEvent.setup()
    renderCheckout()
    await screen.findByTestId('quote-total')
    await user.click(screen.getByLabelText(/Cash on delivery/))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Place order (cash on delivery)' })).toBeEnabled())

    const button = screen.getByRole('button', { name: 'Place order (cash on delivery)' })
    await user.dblClick(button)

    expect(button).toBeDisabled()
    expect(placeOrder).toHaveBeenCalledTimes(1)
    expect(placeOrder).toHaveBeenCalledWith({ addressPublicId: 'addr-city', paymentMethod: 'CASH_ON_DELIVERY', note: undefined, couponCode: undefined, voucherCode: undefined })

    resolve(ORDER)
    expect(await screen.findByText('Thank you! Your order is placed.')).toBeInTheDocument()
    expect(screen.getByText('Order PS-0001')).toBeInTheDocument()
  })

  it('placeOrder_khqr_goesToThePaymentPage', async () => {
    vi.mocked(placeOrder).mockResolvedValue({ ...ORDER, status: 'PENDING_PAYMENT', paymentMethod: 'KHQR' })
    const user = userEvent.setup()
    renderCheckout()
    await screen.findByTestId('quote-total')
    await waitFor(() => expect(screen.getByRole('button', { name: 'Place order and pay by KHQR' })).toBeEnabled())

    await user.click(screen.getByRole('button', { name: 'Place order and pay by KHQR' }))

    expect(await screen.findByText('pay page')).toBeInTheDocument()
  })

  it('placeOrder_conflict_showsTheMessageAndRequotes', async () => {
    vi.mocked(placeOrder).mockRejectedValue(axiosError(409, 'Only 1 left of Jasmine rice'))
    const user = userEvent.setup()
    renderCheckout()
    await screen.findByTestId('quote-total')
    await waitFor(() => expect(screen.getByRole('button', { name: /Place order/ })).toBeEnabled())
    const quotesBefore = vi.mocked(fetchQuote).mock.calls.length

    await user.click(screen.getByRole('button', { name: /Place order/ }))

    expect(await screen.findByText('Only 1 left of Jasmine rice')).toBeInTheDocument()
    await waitFor(() => expect(vi.mocked(fetchQuote).mock.calls.length).toBeGreaterThan(quotesBefore))
    expect(screen.getByRole('button', { name: /Place order/ })).toBeEnabled()
  })
})
