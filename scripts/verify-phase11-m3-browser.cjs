// Run against an isolated Vite + Spring instance with synthetic accounts only.
const assert = require('node:assert/strict')
const { chromium } = require('playwright-core')

const origin = 'http://localhost:5173'

async function exercise(page, role, language, width) {
  const route = role !== 'customer' ? '/admin/chat' : '/chat'
  const password = process.env['M3_' + role.toUpperCase() + '_PASSWORD']
  assert(password, 'Missing synthetic account password')
  await page.goto(origin + '/login?next=' + route)
  await page.evaluate(lang => localStorage.setItem('psar.language', lang), language)
  await page.reload()
  await page.locator('input[type=email]').fill(role + '@m3.test')
  const field = page.locator('input[type=password]')
  await field.fill(password)
  await field.press('Enter')
  await page.waitForURL(origin + route + '**')

  const km = language === 'km'
  const question = (km ? 'ស្វែងរកទំនិញ ' : 'Find products ') + 'm3-empty-' + width
  const box = page.locator('textarea')
  await box.fill(question)
  await box.press('Enter')
  const answer = page.locator('[role=log] article p').nth(1)
  const expected = km ? 'រកមិនឃើញទំនិញទេ។' : 'No matching products found.'
  assert.equal(await answer.innerText(), expected)
  await page.reload()
  await box.waitFor()
  assert.equal(await page.locator('[role=log] article p').first().innerText(), question)
  assert.equal(await answer.innerText(), expected)

  if (process.env.M3_LIVE_POLICY === 'true') {
    await box.fill(km ? 'តើការបង្វិលកុំព្យូទ័រយួរដៃមានលក្ខខណ្ឌអ្វីខ្លះ?' : 'What is the return condition for laptops?')
    const stream = page.waitForResponse(r => r.request().method() === 'POST' &&
      r.url().endsWith('/messages') && r.headers()['content-type']?.includes('text/event-stream'))
    await box.press('Enter')
    assert((await stream).ok())
    const reply = page.locator('[role=log] article').nth(3)
    await reply.locator('button').nth(1).waitFor()
    for (const [index, term] of ['seven days', 'unopened'].entries()) {
      assert((await reply.innerText()).includes(term))
      await reply.locator('button').filter({ hasText: new RegExp((index + 1) + '$') }).click()
      const dialog = page.getByRole('dialog')
      await dialog.getByText(term, { exact: false }).waitFor()
      await page.keyboard.press('Escape')
      await dialog.waitFor({ state: 'hidden' })
    }
    await Promise.all([page.waitForResponse(r => r.url().endsWith('/auth/refresh') && r.ok()), page.reload()])
    await reply.locator('button').nth(1).waitFor()
  }

  // Optional pre-existing transcript with the two-page synthetic returns policy.
  if (process.env.M3_CITATION_THREAD) {
    await page.getByText(process.env.M3_CITATION_THREAD, { exact: true }).first().click()
    const links = page.locator('[role=log] article button')
    for (const [i, text] of ['seven days', 'unopened'].entries()) {
      await links.nth(i).press('Enter')
      const dialog = page.getByRole('dialog')
      await dialog.getByText(text, { exact: false }).waitFor()
      await page.keyboard.press('Escape')
      await dialog.waitFor({ state: 'hidden' })
    }
  }
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))

  await page.goto(origin + '/')
  await page.locator('button[aria-haspopup=menu]').last().click()
  await page.locator('button[role=menuitem]').last().click()
  await page.waitForFunction(() => !localStorage.getItem('psar.refreshToken'))
  await page.goto(origin + route)
  await page.waitForURL('**/login**')
}

async function main() {
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH })
  console.log('Chromium', browser.version(), 'citations', Boolean(process.env.M3_CITATION_THREAD), 'live policy', process.env.M3_LIVE_POLICY === 'true')
  try {
    for (const role of ['customer', 'admin', 'staff']) {
      for (const language of ['en', 'km']) {
        for (const width of [375, 1440]) {
          const page = await browser.newPage({ viewport: { width, height: width === 375 ? 812 : 900 } })
          page.setDefaultTimeout(10000)
          try {
            await exercise(page, role, language, width)
            console.log(role, language, width, 'PASS')
          } catch (error) {
            // Never include credentials, response payloads or Playwright input call logs.
            console.error(role, language, width, 'FAIL', error.name, error.stack.split('\n').find(line => line.includes('at exercise')))
            process.exitCode = 1
          } finally {
            await page.close()
          }
        }
      }
    }
  } finally {
    await browser.close()
  }
}

main().catch(error => {
  console.error('Browser setup failed', error.name)
  process.exitCode = 1
})
