import { api } from '@/api/client'
import type { Cart } from '@/types/api'

// Step 0 adds fetchCart for the header count; Agent A adds the rest of the cart API here.

/** My cart at current prices (CUSTOMER). */
export async function fetchCart(): Promise<Cart> {
  const { data } = await api.get<Cart>('/cart')
  return data
}
