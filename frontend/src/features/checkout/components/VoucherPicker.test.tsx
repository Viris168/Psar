import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fetchMyVouchers } from '@/api/loyalty'
import { CodeField } from '@/features/checkout/components/CodeField'
import { VoucherPicker } from '@/features/checkout/components/VoucherPicker'
import { renderWithProviders, signInAs } from '@/test/render'
import type { Voucher } from '@/types/account'

vi.mock('@/api/loyalty', () => ({ fetchMyVouchers: vi.fn() }))

const voucher: Voucher = {
  publicId: 'voucher-1',
  code: 'RW-AB12CD',
  rewardName: '$2 off',
  rewardType: 'DISCOUNT_VOUCHER',
  discountAmount: 2,
  product: null,
  pointsUsed: 200,
  status: 'AVAILABLE',
  expiresAt: '2026-12-31T00:00:00Z',
  redeemedAt: '2026-11-01T00:00:00Z',
  usedOrderNumber: null,
  usedOrderPublicId: null,
}

/** The voucher field as the checkout page wires it. */
function VoucherField({ onApply }: { onApply: (code: string) => void }) {
  const [code, setCode] = useState('')
  const [picking, setPicking] = useState(false)
  const apply = (next: string) => {
    setCode(next)
    onApply(next)
  }
  return (
    <>
      <CodeField id="voucher" label="Reward voucher" applied={code} onApply={apply} onBrowse={() => setPicking(true)} />
      <VoucherPicker
        open={picking}
        onClose={() => setPicking(false)}
        onPick={(picked) => {
          apply(picked)
          setPicking(false)
        }}
      />
    </>
  )
}

describe('VoucherPicker', () => {
  beforeEach(() => {
    signInAs('CUSTOMER')
    vi.mocked(fetchMyVouchers).mockResolvedValue({ content: [voucher], page: 0, size: 50, totalElements: 1, totalPages: 1 })
  })

  it('selectWithEmptyBox_pickVoucher_appliesItsCode', async () => {
    const onApply = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<VoucherField onApply={onApply} />)

    await user.click(screen.getByRole('button', { name: 'Select' }))
    await user.click(await screen.findByRole('button', { name: /RW-AB12CD/ }))

    expect(fetchMyVouchers).toHaveBeenCalledWith('AVAILABLE', 0, 50)
    expect(onApply).toHaveBeenCalledWith('RW-AB12CD')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Reward voucher')).toHaveValue('RW-AB12CD')
  })

  it('applyWithTypedCode_appliesItWithoutPopup', async () => {
    const onApply = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<VoucherField onApply={onApply} />)

    await user.type(screen.getByLabelText('Reward voucher'), 'rw-zz99')
    await user.click(screen.getByRole('button', { name: 'Apply' }))

    expect(onApply).toHaveBeenCalledWith('RW-ZZ99')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
})
