import { expect, it } from 'vitest'
import type { ReportExamples } from '../types/reports'
import examples from './reportExamples.json'

it('reconciles the dashboard examples with the two delivered orders', () => {
  const { sales, byProvince, byDeliveryType, topProducts, lowStock } = examples as ReportExamples
  for (const rows of [sales.buckets, byProvince.content, byDeliveryType.content]) {
    expect(rows.reduce((total, row) => total + row.deliveredOrders, 0)).toBe(2)
  }
  expect(sales.buckets.reduce((sum, row) => sum + row.revenueUsd, 0)).toBe(20.5)
  expect(sales.revenueUsd).toBe(20.5)
  expect(topProducts.content.map(row => row.unitsSold)).toEqual([3, 2])
  expect(lowStock.content[0].publicId).toBe(topProducts.content[1].productId)
})
