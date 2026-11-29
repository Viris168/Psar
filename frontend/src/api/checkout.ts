import { api } from '@/api/client'
import type { CheckoutQuote, CheckoutRequest, CheckoutResponse, QuoteParams } from '@/types/shop'

/** What the cart would cost with this address / method / codes. Every number comes from the backend. */
export async function fetchQuote(params: QuoteParams): Promise<CheckoutQuote> {
  const { data } = await api.get<CheckoutQuote>('/checkout/quote', {
    params: {
      addressPublicId: params.addressPublicId,
      paymentMethod: params.paymentMethod,
      couponCode: params.couponCode || undefined,
      voucherCode: params.voucherCode || undefined,
    },
  })
  return data
}

/** Places the order from the cart (one transaction on the backend; the cart is emptied). */
export async function placeOrder(request: CheckoutRequest): Promise<CheckoutResponse> {
  const { data } = await api.post<CheckoutResponse>('/checkout', request)
  return data
}
