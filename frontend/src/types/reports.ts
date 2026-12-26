import type { DeliveryType, PageResponse } from './api'

export interface ReportRange {
  from: string
  to: string
}

export type ReportGrouping = 'DAY' | 'MONTH'

export interface SalesTotals {
  deliveredOrders: number
  revenueUsd: number
}

export interface SalesReportResponse extends SalesTotals {
  buckets: (SalesTotals & { periodStart: string })[]
}

export interface TopProductResponse {
  productId: string
  name: string
  unitsSold: number
}

export interface ProvinceReportResponse {
  province: string
  deliveredOrders: number
}

export interface DeliveryTypeReportResponse {
  deliveryType: DeliveryType
  deliveredOrders: number
}

export interface LowStockResponse {
  publicId: string
  sku: string
  name: string
  quantity: number
  minStock: number
}

export interface ReportExamples {
  range: ReportRange
  sales: SalesReportResponse
  topProducts: PageResponse<TopProductResponse>
  byProvince: PageResponse<ProvinceReportResponse>
  byDeliveryType: PageResponse<DeliveryTypeReportResponse>
  lowStock: PageResponse<LowStockResponse>
}
