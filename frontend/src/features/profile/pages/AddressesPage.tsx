import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { deleteAddress, fetchAddresses, setDefaultAddress } from '@/api/addresses'
import { queryKeys } from '@/api/queryKeys'
import { Button, Card, ConfirmDialog, EmptyState, ErrorState, LoadingState, useToast } from '@/components/ui'
import { useAddressCompanyNames } from '@/features/profile/components/AddressCompanies'
import { AddressForm } from '@/features/profile/components/AddressForm'
import { AddressSummary } from '@/features/profile/components/AddressSummary'
import { apiErrorMessage } from '@/lib/apiError'
import type { Address } from '@/types/shop'

/** At most 10 per customer (backend rule). */
const MAX_ADDRESSES = 10

type Editing = { mode: 'new' } | { mode: 'edit'; address: Address } | null

export function AddressesPage() {
  const { t } = useTranslation()
  const toast = useToast()
  const queryClient = useQueryClient()
  const addresses = useQuery({ queryKey: queryKeys.addresses, queryFn: fetchAddresses })
  const companyNames = useAddressCompanyNames(addresses.data)
  const [editing, setEditing] = useState<Editing>(null)
  const [deleting, setDeleting] = useState<Address | null>(null)

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: queryKeys.addresses })
    void queryClient.invalidateQueries({ queryKey: queryKeys.quotes })
  }
  const onError = (error: unknown) => toast.error(apiErrorMessage(error, t('common.errorGeneric')))
  const makeDefault = useMutation({ mutationFn: (publicId: string) => setDefaultAddress(publicId), onSuccess: refresh, onError })
  const remove = useMutation({
    mutationFn: (publicId: string) => deleteAddress(publicId),
    onSuccess: () => {
      setDeleting(null)
      toast.success(t('shop.address.deleted'))
      refresh()
    },
    onError,
  })

  const saved = () => {
    toast.success(t('shop.address.saved'))
    setEditing(null)
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-2xl font-semibold">{t('shop.address.title')}</h1>
        {!editing && addresses.data && addresses.data.length > 0 && (
          <Button onClick={() => setEditing({ mode: 'new' })} disabled={addresses.data.length >= MAX_ADDRESSES}>
            {t('shop.address.add')}
          </Button>
        )}
      </div>
      {addresses.data && addresses.data.length >= MAX_ADDRESSES && <p className="text-sm text-gray-500">{t('shop.address.max', { n: MAX_ADDRESSES })}</p>}

      {editing && (
        <Card>
          <h2 className="mb-4 text-lg font-semibold">{editing.mode === 'new' ? t('shop.address.addTitle') : t('shop.address.editTitle')}</h2>
          <AddressForm key={editing.mode === 'edit' ? editing.address.publicId : 'new'} address={editing.mode === 'edit' ? editing.address : undefined} onSaved={saved} onCancel={() => setEditing(null)} />
        </Card>
      )}

      {addresses.isPending && <LoadingState />}
      {addresses.isError && <ErrorState error={addresses.error} onRetry={() => void addresses.refetch()} />}
      {addresses.data?.length === 0 && !editing && (
        <EmptyState title={t('shop.address.empty')} description={t('shop.address.emptyHint')} action={<Button onClick={() => setEditing({ mode: 'new' })}>{t('shop.address.add')}</Button>} />
      )}
      {addresses.data && addresses.data.length > 0 && (
        <ul className="grid gap-3 md:grid-cols-2">
          {addresses.data.map((address) => (
            <li key={address.publicId}>
              <Card className="flex h-full flex-col gap-3">
                <AddressSummary address={address} companyName={address.deliveryCompanyPublicId != null ? companyNames.get(address.deliveryCompanyPublicId) : undefined} />
                <div className="mt-auto flex flex-wrap gap-2">
                  <Button variant="secondary" size="sm" onClick={() => setEditing({ mode: 'edit', address })}>
                    {t('shop.address.edit')}
                  </Button>
                  {!address.isDefault && (
                    <Button variant="secondary" size="sm" loading={makeDefault.isPending && makeDefault.variables === address.publicId} disabled={makeDefault.isPending} onClick={() => makeDefault.mutate(address.publicId)}>
                      {t('shop.address.setDefault')}
                    </Button>
                  )}
                  <Button variant="ghost" size="sm" className="text-red-700" onClick={() => setDeleting(address)}>
                    {t('shop.address.delete')}
                  </Button>
                </div>
              </Card>
            </li>
          ))}
        </ul>
      )}

      <ConfirmDialog
        open={deleting !== null}
        title={t('shop.address.deleteTitle')}
        tone="danger"
        confirmLabel={t('shop.address.delete')}
        pending={remove.isPending}
        onCancel={() => setDeleting(null)}
        onConfirm={() => deleting && remove.mutate(deleting.publicId)}
      >
        {deleting && <AddressSummary address={deleting} />}
      </ConfirmDialog>
    </div>
  )
}
