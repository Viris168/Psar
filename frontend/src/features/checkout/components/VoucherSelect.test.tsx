import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { fetchMyVouchers } from '@/api/loyalty'
import { VoucherSelect } from '@/features/checkout/components/VoucherSelect'
import { renderWithProviders, signInAs } from '@/test/render'
import type { Voucher } from '@/types/account'

vi.mock('@/api/loyalty', () => ({ fetchMyVouchers: vi.fn() }))

const NOW = new Date('2026-11-30T10:00:00Z')

const voucher: Voucher = {
  publicId: 'voucher-1',
  code: 'RW-AB12CD',
  rewardName: '$2 off',
  rewardType: 'DISCOUNT_VOUCHER',
  discountAmount: 2,
  product: null,
  pointsUsed: 200,
  status: 'AVAILABLE',
  expiresAt: '2026-12-16T10:00:00Z',
  redeemedAt: '2026-11-01T00:00:00Z',
  usedOrderNumber: null,
  usedOrderPublicId: null,
}

const page = (content: Voucher[]) => ({ content, page: 0, size: 50, totalElements: content.length, totalPages: 1 })

describe('VoucherSelect', () => {
  beforeEach(() => {
    vi.useFakeTimers({ now: NOW, toFake: ['Date'] })
    signInAs('CUSTOMER')
  })

  afterEach(() => vi.useRealTimers())

  it('pickVoucher_listShowsBenefitAndDaysLeft_appliesItsCode', async () => {
    vi.mocked(fetchMyVouchers).mockResolvedValue(page([voucher]))
    const onChange = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<VoucherSelect applied="" onChange={onChange} />)

    const dropdown = await screen.findByRole('combobox', { name: 'Reward voucher' })
    expect(dropdown).toHaveTextContent("Don't use a voucher")
    await user.click(dropdown)
    await user.click(screen.getByRole('option', { name: '$2.00 off your order · 16 days left' }))

    expect(fetchMyVouchers).toHaveBeenCalledWith('AVAILABLE', 0, 50)
    expect(onChange).toHaveBeenCalledWith('RW-AB12CD')
  })

  it('dontUse_clearsTheVoucher', async () => {
    vi.mocked(fetchMyVouchers).mockResolvedValue(page([voucher]))
    const onChange = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<VoucherSelect applied="RW-AB12CD" onChange={onChange} />)

    await user.click(await screen.findByRole('combobox', { name: 'Reward voucher' }))
    await user.click(screen.getByRole('option', { name: "Don't use a voucher" }))

    expect(onChange).toHaveBeenCalledWith('')
  })

  it('noVouchers_showsLinkToRewardsInsteadOfDropdown', async () => {
    vi.mocked(fetchMyVouchers).mockResolvedValue(page([]))
    renderWithProviders(<VoucherSelect applied="" onChange={vi.fn()} />)

    expect(await screen.findByRole('link', { name: 'Redeem points for one' })).toHaveAttribute('href', '/account/rewards')
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
  })
})
