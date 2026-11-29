import { api } from '@/api/client'
import type { Category, PageResponse, ProductCard } from '@/types/api'
import type { ProductDetail, ProductSort } from '@/types/shop'

export interface ProductQuery {
  /** Category slug; omitted = every category */
  category?: string
  /** Search text (name, Khmer name, SKU) */
  q?: string
  /** true = only products in stock */
  inStock?: boolean
  sort?: ProductSort
  page?: number
  size?: number
}

/** Active categories as a tree (public). */
export async function fetchCategories(): Promise<Category[]> {
  const { data } = await api.get<Category[]>('/public/categories')
  return data
}

/** Active products, newest first unless `sort` says otherwise (public). */
export async function fetchProducts(query: ProductQuery = {}): Promise<PageResponse<ProductCard>> {
  const { data } = await api.get<PageResponse<ProductCard>>('/public/products', {
    params: {
      category: query.category,
      q: query.q || undefined,
      inStock: query.inStock || undefined,
      sort: query.sort,
      page: query.page ?? 0,
      size: query.size ?? 20,
    },
  })
  return data
}

/** One active product by slug (public); 404 when missing or inactive. */
export async function fetchProduct(slug: string): Promise<ProductDetail> {
  const { data } = await api.get<ProductDetail>(`/public/products/${encodeURIComponent(slug)}`)
  return data
}
