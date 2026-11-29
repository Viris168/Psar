import { describe, expect, it } from 'vitest'
import { orderActions } from '@/features/admin/lib/orderActions'
import { adminOrder, provinceOrder } from '@/features/admin/test/fixtures'

const driver = { publicId: 'drv-1', email: 'driver@psar.test', fullName: 'Sok Driver' }

describe('orderActions', () => {
  it('orderActions_paidCityOrder_offersProcessingAndDriver', () => {
    const actions = orderActions(adminOrder({ status: 'PAID', paymentMethod: 'KHQR', paymentStatus: 'SUCCESS' }), 'STAFF')

    expect(actions.nextStatuses).toEqual([{ status: 'PROCESSING', blockedBy: null }])
    expect(actions.assignDriver).toBe(true)
    expect(actions.tracking).toBe(false)
  })

  it('orderActions_processingCityWithoutDriver_outForDeliveryBlocked', () => {
    expect(orderActions(adminOrder({ status: 'PROCESSING' }), 'STAFF').nextStatuses).toEqual([{ status: 'OUT_FOR_DELIVERY', blockedBy: 'needsDriver' }])
    expect(orderActions(adminOrder({ status: 'PROCESSING', assignedDriver: driver }), 'STAFF').nextStatuses).toEqual([{ status: 'OUT_FOR_DELIVERY', blockedBy: null }])
  })

  it('orderActions_processingProvince_handedToCourierNeedsTracking', () => {
    const without = orderActions(provinceOrder({ status: 'PROCESSING' }), 'STAFF')
    expect(without.nextStatuses).toEqual([{ status: 'HANDED_TO_COURIER', blockedBy: 'needsTracking' }])
    expect(without.tracking).toBe(true)
    expect(without.assignDriver).toBe(false)

    const withTracking = orderActions(provinceOrder({ status: 'PROCESSING' }, { trackingNo: 'JT123' }), 'STAFF')
    expect(withTracking.nextStatuses).toEqual([{ status: 'HANDED_TO_COURIER', blockedBy: null }])
  })

  it('orderActions_outOrWithCourier_offersDelivered', () => {
    expect(orderActions(adminOrder({ status: 'OUT_FOR_DELIVERY', assignedDriver: driver }), 'STAFF').nextStatuses).toEqual([{ status: 'DELIVERED', blockedBy: null }])
    expect(orderActions(provinceOrder({ status: 'HANDED_TO_COURIER' }, { trackingNo: 'JT1' }), 'STAFF').nextStatuses).toEqual([{ status: 'DELIVERED', blockedBy: null }])
  })

  it('orderActions_pendingPayment_noStepButManagerMayCancel', () => {
    const order = provinceOrder({ status: 'PENDING_PAYMENT', paymentStatus: 'PENDING' })
    expect(orderActions(order, 'STAFF')).toMatchObject({ nextStatuses: [], cancel: false, refund: false })
    expect(orderActions(order, 'MANAGER')).toMatchObject({ nextStatuses: [], cancel: true, refund: false })
  })

  it('orderActions_staff_neverCancelsOrRefunds', () => {
    for (const status of ['CONFIRMED', 'PAID', 'PROCESSING', 'DELIVERED'] as const) {
      const actions = orderActions(provinceOrder({ status }), 'STAFF')
      expect(actions.cancel).toBe(false)
      expect(actions.refund).toBe(false)
    }
  })

  it('orderActions_paidKhqrAtShop_refundNotCancel', () => {
    const actions = orderActions(provinceOrder({ status: 'PROCESSING' }), 'MANAGER')
    expect(actions.cancel).toBe(false)
    expect(actions.refund).toBe(true)
    expect(actions.refundAsksRestock).toBe(false)
  })

  it('orderActions_codBeforeDelivery_cancelNotRefund', () => {
    const actions = orderActions(adminOrder({ status: 'PROCESSING' }), 'ADMIN')
    expect(actions.cancel).toBe(true)
    expect(actions.refund).toBe(false)
  })

  it('orderActions_delivered_refundWithRestockOnly', () => {
    const actions = orderActions(adminOrder({ status: 'DELIVERED', assignedDriver: driver }), 'MANAGER')
    expect(actions).toEqual({ nextStatuses: [], assignDriver: false, tracking: false, cancel: false, refund: true, refundAsksRestock: true })
  })

  it('orderActions_cancelledOrRefunded_nothing', () => {
    for (const status of ['CANCELLED', 'REFUNDED'] as const) {
      expect(orderActions(adminOrder({ status }), 'ADMIN')).toEqual({
        nextStatuses: [],
        assignDriver: false,
        tracking: false,
        cancel: false,
        refund: false,
        refundAsksRestock: false,
      })
    }
  })
})
