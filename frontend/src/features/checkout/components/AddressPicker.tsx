import { useTranslation } from 'react-i18next'
import { Button, Card } from '@/components/ui'
import { cn } from '@/components/ui/cn'
import { useAddressCompanyNames } from '@/features/profile/components/AddressCompanies'
import { AddressForm } from '@/features/profile/components/AddressForm'
import { AddressSummary } from '@/features/profile/components/AddressSummary'
import type { Address } from '@/types/shop'

interface Props {
  addresses: Address[]
  selectedId: string | null
  onSelect: (publicId: string) => void
  adding: boolean
  onAdding: (adding: boolean) => void
}

/** Choose where the order goes, or add a new address inline (it's selected once saved). */
export function AddressPicker({ addresses, selectedId, onSelect, adding, onAdding }: Props) {
  const { t } = useTranslation()
  const companyNames = useAddressCompanyNames(addresses)

  return (
    <Card className="space-y-3">
      <div className="flex items-center justify-between gap-2">
        <h2 className="text-lg font-semibold">{t('shop.checkout.deliverTo')}</h2>
        {!adding && addresses.length > 0 && addresses.length < 10 && (
          <Button variant="secondary" size="sm" onClick={() => onAdding(true)}>
            {t('shop.address.add')}
          </Button>
        )}
      </div>

      {addresses.length > 0 && !adding && (
        <fieldset>
          <legend className="sr-only">{t('shop.checkout.deliverTo')}</legend>
          <div className="space-y-2">
            {addresses.map((address) => (
              <label
                key={address.publicId}
                className={cn(
                  'flex cursor-pointer gap-3 rounded-lg border p-3 focus-within:outline-2 focus-within:outline-emerald-600',
                  selectedId === address.publicId ? 'border-emerald-700 bg-emerald-50' : 'border-gray-200 hover:bg-gray-50',
                )}
              >
                <input type="radio" name="address" className="mt-1 h-4 w-4 accent-emerald-700" checked={selectedId === address.publicId} onChange={() => onSelect(address.publicId)} />
                <AddressSummary address={address} companyName={address.deliveryCompanyPublicId != null ? companyNames.get(address.deliveryCompanyPublicId) : undefined} />
              </label>
            ))}
          </div>
        </fieldset>
      )}

      {(adding || addresses.length === 0) && (
        <div className="space-y-2">
          {addresses.length === 0 && <p className="text-sm text-gray-600">{t('shop.checkout.addFirstAddress')}</p>}
          <AddressForm
            onSaved={(address) => {
              onSelect(address.publicId)
              onAdding(false)
            }}
            onCancel={addresses.length > 0 ? () => onAdding(false) : undefined}
          />
        </div>
      )}
    </Card>
  )
}
