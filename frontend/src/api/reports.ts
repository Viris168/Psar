import { api } from '@/api/client'
import type { PageResponse } from '@/types/api'
import type {
  DeliveryTypeReportResponse, LowStockResponse, ProvinceReportResponse, ReportGrouping,
  ReportRange, SalesReportResponse, TopProductResponse,
} from '@/types/reports'

export async function fetchSales(range: ReportRange, groupBy: ReportGrouping) {
  const { data } = await api.get<SalesReportResponse>('/admin/reports/sales', { params: { ...range, groupBy } })
  return data
}

async function fetchPage<T>(path: string, page: number, range?: ReportRange) {
  const { data } = await api.get<PageResponse<T>>(path, { params: { ...range, page, size: 20 } })
  return data
}

export const fetchTopProducts = (range: ReportRange, page: number) =>
  fetchPage<TopProductResponse>('/admin/reports/top-products', page, range)

export const fetchByProvince = (range: ReportRange, page: number) =>
  fetchPage<ProvinceReportResponse>('/admin/reports/by-province', page, range)

export const fetchByDeliveryType = (range: ReportRange, page: number) =>
  fetchPage<DeliveryTypeReportResponse>('/admin/reports/by-delivery-type', page, range)

export const fetchLowStock = (page: number) =>
  fetchPage<LowStockResponse>('/admin/inventory/low-stock', page)
