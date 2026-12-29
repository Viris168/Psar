import purchaseWire from '../../../backend/src/test/resources/ai/purchase.sse?raw'
import successWire from '../../../backend/src/test/resources/ai/success.sse?raw'
import failureWire from '../../../backend/src/test/resources/ai/failure.sse?raw'
import { expect, it } from 'vitest'
import { failure, purchase, streamFixture, success } from './chatFixtures'

for (const [name, events] of Object.entries({ success, failure })) {
  it(`matches the Java ${name} stream with split UTF-8 and batched events`, async () => {
    const expected = name === 'success' ? successWire : failureWire
    for (const size of [1, 4096]) {
      expect(await new Response(streamFixture(events, size)).text()).toBe(expected)
    }
  })
}

it('keeps costs out of a waiting proposal', async () => {
  const wire = await new Response(streamFixture(purchase)).text()
  expect(wire).toBe(purchaseWire)
  expect(wire).toContain('"quantity":5')
  expect(wire).not.toContain('unitCost')
})
