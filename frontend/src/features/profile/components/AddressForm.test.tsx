import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createAddress } from '@/api/addresses'
import { AddressForm } from '@/features/profile/components/AddressForm'
import { clearAuth } from '@/lib/auth'
import { renderWithProviders, signInAs } from '@/test/render'
import type { Address } from '@/types/shop'

vi.mock('@/api/addresses', () => ({ createAddress: vi.fn(), updateAddress: vi.fn() }))
vi.mock('@/api/deliveryCompanies', () => ({
  fetchDeliveryCompanies: vi.fn().mockResolvedValue([{ publicId: 'company-7', name: 'Vireak Buntham', logoUrl: null, phone: null, trackingUrl: null, baseFee: 1.5, active: true }]),
}))
// Leaflet doesn't run in jsdom: a stand-in map that drops a pin when clicked.
vi.mock('@/features/profile/components/AddressMap', () => ({
  AddressMap: ({ onChange }: { onChange: (pin: { lat: number; lng: number }) => void }) => (
    <button type="button" onClick={() => onChange({ lat: 11.5564, lng: 104.9282 })}>
      drop pin
    </button>
  ),
}))

function badRequest(details: Record<string, string>) {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('failed', 'ERR_BAD_REQUEST', config, null, {
    status: 400, statusText: '', headers: {}, config,
    data: { code: 'BAD_REQUEST', message: 'City delivery is only available inside Phnom Penh', details },
  })
}

async function fillReceiver(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText('Receiver name'), 'Dara')
  await user.type(screen.getByLabelText('Phone'), '012345678')
}

describe('AddressForm', () => {
  const onSaved = vi.fn()

  beforeEach(() => {
    signInAs('CUSTOMER')
    vi.mocked(createAddress).mockImplementation(async (request) => ({ publicId: 'new', createdAt: '', isDefault: true, ...request }) as Address)
  })

  afterEach(() => clearAuth())

  it('submit_cityWithoutPin_asksForThePin', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AddressForm onSaved={onSaved} />)
    await fillReceiver(user)

    await user.click(screen.getByRole('button', { name: 'Save address' }))

    expect(await screen.findByText('Put the pin on the map where we should deliver.')).toBeInTheDocument()
    expect(createAddress).not.toHaveBeenCalled()
  })

  it('submit_cityWithPin_sendsThePinInPhnomPenh', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AddressForm onSaved={onSaved} />)
    await fillReceiver(user)
    await user.click(await screen.findByRole('button', { name: 'drop pin' }))
    await user.type(screen.getByLabelText('House no.'), '12')

    await user.click(screen.getByRole('button', { name: 'Save address' }))

    await waitFor(() => expect(createAddress).toHaveBeenCalledTimes(1))
    expect(vi.mocked(createAddress).mock.calls[0][0]).toMatchObject({
      deliveryType: 'CITY', province: 'Phnom Penh', latitude: 11.5564, longitude: 104.9282, houseNo: '12', deliveryCompanyPublicId: null,
    })
    await waitFor(() => expect(onSaved).toHaveBeenCalled())
  })

  it('submit_pinOutsidePhnomPenh_showsTheBackendMessage', async () => {
    vi.mocked(createAddress).mockRejectedValue(badRequest({ latitude: 'must be inside Phnom Penh (11.40 to 11.75)' }))
    const user = userEvent.setup()
    renderWithProviders(<AddressForm onSaved={onSaved} />)
    await fillReceiver(user)
    await user.click(await screen.findByRole('button', { name: 'drop pin' }))

    await user.click(screen.getByRole('button', { name: 'Save address' }))

    expect(await screen.findByText('City delivery is only available inside Phnom Penh')).toBeInTheDocument()
  })

  it('submit_backendCrossFieldRule_showsItOnTheField', async () => {
    vi.mocked(createAddress).mockRejectedValue(
      badRequest({ provinceCourierValid: 'PROVINCE addresses need a delivery company and courier branch', other: 'some new rule' }),
    )
    const user = userEvent.setup()
    renderWithProviders(<AddressForm onSaved={onSaved} />)
    await user.click(screen.getByRole('button', { name: /Province \(courier\)/ }))
    await fillReceiver(user)
    await user.selectOptions(screen.getByLabelText('Province'), 'Siem Reap')
    await screen.findByRole('option', { name: 'Vireak Buntham' })
    await user.selectOptions(screen.getByLabelText('Delivery company'), 'Vireak Buntham')
    await user.type(screen.getByLabelText('Branch'), 'x')

    await user.click(screen.getByRole('button', { name: 'Save address' }))

    expect(await screen.findByText('PROVINCE addresses need a delivery company and courier branch')).toBeInTheDocument()
    expect(screen.getByText('some new rule')).toBeInTheDocument()
  })

  it('submit_provinceWithoutCompany_asksForTheCompany', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AddressForm onSaved={onSaved} />)
    await user.click(screen.getByRole('button', { name: /Province \(courier\)/ }))
    await fillReceiver(user)
    await user.selectOptions(screen.getByLabelText('Province'), 'Siem Reap')

    await user.click(screen.getByRole('button', { name: 'Save address' }))

    expect(await screen.findByText('Choose a delivery company.')).toBeInTheDocument()
    expect(screen.getByText("Enter the branch where you'll pick up.")).toBeInTheDocument()
    expect(createAddress).not.toHaveBeenCalled()
    expect(screen.getByText(/paid by KHQR before we hand them to the courier/)).toBeInTheDocument()

    await screen.findByRole('option', { name: 'Vireak Buntham' })
    await user.selectOptions(screen.getByLabelText('Delivery company'), 'Vireak Buntham')
    await user.type(screen.getByLabelText('Branch'), 'Sivatha Rd')
    await user.click(screen.getByRole('button', { name: 'Save address' }))

    await waitFor(() => expect(createAddress).toHaveBeenCalledTimes(1))
    expect(vi.mocked(createAddress).mock.calls[0][0]).toMatchObject({ deliveryType: 'PROVINCE', province: 'Siem Reap', deliveryCompanyPublicId: 'company-7', courierBranch: 'Sivatha Rd', latitude: null })
  })
})
