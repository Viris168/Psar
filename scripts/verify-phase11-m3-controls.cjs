// Only run against the isolated synthetic M3 store. Document modes change its public policies.
const mode = process.argv[2]
if (!['upload', 'replace', 'withdraw', 'retry', 'both', 'stop', 'memory'].includes(mode))
  throw Error('Expected a synthetic M3 controls scenario')
const { chromium } = require('playwright-core'),
  assert = require('node:assert/strict')
const origin = 'http://localhost:5173'
;(async () => {
  const b = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH })
  const p = await b.newPage()
  p.setDefaultTimeout(50000)
  p.on('dialog', (d) => d.accept())
  const button = (name) => p.getByRole('button', { name, exact: true })
  const click = (name) => button(name).click()
  const login = async (role, path, lang = 'en') => {
    await p.goto(origin + '/login?next=' + path)
    await p.evaluate((l) => localStorage.setItem('psar.language', l), lang)
    await p.reload()
    await p.locator('input[type=email]').fill(role + '@m3.test')
    await p.locator('input[type=password]').fill(process.env['M3_' + role.toUpperCase() + '_PASSWORD'])
    await p.locator('input[type=password]').press('Enter')
    await p.waitForURL(origin + path + '**')
  }
  const logout = async () => {
    await p.goto(origin + '/')
    await p.locator('button[aria-haspopup=menu]').last().click()
    await p.locator('button[role=menuitem]').last().click()
    await p.waitForFunction(() => !localStorage.getItem('psar.refreshToken'))
  }
  const send = async (text) => {
    const box = p.locator('textarea')
    await box.fill(text)
    await box.press('Enter')
  }
  try {
    if (['upload', 'replace', 'withdraw', 'retry'].includes(mode)) {
      await login('admin', '/admin/documents')
      if (mode === 'withdraw') {
        await click('Withdraw')
        await button('Withdraw').waitFor({ state: 'hidden' })
      } else if (mode === 'retry') {
        await click('Retry')
        await button('Retry').waitFor({ state: 'hidden' })
      } else {
        if (mode === 'replace') await click('Replace')
        await p
          .locator('input[type=file]')
          .setInputFiles(
            process.env.M3_PDF_DIR + '/' + (mode === 'upload' ? 'seven' : 'fourteen') + '.pdf',
          )
        await p.locator('form button[type=submit]').last().click()
        await p.getByText(mode === 'upload' ? /seven.pdf · v1/ : /fourteen.pdf · v2/).waitFor()
      }
      console.log(mode, 'PASS')
    } else if (mode === 'memory') {
      await login('customer', '/chat')
      await click('Chat memory')
      await click('Enable memory')
      await button('Turn off and forget').waitFor()
      await p.keyboard.press('Escape')
      await send('remember brand Lenovo')
      await p.locator('article').nth(1).waitFor()
      await click('Chat memory')
      const sel = p.locator('dialog select,[role=dialog] select')
      assert.equal(await sel.inputValue(), 'Lenovo')
      await Promise.all([
        p.waitForResponse((r) => r.request().method() === 'PATCH' && r.ok()),
        sel.selectOption('Dell'),
      ])
      await p.keyboard.press('Escape')
      await click('Chat memory')
      await p.waitForFunction(
        () => document.querySelector('[role=dialog] select,dialog select')?.value === 'Dell',
      )
      await click('Forget')
      await sel.waitFor({ state: 'detached' })
      await click('Turn off and forget')
      await button('Enable memory').waitFor()
      console.log('memory PASS')
    } else {
      for (const lang of mode === 'both' ? ['en', 'km'] : [mode === 'stop' ? 'en' : mode]) {
        await login(lang === 'en' ? 'customer' : 'staff', lang === 'en' ? '/chat' : '/admin/chat', lang)
        const start = Date.now()
        await send(
          lang === 'en'
            ? 'Laptops return policy including the deadline and conditions?'
            : 'តើការបង្វិលកុំព្យូទ័រយួរដៃមានកាលកំណត់និងលក្ខខណ្ឌអ្វីខ្លះ?',
        )
        if (mode === 'stop') {
          await click('Stop')
          await click('Retry')
          console.log('stop retry clicked')
        }
        const links = p.locator('[role=log] article button')
        await links.nth(1).waitFor()
        console.log(lang, 'rendered', Date.now() - start)
        for (const term of ['seven days', 'unopened']) {
          const i = term === 'seven days' ? 1 : 2
          await links.filter({ hasText: new RegExp(i + '$') }).click()
          await p.getByRole('dialog').getByText(term, { exact: false }).waitFor()
          await p.keyboard.press('Escape')
        }
        await Promise.all([
          p.waitForResponse((r) => r.url().includes('/auth/refresh') && r.ok()),
          p.reload(),
        ])
        await links.nth(1).waitFor()
        await logout()
        console.log(lang, 'sources + refresh + logout PASS')
      }
    }
  } catch (e) {
    console.log(
      e.name,
      e.stack
        .split('\n')
        .filter((x) => x.includes('verify-phase11-m3-controls.cjs'))
        .at(-1),
    )
    process.exitCode = 1
  } finally {
    await b.close()
  }
})()
