import { useTranslation } from 'react-i18next'
import { Badge } from '@/components/ui'
import { provinceLabel } from '@/features/profile/components/AddressProvinces'
import type { Address } from '@/types/shop'

/** Who, where, how it's delivered — used in the address list and the checkout picker. */
export function AddressSummary({ address, companyName }: { address: Address; companyName?: string }) {
  const { t, i18n } = useTranslation()
  const city = address.deliveryType === 'CITY'
  const place = city
    ? [address.houseNo && t('shop.address.houseShort', { no: address.houseNo }), address.street, address.commune, address.district, provinceLabel(address.province, i18n.language)]
    : [address.courierBranch, provinceLabel(address.province, i18n.language)]

  return (
    <div className="min-w-0 space-y-1 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-medium text-gray-900">{address.label || address.receiverName}</span>
        <Badge tone={city ? 'green' : 'blue'}>{t(`shop.deliveryType.${address.deliveryType}`)}</Badge>
        {address.isDefault && <Badge tone="purple">{t('shop.address.default')}</Badge>}
      </div>
      <p className="text-gray-700">
        {address.receiverName} · {address.phone}
      </p>
      <p className="text-gray-600">{place.filter(Boolean).join(', ')}</p>
      {city && address.landmark && <p className="text-gray-500">{t('shop.address.near', { landmark: address.landmark })}</p>}
      {!city && companyName && <p className="text-gray-500">{t('shop.address.via', { company: companyName })}</p>}
    </div>
  )
}
