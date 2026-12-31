import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { simulatePayment } from '@/api/payments'
import { KhqrPaymentPanel, PAYMENT_POLL_MS } from '@/components/payment/KhqrPaymentPanel'
import { renderWithProviders } from '@/test/render'
import type { CustomerPayment } from '@/types/api'

vi.mock('@/api/payments', () => ({ simulatePayment: vi.fn() }))

const NOW = new Date('2026-11-29T10:00:00Z')

function payment(overrides: Partial<CustomerPayment> = {}): CustomerPayment {
  return {
    publicId: 'pay-1',
    status: 'PENDING',
    method: 'KHQR',
    amount: 12.5,
    currency: 'USD',
    expiresAt: new Date(NOW.getTime() + 15 * 60_000).toISOString(),
    qrString: '00020101021229180014test@bakong5204599953038405405 12.50',
    paidAt: null,
    ...overrides,
  }
}

describe('KhqrPaymentPanel', () => {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    vi.setSystemTime(NOW)
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('shows the QR, the amount and a countdown to expiresAt', () => {
    renderWithProviders(<KhqrPaymentPanel payment={payment()} refetch={vi.fn()} />)

    expect(screen.getByText('$12.50')).toBeInTheDocument()
    expect(screen.getByTitle('KHQR code to pay')).toBeInTheDocument()
    expect(screen.getByText('15:00')).toBeInTheDocument()

    act(() => vi.advanceTimersByTime(61_000))
    expect(screen.getByText('13:59')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Waiting for your payment')
  })

  it('polls every 3 s while pending and stops once the payment is SUCCESS', () => {
    const refetch = vi.fn()
    const onPaid = vi.fn()
    const { rerender } = renderWithProviders(<KhqrPaymentPanel payment={payment()} refetch={refetch} onPaid={onPaid} />)

    act(() => vi.advanceTimersByTime(PAYMENT_POLL_MS * 3))
    expect(refetch).toHaveBeenCalledTimes(3)

    rerender(<KhqrPaymentPanel payment={payment({ status: 'SUCCESS', qrString: null, paidAt: NOW.toISOString() })} refetch={refetch} onPaid={onPaid} />)
    act(() => vi.advanceTimersByTime(PAYMENT_POLL_MS * 5))

    expect(refetch).toHaveBeenCalledTimes(3)
    expect(onPaid).toHaveBeenCalledTimes(1)
    expect(screen.getByRole('status')).toHaveTextContent('Payment received')
    expect(screen.queryByTitle('KHQR code to pay')).not.toBeInTheDocument()
  })

  it('stops polling when the QR expires, after one last check', () => {
    const refetch = vi.fn()
    renderWithProviders(<KhqrPaymentPanel payment={payment({ expiresAt: new Date(NOW.getTime() + 4_000).toISOString() })} refetch={refetch} />)

    act(() => vi.advanceTimersByTime(5_000))
    const afterExpiry = refetch.mock.calls.length
    act(() => vi.advanceTimersByTime(PAYMENT_POLL_MS * 5))

    expect(refetch).toHaveBeenCalledTimes(afterExpiry)
    expect(screen.getByRole('status')).toHaveTextContent('This QR has expired')
    expect(screen.queryByRole('button', { name: 'Simulate payment' })).not.toBeInTheDocument()
  })

  it('warns during a Bakong outage and keeps checking without offering simulation', () => {
    const refetch = vi.fn()
    renderWithProviders(<KhqrPaymentPanel payment={payment({ verificationDelayed: true })} refetch={refetch} />)
    expect(screen.getByRole('status')).toHaveTextContent('don’t pay again')
    expect(screen.queryByRole('button', { name: 'Simulate payment' })).not.toBeInTheDocument()
    act(() => vi.advanceTimersByTime(PAYMENT_POLL_MS))
    expect(refetch).toHaveBeenCalled()
  })

  it('in dev, "Simulate payment" calls the API with the payment id and refetches', async () => {
    vi.mocked(simulatePayment).mockResolvedValue({ outcome: 'APPLIED', status: 'SUCCESS' })
    const refetch = vi.fn()
    renderWithProviders(<KhqrPaymentPanel payment={payment({ simulationEnabled: true })} refetch={refetch} />)

    await userEvent.setup({ advanceTimers: vi.advanceTimersByTime }).click(screen.getByRole('button', { name: 'Simulate payment' }))

    expect(simulatePayment).toHaveBeenCalledWith('pay-1')
    expect(refetch).toHaveBeenCalled()
  })
})
