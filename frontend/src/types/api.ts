/** Mirrors com.psar.common.exception.ErrorResponse */
export interface ErrorResponse {
  code: string
  message: string
  details: Record<string, string>
  timestamp: string
}

/** Mirrors com.psar.common.web.PageResponse */
export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type Role = 'ADMIN' | 'MANAGER' | 'STAFF' | 'CUSTOMER'

/** Mirrors com.psar.catalog.dto.response category tree node (GET /public/categories) */
export interface Category {
  slug: string
  name: string
  nameKh: string | null
  imageUrl: string | null
  children: Category[]
}

/** Mirrors a product card (GET /public/products). Money is display only. */
export interface ProductCard {
  publicId: string
  slug: string
  name: string
  nameKh: string | null
  sellPrice: number
  unit: string | null
  inStock: boolean
  mainImageUrl: string | null
  category: { slug: string; name: string; nameKh: string | null }
}
