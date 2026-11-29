import { describe, expect, it } from 'vitest'
import en from '@/i18n/en.json'
import km from '@/i18n/km.json'

/** Flattens to dotted keys; plural forms (key_one / key_other) count as one key, since Khmer has only "other". */
function keys(node: unknown, prefix = ''): string[] {
  if (typeof node !== 'object' || node === null) return [prefix.replace(/_(one|other)$/, '')]
  return Object.entries(node).flatMap(([key, value]) => keys(value, prefix ? `${prefix}.${key}` : key))
}

describe('account translations', () => {
  it('accountSection_everyEnglishKey_hasKhmer', () => {
    const khmer = new Set(keys(km.account))
    expect([...new Set(keys(en.account))].filter((key) => !khmer.has(key))).toEqual([])
  })
})
