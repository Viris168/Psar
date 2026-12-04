import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { lazy, Suspense, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { createAddress, updateAddress } from '@/api/addresses'
import { fetchDeliveryCompanies } from '@/api/deliveryCompanies'
import { queryKeys } from '@/api/queryKeys'
import { Button, Field, Input, LoadingState, Select, Textarea } from '@/components/ui'
import { cn } from '@/components/ui/cn'
import { PHNOM_PENH, PROVINCES } from '@/features/profile/components/AddressProvinces'
import type { LatLng } from '@/features/profile/components/AddressMap'
import { parseApiError } from '@/lib/apiError'
import type { DeliveryType } from '@/types/api'
import type { Address, AddressRequest } from '@/types/shop'

// Leaflet is only downloaded when a CITY address form opens.
const AddressMap = lazy(() => import('@/features/profile/components/AddressMap').then((module) => ({ default: module.AddressMap })))

interface Props {
  /** Edit this address; omitted = new address */
  address?: Address
  onSaved: (address: Address) => void
  onCancel?: () => void
}

interface FormState {
  label: string
  receiverName: string
  phone: string
  deliveryType: DeliveryType
  pin: LatLng | null
  houseNo: string
  street: string
  commune: string
  district: string
  landmark: string
  province: string
  deliveryCompanyPublicId: string
  courierBranch: string
  note: string
  isDefault: boolean
}

function initialState(address?: Address): FormState {
  return {
    label: address?.label ?? '',
    receiverName: address?.receiverName ?? '',
    phone: address?.phone ?? '',
    deliveryType: address?.deliveryType ?? 'CITY',
    pin: address?.latitude != null && address.longitude != null ? { lat: address.latitude, lng: address.longitude } : null,
    houseNo: address?.houseNo ?? '',
    street: address?.street ?? '',
    commune: address?.commune ?? '',
    district: address?.district ?? '',
    landmark: address?.landmark ?? '',
    province: address?.deliveryType === 'PROVINCE' ? address.province : '',
    deliveryCompanyPublicId: address?.deliveryCompanyPublicId ?? '',
    courierBranch: address?.courierBranch ?? '',
    note: address?.note ?? '',
    isDefault: address?.isDefault ?? false,
  }
}

const text = (value: string) => value.trim() || null

/** Fields the form shows an error under (latitude / longitude: under the map). */
const SHOWN_FIELDS = new Set(['receiverName', 'phone', 'latitude', 'longitude', 'houseNo', 'street', 'commune', 'district', 'landmark', 'province', 'deliveryCompanyPublicId', 'courierBranch', 'label', 'note'])

/** AddressRequest's cross-field rules report under their method names; put them on the field they're about. */
function toFieldErrors(details: Record<string, string>): Record<string, string> {
  const { cityLocationValid, provinceCourierValid, ...rest } = details
  return {
    ...(cityLocationValid && { latitude: cityLocationValid }),
    ...(provinceCourierValid && { courierBranch: provinceCourierValid }),
    ...rest,
  }
}

function toRequest(form: FormState): AddressRequest {
  const city = form.deliveryType === 'CITY'
  return {
    label: text(form.label),
    receiverName: form.receiverName.trim(),
    phone: form.phone.trim(),
    deliveryType: form.deliveryType,
    province: city ? PHNOM_PENH : form.province,
    latitude: city ? (form.pin?.lat ?? null) : null,
    longitude: city ? (form.pin?.lng ?? null) : null,
    houseNo: city ? text(form.houseNo) : null,
    street: city ? text(form.street) : null,
    commune: city ? text(form.commune) : null,
    district: city ? text(form.district) : null,
    landmark: city ? text(form.landmark) : null,
    deliveryCompanyPublicId: city ? null : form.deliveryCompanyPublicId,
    courierBranch: city ? null : text(form.courierBranch),
    note: text(form.note),
    isDefault: form.isDefault,
  }
}

/** Rules the browser can check before sending; the backend checks them all again (and the Phnom Penh box). */
function validate(form: FormState, t: (key: string) => string): Record<string, string> {
  const errors: Record<string, string> = {}
  if (!form.receiverName.trim()) errors.receiverName = t('shop.address.required')
  if (!form.phone.trim()) errors.phone = t('shop.address.required')
  if (form.deliveryType === 'CITY' && !form.pin) errors.pin = t('shop.address.pinRequired')
  if (form.deliveryType === 'PROVINCE') {
    if (!form.province) errors.province = t('shop.address.provinceRequired')
    if (!form.deliveryCompanyPublicId) errors.deliveryCompanyPublicId = t('shop.address.companyRequired')
    if (!form.courierBranch.trim()) errors.courierBranch = t('shop.address.branchRequired')
  }
  return errors
}

/** Add / edit an address. CITY: map pin in Phnom Penh + house details. PROVINCE: province, courier, branch. */
export function AddressForm({ address, onSaved, onCancel }: Props) {
  const { t, i18n } = useTranslation()
  const queryClient = useQueryClient()
  const [form, setForm] = useState<FormState>(() => initialState(address))
  const [localErrors, setLocalErrors] = useState<Record<string, string>>({})
  const set = <K extends keyof FormState>(key: K, value: FormState[K]) => {
    setForm((current) => ({ ...current, [key]: value }))
    // an edited field's own error goes away until the next submit
    setLocalErrors((current) => {
      if (!(key in current)) return current
      const { [key]: _removed, ...rest } = current
      return rest
    })
  }
  const city = form.deliveryType === 'CITY'

  const companies = useQuery({ queryKey: queryKeys.deliveryCompanies, queryFn: fetchDeliveryCompanies, enabled: !city })

  const save = useMutation({
    mutationFn: (request: AddressRequest) => (address ? updateAddress(address.publicId, request) : createAddress(request)),
    onSuccess: (saved) => {
      void queryClient.invalidateQueries({ queryKey: queryKeys.addresses })
      void queryClient.invalidateQueries({ queryKey: queryKeys.quotes })
      onSaved(saved)
    },
  })

  const apiError = save.isError ? parseApiError(save.error) : null
  const serverErrors = toFieldErrors(apiError?.fieldErrors ?? {})
  // The backend reports an off-map pin as latitude / longitude errors.
  const pinServerError = serverErrors.latitude || serverErrors.longitude ? (apiError?.message ?? serverErrors.latitude ?? serverErrors.longitude) : undefined
  const error = (field: string) => localErrors[field] ?? serverErrors[field]
  // Details no field shows (e.g. a rule we don't know about) go in the banner so the reason is never hidden.
  const otherErrors = Object.entries(serverErrors)
    .filter(([field]) => !SHOWN_FIELDS.has(field))
    .map(([, message]) => message)

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const errors = validate(form, t)
    setLocalErrors(errors)
    if (Object.keys(errors).length > 0) return
    save.mutate(toRequest(form))
  }

  const typeButton = (type: DeliveryType) =>
    cn(
      'flex-1 rounded-lg border px-3 py-2 text-left text-sm focus-visible:outline-2 focus-visible:outline-emerald-600',
      form.deliveryType === type ? 'border-emerald-700 bg-emerald-50 font-medium text-emerald-900' : 'border-gray-300 bg-white hover:bg-gray-50',
    )

  return (
    <form onSubmit={submit} noValidate className="space-y-4" aria-label={address ? t('shop.address.editTitle') : t('shop.address.addTitle')}>
      <fieldset className="space-y-2">
        <legend className="text-sm font-medium text-gray-800">{t('shop.address.deliveryType')}</legend>
        <div className="flex flex-col gap-2 sm:flex-row">
          {(['CITY', 'PROVINCE'] as const).map((type) => (
            <button key={type} type="button" aria-pressed={form.deliveryType === type} className={typeButton(type)} onClick={() => set('deliveryType', type)}>
              <span className="block">{t(`shop.deliveryType.${type}`)}</span>
              <span className="block text-xs font-normal text-gray-500">{t(`shop.deliveryTypeHint.${type}`)}</span>
            </button>
          ))}
        </div>
      </fieldset>

      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t('shop.address.receiverName')} error={error('receiverName')}>
          <Input autoComplete="name" maxLength={100} value={form.receiverName} onChange={(event) => set('receiverName', event.target.value)} />
        </Field>
        <Field label={t('shop.address.phone')} error={error('phone')}>
          <Input type="tel" autoComplete="tel" maxLength={30} value={form.phone} onChange={(event) => set('phone', event.target.value)} />
        </Field>
      </div>

      {city ? (
        <>
          <div className="space-y-1">
            <p className="text-sm font-medium text-gray-800" id="pin-label">
              {t('shop.address.pin')}
            </p>
            <p className="text-xs text-gray-500">{t('shop.address.pinHint')}</p>
            <Suspense fallback={<LoadingState />}>
              <AddressMap value={form.pin} onChange={(pin) => set('pin', pin)} />
            </Suspense>
            {(localErrors.pin || pinServerError) && (
              <p role="alert" className="text-sm text-red-600">
                {localErrors.pin ?? pinServerError}
              </p>
            )}
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label={t('shop.address.houseNo')} error={error('houseNo')}>
              <Input maxLength={30} value={form.houseNo} onChange={(event) => set('houseNo', event.target.value)} />
            </Field>
            <Field label={t('shop.address.street')} error={error('street')}>
              <Input maxLength={50} value={form.street} onChange={(event) => set('street', event.target.value)} />
            </Field>
            <Field label={t('shop.address.commune')} error={error('commune')}>
              <Input maxLength={50} value={form.commune} onChange={(event) => set('commune', event.target.value)} />
            </Field>
            <Field label={t('shop.address.district')} error={error('district')}>
              <Input maxLength={50} value={form.district} onChange={(event) => set('district', event.target.value)} />
            </Field>
          </div>
          <Field label={t('shop.address.landmark')} hint={t('shop.address.landmarkHint')} error={error('landmark')}>
            <Input maxLength={150} value={form.landmark} onChange={(event) => set('landmark', event.target.value)} />
          </Field>
        </>
      ) : (
        <>
          <p className="rounded-lg bg-sky-50 px-3 py-2 text-sm text-sky-900">{t('shop.address.provinceKhqrOnly')}</p>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label={t('shop.address.province')} error={error('province')}>
              <Select value={form.province} onChange={(event) => set('province', event.target.value)}>
                <option value="">{t('shop.address.chooseProvince')}</option>
                {PROVINCES.map((province) => (
                  <option key={province.name} value={province.name}>
                    {i18n.language === 'km' ? province.nameKh : province.name}
                  </option>
                ))}
              </Select>
            </Field>
            <Field label={t('shop.address.company')} error={error('deliveryCompanyPublicId') ?? (companies.isError ? t('shop.address.companiesFailed') : undefined)}>
              <Select value={form.deliveryCompanyPublicId} onChange={(event) => set('deliveryCompanyPublicId', event.target.value)} disabled={companies.isPending}>
                <option value="">{companies.isPending ? t('common.loading') : t('shop.address.chooseCompany')}</option>
                {companies.data?.map((company) => (
                  <option key={company.publicId} value={company.publicId}>
                    {company.name}
                  </option>
                ))}
              </Select>
            </Field>
          </div>
          <Field label={t('shop.address.branch')} hint={t('shop.address.branchHint')} error={error('courierBranch')}>
            <Input maxLength={150} value={form.courierBranch} onChange={(event) => set('courierBranch', event.target.value)} />
          </Field>
        </>
      )}

      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t('shop.address.label')} hint={t('shop.address.labelHint')} error={error('label')}>
          <Input maxLength={30} value={form.label} onChange={(event) => set('label', event.target.value)} />
        </Field>
        <Field label={t('shop.address.note')} error={error('note')}>
          <Textarea maxLength={1000} rows={2} value={form.note} onChange={(event) => set('note', event.target.value)} />
        </Field>
      </div>

      {!address?.isDefault && (
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" className="h-4 w-4 accent-emerald-700" checked={form.isDefault} onChange={(event) => set('isDefault', event.target.checked)} />
          {t('shop.address.makeDefault')}
        </label>
      )}

      {apiError && !pinServerError && (
        <div role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
          <p>{apiError.message ?? t('common.errorGeneric')}</p>
          {otherErrors.length > 0 && (
            <ul className="mt-1 list-disc pl-5">
              {otherErrors.map((message) => (
                <li key={message}>{message}</li>
              ))}
            </ul>
          )}
        </div>
      )}

      <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        {onCancel && (
          <Button variant="secondary" onClick={onCancel} disabled={save.isPending}>
            {t('common.cancel')}
          </Button>
        )}
        <Button type="submit" loading={save.isPending}>
          {t('shop.address.save')}
        </Button>
      </div>
    </form>
  )
}
