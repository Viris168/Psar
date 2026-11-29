import { api } from '@/api/client'
import type { Cart } from '@/types/api'

// Step 0 adds fetchCart for the header count; Agent A adds the rest of the cart API here.

/** My cart at current prices (CUSTOMER). */
export async function fetchCart(): Promise<Cart> {
  const { data } = await api.get<Cart>('/cart')
  return data
}

/** Adds `quantity` of a product (added to what is already in the cart). Returns the whole cart. */
export async function addCartItem(productPublicId: string, quantity: number): Promise<Cart> {
  const { data } = await api.post<Cart>('/cart/items', { productPublicId, quantity })
  return data
}

/** Sets a line's quantity (1–99). */
export async function updateCartItem(productPublicId: string, quantity: number): Promise<Cart> {
  const { data } = await api.put<Cart>(`/cart/items/${productPublicId}`, { quantity })
  return data
}

export async function removeCartItem(productPublicId: string): Promise<Cart> {
  const { data } = await api.delete<Cart>(`/cart/items/${productPublicId}`)
  return data
}

export async function clearCart(): Promise<void> {
  await api.delete('/cart')
}
