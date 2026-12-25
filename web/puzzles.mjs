import { chromium } from 'playwright'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { join } from 'node:path'

const folder = process.env.BATTLESHIPS_PUZZLES
assert(folder, 'Set BATTLESHIPS_PUZZLES to the test server fixture directory')
const browser = await chromium.launch({executablePath:process.env.CHROMIUM})
const page = await browser.newPage({viewport:{width:390,height:850}})
page.setDefaultTimeout(10000)
const errors = []
page.on('pageerror', e => errors.push(e.message))
const click = name => page.getByRole('button',{name,exact:true}).click()
// Keep the scripted 50-request journey below the five requests/second refill
// rate even when a hosted runner can click faster than a human player.
let nextRequest = 0
async function reply(action, reveal=false) {
  const delay = nextRequest - performance.now()
  if (delay > 0) await new Promise(resolve => setTimeout(resolve,delay))
  nextRequest = performance.now() + 210
  const wait = page.waitForResponse(r => r.url().endsWith('/api/puzzles'))
  await action()
  const response = await wait
  assert.equal(response.status(),200)
  const data = await response.json()
  assert(!JSON.stringify(data).includes('puzzleSolution'))
  assert.equal(Boolean(data.solution),reveal)
  return data
}
try {
  await page.goto((process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173') + '/')
  assert.equal((await page.request.post((process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173') + '/api/puzzles',{
    headers:{Origin:process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173'},data:{type:'Next'}
  })).status(),401)
  await click('Play as guest')
  await page.getByText('Connected',{exact:true}).waitFor()
  let data = await reply(() => page.getByRole('link',{name:'Puzzles'}).click())
  const seen = new Set()
  const grid = page.getByLabel('Puzzle grid')
  while (seen.size < data.total) {
    assert(!seen.has(data.id))
    seen.add(data.id)
    assert.equal((await reply(() => click('Check answer'))).correct,false)
    await page.getByText('Try again',{exact:true}).waitFor()
    // Only the test runner has access to the private answer file.
    assert.match(data.id,/^[a-z0-9-]+$/)
    const file = JSON.parse(await readFile(join(folder,data.id+'.json'),'utf8'))
    const {ships,boardSize} = file.puzzleSolution.CorrectShipBoardMarksSolution.board
    await grid.scrollIntoViewIfNeeded()
    const box = await grid.boundingBox()
    for (const {position,ship} of ships) for (const {x,y} of ship.pieces) {
      await grid.click({position:{
        x:box.width*(1.5+position.x+x)/(boardSize.x+1),
        y:box.height*(1.5+position.y+y)/(boardSize.y+1)
      }})
    }
    for (let i=0;i<2;i++) {
      const result = await reply(() => click('Check answer'))
      assert(result.correct)
      assert.equal(result.solved,seen.size)
      await page.getByText('Correct!',{exact:true}).waitFor()
    }
    data = await reply(() => click('Next puzzle'))
  }
  assert(seen.has('submarine') && seen.size > 1)
  const restored = await reply(() => page.reload())
  assert.equal(restored.solved,seen.size)
  page.once('dialog',d => d.accept())
  await reply(() => click('Reveal'),true)
  await page.getByText('Solution',{exact:true}).waitFor()
  await click('PT')
  await page.getByLabel('Grelha do desafio').waitFor()
  assert.deepEqual(errors,[])
  console.log('Legacy and generated puzzles passed:',seen.size)
} catch(e) {
  console.error(await page.locator('body').innerText(),errors)
  throw e
} finally {
  await browser.close()
}
