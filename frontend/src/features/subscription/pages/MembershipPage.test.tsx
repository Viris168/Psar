import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { buySubscription, fetchMySubscription, fetchPlans, fetchSubscription, fetchSubscriptions } from '@/api/subscriptions'
import { MembershipPage } from '@/features/subscription/pages/MembershipPage'
import { renderWithProviders, signInAs } from '@/test/render'
import type { Subscription, SubscriptionPlan } from '@/types/account'

vi.mock('@/api/subscriptions', () => ({
  fetchPlans: vi.fn(),
  fetchMySubscription: vi.fn(),
  fetchSubscriptions: vi.fn(),
  fetchSubscription: vi.fn(),
  buySubscription: vi.fn(),
  cancelSubscription: vi.fn(),
}))

const plans: SubscriptionPlan[] = [
  { publicId: 'plan-m', name: 'Monthly', durationMonths: 1, price: 4.99, pricePerMonth: 4.99, description: null, freeCityDelivery: true },
  { publicId: 'plan-y', name: 'Yearly', durationMonths: 12, price: 49.99, pricePerMonth: 4.17, description: null, freeCityDelivery: true },
]

function pending(): Subscription {
  return {
    publicId: 'sub-1',
    planName: 'Monthly',
    durationMonths: 1,
    pricePaid: 4.99,
    freeCityDelivery: true,
    status: 'PENDING',
    expiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
    startDate: null,
    endDate: null,
    paidAt: null,
    cancelledAt: null,
    createdAt: new Date().toISOString(),
    payment: {
      publicId: 'pay-1',
      status: 'PENDING',
      method: 'KHQR',
      amount: 4.99,
      currency: 'USD',
      expiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
      qrString: '00020101021229180014test@bakong 4.99',
      paidAt: null,
    },
  }
}

describe('MembershipPage', () => {
  beforeEach(() => {
    signInAs('CUSTOMER')
    vi.mocked(fetchPlans).mockResolvedValue(plans)
    vi.mocked(fetchSubscriptions).mockResolvedValue({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 })
  })

  it('render_purchasePending_showsThatQrAndBlocksASecondPurchase', async () => {
    vi.mocked(fetchMySubscription).mockResolvedValue({ member: false, planName: null, memberUntil: null, freeCityDelivery: false, pending: pending() })
    vi.mocked(fetchSubscription).mockResolvedValue(pending())
    renderWithProviders(<MembershipPage />)

    expect(await screen.findByText('Waiting for your payment')).toBeInTheDocument()
    expect(screen.getAllByTitle('KHQR code to pay')).toHaveLength(1)
    expect(await screen.findByRole('button', { name: 'Buy Monthly' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Buy Yearly' })).toBeDisabled()
    expect(screen.getByText('Pay or cancel the purchase above before buying another plan.')).toBeInTheDocument()
    expect(buySubscription).not.toHaveBeenCalled()
  })

  it('buy_noPurchasePending_showsTheNewPurchaseQr', async () => {
    vi.mocked(fetchMySubscription)
      .mockResolvedValueOnce({ member: false, planName: null, memberUntil: null, freeCityDelivery: false, pending: null })
      .mockResolvedValue({ member: false, planName: null, memberUntil: null, freeCityDelivery: false, pending: pending() })
    vi.mocked(fetchSubscription).mockResolvedValue(pending())
    vi.mocked(buySubscription).mockResolvedValue(pending())
    const user = userEvent.setup()
    renderWithProviders(<MembershipPage />)

    expect(screen.queryByTitle('KHQR code to pay')).not.toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: 'Buy Monthly' }))

    expect(buySubscription).toHaveBeenCalledWith('plan-m')
    expect(await screen.findByTitle('KHQR code to pay')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Buy Yearly' })).toBeDisabled()
  })
})
