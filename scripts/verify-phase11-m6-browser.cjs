// Synthetic API fixtures. Only a loopback Vite dev server is allowed to receive browser traffic.
const assert = require('node:assert/strict')
const { mkdir } = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright-core')
const origin = 'http://127.0.0.1:5186'
const output = process.env.M6_SCREENSHOTS
const local = {
  name: 'LOCAL', requests: 70, successes: 70, failures: 0, blocked: 0, limited: 0,
  input: 0, cached: 0, output: 0, spend: 0, held: 0, unknown: 0, unreserved: 0,
  p50: 50, p95: 150, p99: 180,
}
const model = {
  name: 'DEFAULT', requests: 30, successes: 23, failures: 5, blocked: 1, limited: 2,
  input: 12340, cached: 5620, output: 1020, spend: 0.08, held: 0.005, unknown: 1,
  unreserved: 0, p50: 910, p95: 3440, p99: 5110,
}
const today = { ...model, name: 'all', requests: 100, successes: 93, p50: 75, p95: 3260 }
const report = {
  asOf: '2026-12-29T13:30:00Z', dailyLimit: 0.1, remaining: 0.015, today,
  routes: [local, model], models: [{...local, name: 'local'}, {...model, name: 'synthetic-model'}],
  cohorts: [{ ...today, name: 'CONTROL' }],
  days: [0.037, 0.044, 0.019, 0.035, 0.065, 0.048, 0.08].map((spend, i) =>
    ({date: '2026-12-' + (23 + i), spend, unknown: Number(i === 6)})),
  cache: { referenceHits: 75, referenceMisses: 25, vectorHits: 4, vectorMisses: 1 },
  thresholds: { budgetPercent: 80, failurePercent: 5, providerP95Ms: 3000 },
}
const empty = {
  ...report, today: { ...local, requests: 0, successes: 0, p50: null, p95: null, p99: null },
  routes: [], models: [], cohorts: [], days: [], dailyLimit: null, remaining: null,
  cache: { referenceHits: 0, referenceMisses: 0, vectorHits: 0, vectorMisses: 0 },
}

async function exercise(browser, language, width, role) {
  const page = await browser.newPage({ viewport: { width, height: width < 500 ? 812 : 900 }, serviceWorkers: 'block' })
  page.setDefaultTimeout(7000)
  const strings = require('../frontend/src/i18n/' + language + '.json').aiMetrics
  let state = 'data', calls = 0
  const errors = []
  page.on('pageerror', e => errors.push(e.name))
  await page.addInitScript(({ language, role }) => {
    localStorage.setItem('psar.language', language)
    if (role) localStorage.setItem('psar.refreshToken', 'synthetic')
  }, { language, role })
  await page.route('**/*', route => {
    const url = new URL(route.request().url())
    if (url.origin !== origin) return route.abort()
    if (!url.pathname.startsWith('/api/')) return route.continue()
    if (url.pathname === '/api/auth/refresh') return route.fulfill({ json: { accessToken: 'fixture', refreshToken: 'fixture' } })
    if (url.pathname === '/api/me') return route.fulfill({ json: {
      publicId: 'fixture', email: 'test@example.invalid', role, fullName: 'Demo User', language, pointsBalance: 0,
    } })
    if (url.pathname !== '/api/admin/ai/metrics') return route.fulfill({ status: 404 })
    calls++
    if (state === 'denied') return route.fulfill({ status: 403, json: { message: 'private body' } })
    return route.fulfill({ json: state === 'empty' ? empty : report })
  })
  try {
    await page.goto(origin + '/admin/ai-metrics')
    if (role !== 'ADMIN') {
      await page.waitForURL(url => url.pathname === (role ? '/' : '/login'))
      assert.equal(calls, 0)
      assert.equal(await page.getByText('synthetic-model').count(), 0)
      return
    }
    await page.getByRole('heading', { name: strings.title, exact: true }).waitFor()
    await page.getByText('synthetic-model').waitFor()
    await page.evaluate(() => document.fonts.ready)
    assert.equal(await page.locator('html').getAttribute('lang'), language)
    assert.equal(await page.locator('main table').count(), 3)
    assert.equal(await page.locator('main [role=alert] li').count(), 4)
    const values = await page.locator('main dd').allTextContents()
    assert.deepEqual(values, ['100', '$0.08', '$0.005', '$0.015 / $0.10', '12340', '5620', '1020', '94.9%'])
    const content = await page.locator('main').innerText()
    for (const text of ['75.0%', '80.0%', 'CONTROL', '3440', '5110', 'LOCAL', 'DEFAULT']) assert(content.includes(text), text)
    assert(!content.includes('aiMetrics.'))
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'document overflow')
    if (output) await page.screenshot({ path: path.join(output, language + '-' + width + '.png'), fullPage: true })
    const refresh = page.getByRole('button', { name: strings.refresh, exact: true })
    state = 'denied'
    await refresh.click()
    await page.getByText(strings.error, { exact: true }).waitFor()
    assert.equal(await page.locator('main table, main dd').count(), 0)
    assert(!(await page.locator('main').innerText()).includes('private body'))
    state = 'empty'
    await refresh.click()
    await page.locator('main').getByText(strings.empty, { exact: true }).waitFor()
    assert.equal(await page.locator('main table, main [role=alert]').count(), 0)
    assert.deepEqual(errors, [])
  } finally {
    await page.close()
  }
}

async function main() {
  if (output) await mkdir(output, { recursive: true })
  const browser = await chromium.launch({executablePath: process.env.CHROMIUM_PATH})
  console.log('Chromium', browser.version(), 'synthetic API')
  try {
    for (const language of ['en', 'km']) for (const width of [375, 1440]) {
      for (const role of ['ADMIN', 'STAFF', 'CUSTOMER', 'MANAGER', null]) {
        await exercise(browser, language, width, role)
        console.log('PASS', language, width, role ?? 'anonymous')
      }
    }
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
