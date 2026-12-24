import { chromium } from 'playwright'
import assert from 'node:assert/strict'

const browser = await chromium.launch({ executablePath: process.env.CHROMIUM })
try {
  const page = await browser.newPage()
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  const health = page.waitForResponse(r => r.url().endsWith('/health'))
  await page.goto((process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173') + '/')
  assert.deepEqual(await (await health).json(), { status: 'ready' })
  await page.getByText('Server ready', { exact: true }).waitFor()
  assert.deepEqual(errors, [])
} finally {
  await browser.close()
}
