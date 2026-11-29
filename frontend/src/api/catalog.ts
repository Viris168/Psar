import { api } from '@/api/client'
import type { Category, PageResponse, ProductCard } from '@/types/api'

export interface ProductQuery {
  /** Category slug; omitted = every category */
  category?: string
  page?: number
  size?: number
}

/** Active categories as a tree (public). */
export async function fetchCategories(): Promise<Category[]> {
  const { data } = await api.get<Category[]>('/public/categories')
  return data
}

/** Active products, newest first (public). */
export async function fetchProducts(query: ProductQuery = {}): Promise<PageResponse<ProductCard>> {
  const { data } = await api.get<PageResponse<ProductCard>>('/public/products', {
    params: { category: query.category, page: query.page ?? 0, size: query.size ?? 20 },
  })
  return data
}
