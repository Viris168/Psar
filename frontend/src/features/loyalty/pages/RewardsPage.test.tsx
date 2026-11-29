import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fetchMyPoints, fetchRewards, redeemReward } from '@/api/loyalty'
import { RewardsPage } from '@/features/loyalty/pages/RewardsPage'
import { renderWithProviders, signInAs } from '@/test/render'
import type { Reward } from '@/types/account'

vi.mock('@/api/loyalty', () => ({ fetchMyPoints: vi.fn(), fetchRewards: vi.fn(), redeemReward: vi.fn() }))

const reward: Reward = {
  publicId: 'reward-1',
  name: '$2 off',
  description: null,
  imageUrl: null,
  pointsCost: 200,
  rewardType: 'DISCOUNT_VOUCHER',
  product: null,
  discountAmount: 2,
  stock: 10,
  inStock: true,
  voucherValidDays: 30,
}

function conflict(code: string, message: string): AxiosError {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, {
    status: 409,
    statusText: 'Conflict',
    data: { code, message, details: {}, timestamp: '2026-11-29T10:00:00Z' },
    headers: {},
    config,
  })
}

describe('RewardsPage', () => {
  beforeEach(() => {
    signInAs('CUSTOMER', { pointsBalance: 50 })
    vi.mocked(fetchMyPoints).mockResolvedValue({ balance: 50, expiringSoon: 0, nextExpiryAt: null, expiring: [] })
    vi.mocked(fetchRewards).mockResolvedValue({ content: [reward], page: 0, size: 24, totalElements: 1, totalPages: 1 })
  })

  it('redeem_notEnoughPoints_showsBackendMessageAndKeepsBalance', async () => {
    vi.mocked(redeemReward).mockRejectedValue(conflict('INSUFFICIENT_POINTS', 'Not enough points: you have 50, this reward costs 200'))
    const user = userEvent.setup()
    renderWithProviders(<RewardsPage />)

    await user.click(await screen.findByRole('button', { name: 'Redeem' }))
    await user.click(screen.getByRole('button', { name: 'Redeem for 200 points' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Not enough points: you have 50, this reward costs 200')
    expect(redeemReward).toHaveBeenCalledWith('reward-1')
    expect(screen.getByTestId('points-balance')).toHaveTextContent('50 points')
    expect(screen.queryByText('Here is your voucher')).not.toBeInTheDocument()
  })

  it('redeem_success_showsVoucherCodeToCopy', async () => {
    vi.mocked(redeemReward).mockResolvedValue({
      pointsBalance: 300,
      voucher: {
        publicId: 'v-1',
        code: 'RW-ABC123',
        rewardName: '$2 off',
        rewardType: 'DISCOUNT_VOUCHER',
        discountAmount: 2,
        product: null,
        pointsUsed: 200,
        status: 'AVAILABLE',
        expiresAt: '2026-12-29T10:00:00Z',
        redeemedAt: '2026-11-29T10:00:00Z',
        usedOrderNumber: null,
        usedOrderPublicId: null,
      },
    })
    const user = userEvent.setup()
    renderWithProviders(<RewardsPage />)

    await user.click(await screen.findByRole('button', { name: 'Redeem' }))
    await user.click(screen.getByRole('button', { name: 'Redeem for 200 points' }))

    expect(await screen.findByText('Here is your voucher')).toBeInTheDocument()
    expect(screen.getByText('RW-ABC123')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Copy code RW-ABC123' })).toBeInTheDocument()
    expect(screen.getByText('300 points left.')).toBeInTheDocument()
  })
})
