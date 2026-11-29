import { describe, expect, it } from 'vitest'
import { notificationTarget } from '@/features/notifications/notificationLink'

describe('notificationTarget', () => {
  it('notificationTarget_orderLink_opensMyOrderPage', () => {
    expect(notificationTarget('/orders/abc-123')).toBe('/account/orders/abc-123')
  })

  it('notificationTarget_membershipAndPointsLinks_openAccountPages', () => {
    expect(notificationTarget('/subscription')).toBe('/account/membership')
    expect(notificationTarget('/points')).toBe('/account/points')
    expect(notificationTarget('/promotions')).toBeNull()
  })

  it('notificationTarget_otherInAppPath_keptAsIs', () => {
    expect(notificationTarget('/account/membership')).toBe('/account/membership')
  })

  it('notificationTarget_externalOrEmpty_isNull', () => {
    expect(notificationTarget('https://evil.test/orders/1')).toBeNull()
    expect(notificationTarget('//evil.test')).toBeNull()
    expect(notificationTarget(null)).toBeNull()
  })
})
