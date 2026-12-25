import { expand } from './updates.mjs'
import { chromium } from 'playwright'
import assert from 'node:assert/strict'

const browser = await chromium.launch({ executablePath: process.env.CHROMIUM })
const errors = []

async function play(mobile) {
  const page = await browser.newPage({
    viewport: mobile ? {width: 390,height: 844} : {width: 1280,height: 900},
    deviceScaleFactor: mobile ? 2 : 1,
    hasTouch: mobile, isMobile: mobile
  })
  await page.addInitScript(() => {
    window.observedBoards = new Set()
    window.gridDraws = 0
    const fill = CanvasRenderingContext2D.prototype.fillRect
    CanvasRenderingContext2D.prototype.fillRect = function(...args) {
      if (args[2] === 0.97) window.gridDraws++
      return fill.apply(this,args)
    }
    window.ResizeObserver = class extends ResizeObserver {
      observe(node, options) {
        this.node = node
        if (node instanceof HTMLCanvasElement) window.observedBoards.add(node)
        super.observe(node, options)
      }
      disconnect() {
        window.observedBoards.delete(this.node)
        super.disconnect()
      }
    }
  })
  page.on('pageerror', e => errors.push(e.message))
  page.setDefaultTimeout(9000)
  const button = name => page.getByRole('button',{name,exact:true})
  const click = name => button(name).click()
  const see = text => page.getByText(text,{exact:true}).first().waitFor()
  const placement = page.getByLabel('Placement grid')
  const target = page.getByLabel('Target grid')
  const shots = []
  const snapshots = []
  let fullBytes = 0, updateBytes = 0
  page.on('websocket', ws => {
    ws.on('framereceived', ({payload}) => {
      if (!payload.toString().startsWith('{')) return
      const msg = JSON.parse(payload)
      if (msg.event?.type === 'Update') {
        const full = expand(snapshots.at(-1),msg)
        snapshots.push(full)
        fullBytes += Buffer.byteLength(JSON.stringify(full))
        updateBytes += Buffer.byteLength(payload)
      }
      if (msg.event?.type === 'Snapshot') snapshots.push(msg)
      if (msg.event?.type === 'Failed') errors.push(msg.event.reason)
    })
    ws.on('framesent', ({payload}) => {
      if (!payload.toString().startsWith('{')) return
      const cmd = JSON.parse(payload)
      if (cmd.action?.type === 'Fire') shots.push(cmd)
    })
  })
  async function cell(grid, n, x, y) {
    await grid.scrollIntoViewIfNeeded()
    const {width,height} = await grid.boundingBox()
    const position = {x: (x+1.5)*width/(n+1), y: (y+1.5)*height/(n+1)}
    if (mobile) await grid.tap({position})
    else await grid.click({position})
  }
  async function checkWater(expected) {
    await page.waitForFunction(cells => {
      const canvas = document.querySelector('.deployment canvas')
      const ctx = canvas.getContext('2d')
      const water = []
      for (let y=0;y<4;y++) for (let x=0;x<4;x++) {
        const [r,g,b] = ctx.getImageData((x+1.5)*canvas.width/5,(y+1.5)*canvas.height/5,1,1).data
        if (r===84 && g===125 && b===146) water.push(String.fromCharCode(65+x)+(y+1))
      }
      return water.join() === cells
    },expected.join())
  }
  async function leave() {
    await click('Leave')
    await page.getByRole('dialog').getByText('Leave',{exact:true}).click()
    await see('New game')
  }
  try {
    await page.goto((process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173') + '/')
    await click('Play as guest')
    await see('Connected')
    await click('Start bot game')
    await see('Fleet placement')
    if (!mobile) {
      await page.waitForFunction(() => gridDraws >= 100)
      const before = await page.evaluate(() => gridDraws)
      const box = await placement.boundingBox()
      await page.mouse.move(box.x+box.width/2,box.y+box.height/2)
      await page.mouse.move(box.x+box.width*0.8,box.y+box.height*0.8,{steps:10})
      assert.equal(await page.evaluate(() => gridDraws),before)
      // Compare the hover preview without moving the pointer or focusing the grid.
      const preview = () => placement.evaluate(canvas => new Promise(resolve =>
        requestAnimationFrame(() => requestAnimationFrame(() => resolve(canvas.toDataURL())))))
      const original = await preview()
      await page.keyboard.press('r')
      assert(await preview() !== original, 'R should rotate the preview')
      await page.keyboard.press('Shift+r')
      assert(await preview() === original, 'Shift+R should reverse the rotation')
      await page.keyboard.press('Alt+r')
      assert(await preview() === original, 'Modified browser shortcuts should be ignored')
    }
    await click('Rotate')
    await cell(placement,10,9,9)
    await see('0 / 3')
    await cell(placement,10,0,9)
    await see('1 / 3')
    await cell(placement,10,0,8)
    await see('1 / 3')
    await click('Undo')
    await see('0 / 3')
    await click('Auto-place')
    await see('3 / 3')
    assert(await button('Confirm fleet').isEnabled())
    await page.setViewportSize(mobile ? {width:360,height:800} : {width:980,height:850})
    await page.waitForFunction(() => {
      const c = document.querySelector('canvas')
      return c.width === Math.round(c.getBoundingClientRect().width * devicePixelRatio)
    })
    await click('Clear')
    await see('0 / 3')
    await leave()
    assert.equal(await page.locator('canvas').count(),0)
    assert.equal(await page.evaluate(() => observedBoards.size),0)
    await click('Remove Ranger')
    await click('Remove Skeeter')
    await page.getByLabel('Board size').selectOption('4')
    if (mobile) {
      await click('Add Submarine')
      await page.getByLabel('Radar on first kill').check()
    } else await page.getByLabel('Shots per turn').selectOption('5')
    await page.getByLabel('Time per player').selectOption('1')
    await click('Start bot game')
    await cell(placement,4,0,0)
    await checkWater(['B1','A2','B2'])
    await click('Undo')
    await checkWater([])
    await cell(placement,4,0,0)
    if (mobile) {
      await cell(placement,4,3,3)
      await checkWater(['B1','A2','B2','C3','D3','C4'])
    }
    await click('Confirm fleet')
    await see('Your turn · 1')
    await page.waitForFunction(() => document.querySelector('.home .clock')?.textContent === '00:59')
    const oldGrid = await target.elementHandle()
    await click('Mark')
    await cell(target,4,1,1)
    await page.waitForFunction(node => !node.isConnected,oldGrid)
    await see('Mark')
    assert.equal(await page.evaluate(() => observedBoards.size),2)
    assert.equal(snapshots.at(-1).event.view.marks.length,1)
    await page.reload()
    await see('Your turn · 1')
    assert.equal(snapshots.at(-1).event.view.marks.length,1)
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
    await cell(target,4,0,0)
    await see(mobile ? 'Fire 1/1' : 'Fire 1/5')
    await cell(target,4,0,0)
    await see(mobile ? 'Fire 0/1' : 'Fire 0/5')
    for (let turn=1; turn<=18; turn++) {
      const current = snapshots.at(-1)
      const view = current.event.view
      const used = new Set()
      for (const play of view.mine) for (const shot of play.turnAttacks) {
        const c = shot.coordinateOpt
        if (shot.attackType.Simple) used.add(c.y*4+c.x)
      }
      for (const [c,mark] of view.marks) if (mark.Water) used.add(c.y*4+c.x)
      const cells = Array.from({length:16},(_,i) => i).filter(i => !used.has(i))
      const n = Math.min(view.attacks.length, cells.length)
      assert(n > 0)
      for (const index of cells.slice(0,n)) await cell(target,4,index%4,Math.floor(index/4))
      const label = view.attacks[0].Radar ? 'Radar' : 'Fire'
      await click(label+' '+n+'/'+n)
      await page.waitForFunction(previous => {
        const heading = document.querySelector('.match h1')?.textContent
        return heading && heading !== previous && heading !== 'Opponent’s turn'
      }, 'Your turn · '+view.turn.currentTurn+(view.turn.extraTurn ? 'a' : ''))
      assert.equal(shots.length,turn)
      assert.equal(shots.at(-1).revision,current.revision)
      if (snapshots.at(-1).event.view.winner) break
    }
    if (mobile) assert(snapshots.at(-1).event.view.incoming.length > 0)
    await page.locator('.enemy summary').click()
    assert.equal(await page.locator('.enemy .logline').count(), shots.length)
    for (const side of ['.enemy','.home'])
      assert.equal(await page.locator(side+' .damage .shape').count(), mobile ? 2 : 1)
    const defeated = snapshots.at(-1).event.view.winner === 'Bot' ? '.home' : '.enemy'
    assert.equal(await page.locator(defeated+' .damage .lost .shape').count(), mobile ? 2 : 1)
    await page.locator(defeated+' .turn-focus .lost .shape').first().waitFor()
    const firstTurn = page.locator('.enemy .logline').last()
    await firstTurn.click()
    assert.equal(await firstTurn.getAttribute('aria-pressed'),'true')
    const result = snapshots.at(-1)
    assert(result.event.view.winner)
    assert(updateBytes > 0 && updateBytes < fullBytes)
    console.log('Update bytes vs full snapshots',updateBytes,fullBytes)
    await see(result.event.view.winner === 'Bot' ? 'Defeat' : 'Victory')
    await click('Rematch')
    await see('Fleet placement')
    await see(mobile ? '4 × 4 · 2 ships' : '4 × 4 · 1 ship')
    assert.notEqual(snapshots.at(-1).game,result.game)
    await see(mobile ? '0 / 2' : '0 / 1')
    await leave()
    assert.equal(await page.locator('canvas').count(),0)
    assert.equal(await page.evaluate(() => observedBoards.size),0)
    console.log(mobile ? 'Touch' : 'Desktop', 'completed in',shots.length,'turns')
  } catch (e) {
    console.error((await page.locator('body').innerText()).slice(0,600),errors)
    throw e
  } finally { await page.close() }
}
try {
  await play(false)
  await play(true)
  assert.deepEqual(errors,[])
} finally { await browser.close() }
