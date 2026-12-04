import { api } from '@/api/client'
import type { ProductCard } from '@/types/api'

/** My saved products, most recently saved first (CUSTOMER). */
export async function fetchFavorites(): Promise<ProductCard[]> {
  const { data } = await api.get<ProductCard[]>('/favorites')
  return data
}

/** Saves a product; saving it again does nothing. */
export async function addFavorite(productPublicId: string): Promise<void> {
  await api.put(`/favorites/${productPublicId}`)
}

/** Removes a saved product; removing one that isn't saved does nothing. */
export async function removeFavorite(productPublicId: string): Promise<void> {
  await api.delete(`/favorites/${productPublicId}`)
}
