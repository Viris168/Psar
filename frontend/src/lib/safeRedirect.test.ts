import { describe, expect, it } from 'vitest'
import { safeNext } from '@/lib/safeRedirect'

describe('safeNext', () => {
  it('keeps paths inside the app', () => {
    expect(safeNext('/products/rice?x=1')).toBe('/products/rice?x=1')
  })

  it('drops other sites and empty values', () => {
    for (const next of ['https://evil.test', '//evil.test', '/\\evil.test', 'javascript:alert(1)', '', null]) {
      expect(safeNext(next)).toBeNull()
    }
  })
})
