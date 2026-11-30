import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { fetchAddresses } from '@/api/addresses'
import { fetchCart } from '@/api/cart'
import { fetchQuote, placeOrder } from '@/api/checkout'
import { queryKeys } from '@/api/queryKeys'
import { Button, Card, EmptyState, ErrorState, Field, LoadingState, Textarea } from '@/components/ui'
import { AddressPicker } from '@/features/checkout/components/AddressPicker'
import { CodeField } from '@/features/checkout/components/CodeField'
import { OrderPlaced } from '@/features/checkout/components/OrderPlaced'
import { PaymentMethodPicker } from '@/features/checkout/components/PaymentMethodPicker'
import { QuoteSummary } from '@/features/checkout/components/QuoteSummary'
import { VoucherPicker } from '@/features/checkout/components/VoucherPicker'
import { apiErrorMessage } from '@/lib/apiError'
import type { PaymentMethod } from '@/types/api'
import type { CheckoutRequest, CheckoutResponse, QuoteParams } from '@/types/shop'

/**
 * Address, payment method, coupon, voucher and note → GET /api/checkout/quote on every change → POST /api/checkout.
 * Every number on screen is the quote's; the backend prices the order again when it is placed.
 */
export function CheckoutPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [params] = useSearchParams()

  const cart = useQuery({ queryKey: queryKeys.cart, queryFn: fetchCart })
  const addresses = useQuery({ queryKey: queryKeys.addresses, queryFn: fetchAddresses })

  const [chosenAddress, setChosenAddress] = useState<string | null>(null)
  const [addingAddress, setAddingAddress] = useState(false)
  const [chosenMethod, setChosenMethod] = useState<PaymentMethod>('KHQR')
  const [couponCode, setCouponCode] = useState('')
  const [voucherCode, setVoucherCode] = useState(() => params.get('voucherCode')?.trim().toUpperCase() ?? '')
  const [note, setNote] = useState('')
  const [pickingVoucher, setPickingVoucher] = useState(false)
  const [placeError, setPlaceError] = useState<string | null>(null)
  const [placed, setPlaced] = useState<CheckoutResponse | null>(null)

  // The chosen address while it exists, else the default (the list comes default first).
  const list = addresses.data ?? []
  const address = list.find((a) => a.publicId === chosenAddress) ?? list.find((a) => a.isDefault) ?? list[0] ?? null
  // COD is CITY only: a PROVINCE address always pays by KHQR.
  const paymentMethod: PaymentMethod = address?.deliveryType === 'PROVINCE' ? 'KHQR' : chosenMethod

  const hasItems = (cart.data?.items.length ?? 0) > 0
  const quoteParams: QuoteParams | null = address ? { addressPublicId: address.publicId, paymentMethod, couponCode: couponCode || undefined, voucherCode: voucherCode || undefined } : null
  const quote = useQuery({
    queryKey: quoteParams ? queryKeys.quote(quoteParams) : queryKeys.quotes,
    queryFn: () => fetchQuote(quoteParams!),
    enabled: quoteParams !== null && hasItems && !placed,
    placeholderData: keepPreviousData,
  })

  // A double click must not place two orders: the ref blocks the second click before React re-renders.
  const placing = useRef(false)
  const place = useMutation({
    mutationFn: (request: CheckoutRequest) => placeOrder(request),
    onSuccess: (order) => {
      void queryClient.invalidateQueries({ queryKey: queryKeys.cart })
      if (order.paymentMethod === 'KHQR') {
        if (order.payment) queryClient.setQueryData(queryKeys.orderPayment(order.publicId), order.payment)
        navigate(`/orders/${order.publicId}/pay`, { state: { orderNo: order.orderNo } })
      } else {
        setPlaced(order)
      }
    },
    onError: (error) => {
      placing.current = false
      // 409 stock gone / promotion used up, 422 coupon or voucher no longer valid: show why, re-price.
      setPlaceError(apiErrorMessage(error, t('shop.checkout.placeFailed')))
      void queryClient.invalidateQueries({ queryKey: queryKeys.cart })
      void queryClient.invalidateQueries({ queryKey: queryKeys.quotes })
    },
  })

  const onPlace = () => {
    if (placing.current || !address) return
    placing.current = true
    setPlaceError(null)
    place.mutate({
      addressPublicId: address.publicId,
      paymentMethod,
      note: note.trim() || undefined,
      couponCode: couponCode || undefined,
      voucherCode: voucherCode || undefined,
    })
  }

  if (placed) return <OrderPlaced order={placed} />
  if (cart.isPending || addresses.isPending) return <LoadingState />
  if (cart.isError) return <ErrorState error={cart.error} onRetry={() => void cart.refetch()} />
  if (addresses.isError) return <ErrorState error={addresses.error} onRetry={() => void addresses.refetch()} />
  if (!hasItems) {
    return (
      <EmptyState
        title={t('shop.cart.empty')}
        action={
          <Link to="/" className="text-emerald-700 hover:underline">
            {t('shop.cart.browse')}
          </Link>
        }
      />
    )
  }

  const quoteReady = quote.isSuccess && !quote.isPlaceholderData && !quote.isFetching
  const voucherDetail = quote.data?.voucher?.rewardName ?? null
  // The backend refuses an order with a code that doesn't apply (422), so ask to remove it first.
  const codeBlocked = (quote.data?.coupon != null && !quote.data.coupon.applied) || (quote.data?.voucher != null && !quote.data.voucher.applied)

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-2">
        <h1 className="text-2xl font-semibold">{t('shop.checkout.title')}</h1>
        <Link to="/cart" className="text-sm text-emerald-700 hover:underline">
          {t('shop.checkout.editCart')}
        </Link>
      </div>

      <div className="grid gap-4 lg:grid-cols-[1fr_24rem]">
        <div className="space-y-4">
          <AddressPicker addresses={list} selectedId={address?.publicId ?? null} onSelect={setChosenAddress} adding={addingAddress} onAdding={setAddingAddress} />
          <PaymentMethodPicker deliveryType={address?.deliveryType ?? null} value={paymentMethod} onChange={setChosenMethod} />
          <Card className="space-y-4">
            <h2 className="text-lg font-semibold">{t('shop.checkout.codes')}</h2>
            <CodeField id="coupon" label={t('shop.checkout.coupon')} applied={couponCode} onApply={setCouponCode} status={quote.data?.coupon} />
            <CodeField
              id="voucher"
              label={t('shop.checkout.voucher')}
              applied={voucherCode}
              onApply={setVoucherCode}
              status={quote.data?.voucher ? { ...quote.data.voucher, detail: voucherDetail } : null}
              onBrowse={() => setPickingVoucher(true)}
            />
            <VoucherPicker
              open={pickingVoucher}
              onClose={() => setPickingVoucher(false)}
              onPick={(code) => {
                setVoucherCode(code)
                setPickingVoucher(false)
              }}
            />
            <Field label={t('shop.checkout.note')} hint={t('shop.checkout.noteHint')}>
              <Textarea maxLength={500} rows={2} value={note} onChange={(event) => setNote(event.target.value)} />
            </Field>
          </Card>
        </div>

        <Card className="h-fit space-y-4 lg:sticky lg:top-20">
          <h2 className="text-lg font-semibold">{t('shop.checkout.summary')}</h2>
          {!address && <p className="text-sm text-gray-600">{t('shop.checkout.chooseAddressFirst')}</p>}
          {address && quote.isPending && <LoadingState label={t('shop.checkout.pricing')} />}
          {address && quote.isError && <ErrorState error={quote.error} onRetry={() => void quote.refetch()} />}
          {quote.data && !quote.isError && (
            <div aria-busy={quote.isFetching} className={quote.isFetching ? 'opacity-60 transition' : 'transition'}>
              <QuoteSummary quote={quote.data} />
            </div>
          )}
          {placeError && (
            <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
              {placeError}
            </p>
          )}
          {codeBlocked && <p className="text-sm text-amber-700">{t('shop.checkout.removeInvalidCode')}</p>}
          <Button className="w-full" onClick={onPlace} loading={place.isPending} disabled={!quoteReady || addingAddress || codeBlocked}>
            {paymentMethod === 'KHQR' ? t('shop.checkout.placeKhqr') : t('shop.checkout.placeCod')}
          </Button>
          <p className="text-xs text-gray-500">{paymentMethod === 'KHQR' ? t('shop.checkout.khqrAfter') : t('shop.checkout.codAfter')}</p>
        </Card>
      </div>
    </div>
  )
}
