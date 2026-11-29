import type { AdminOrderDetail, AdminOrderListItem } from '@/types/adminOrders'

/** A CITY order as GET /api/admin/orders/{id} returns it; override what the test is about. */
export function adminOrder(overrides: Partial<AdminOrderDetail> = {}, delivery: Partial<AdminOrderDetail['delivery']> = {}): AdminOrderDetail {
  return {
    publicId: 'order-1',
    orderNo: 'PS-20261129-0001',
    status: 'CONFIRMED',
    paymentMethod: 'CASH_ON_DELIVERY',
    paymentStatus: null,
    expiresAt: null,
    note: null,
    createdAt: '2026-11-29T03:00:00Z',
    customer: { publicId: 'cust-1', email: 'dara@psar.test', fullName: 'Dara' },
    assignedDriver: null,
    assignedAt: null,
    items: [{ productName: 'Jasmine rice 5kg', sku: 'RICE-5', quantity: 2, freeQuantity: 0, unitPrice: 7.5, discountAmount: 0, lineTotal: 15 }],
    money: { subtotal: 15, productDiscount: 0, orderDiscount: 0, rewardDiscount: 0, deliveryFee: 1.5, totalAmount: 16.5 },
    promotions: [],
    voucher: null,
    memberOrder: false,
    freeMemberDelivery: false,
    delivery: {
      deliveryType: 'CITY',
      receiverName: 'Dara',
      receiverPhone: '012345678',
      province: 'Phnom Penh',
      shippingAddress: 'No 12, St 271, Toul Tompoung',
      latitude: 11.5449,
      longitude: 104.8922,
      landmark: null,
      deliveryCompanyName: null,
      courierBranch: null,
      trackingNo: null,
      trackingUrl: null,
      ...delivery,
    },
    timeline: [{ status: 'CONFIRMED', note: null, changedBy: null, createdAt: '2026-11-29T03:00:00Z' }],
    ...overrides,
  }
}

/** A PROVINCE KHQR order. */
export function provinceOrder(overrides: Partial<AdminOrderDetail> = {}, delivery: Partial<AdminOrderDetail['delivery']> = {}): AdminOrderDetail {
  return adminOrder(
    { paymentMethod: 'KHQR', paymentStatus: 'SUCCESS', status: 'PAID', ...overrides },
    { deliveryType: 'PROVINCE', province: 'Siem Reap', latitude: null, longitude: null, deliveryCompanyName: 'J&T Express', courierBranch: 'Siem Reap', ...delivery },
  )
}

export function listItem(overrides: Partial<AdminOrderListItem> = {}): AdminOrderListItem {
  return {
    publicId: 'order-1',
    orderNo: 'PS-20261129-0001',
    status: 'CONFIRMED',
    paymentMethod: 'CASH_ON_DELIVERY',
    deliveryType: 'CITY',
    receiverName: 'Dara',
    receiverPhone: '012345678',
    totalAmount: 16.5,
    assignedDriver: null,
    trackingNo: null,
    createdAt: '2026-11-29T03:00:00Z',
    ...overrides,
  }
}
