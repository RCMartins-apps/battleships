import { expand } from './updates.mjs'
import { chromium } from 'playwright'
import assert from 'node:assert/strict'

const browser = await chromium.launch({executablePath:process.env.CHROMIUM})
const errors = []
const frames = new Map()
const button = (p,name) => p.getByRole('button',{name,exact:true})
const click = (p,name) => button(p,name).click()
const see = (p,text) => p.getByText(text,{exact:true}).first().waitFor()
const latest = p => frames.get(p).filter(r => r.event.type === 'Snapshot').at(-1)
const suffix = Date.now().toString().slice(-7)
const ada = 'Ada'+suffix
const ben = 'Ben'+suffix

async function open(name,width) {
  const page = await browser.newPage({viewport:{width,height:880}})
  page.setDefaultTimeout(10000)
  frames.set(page,[])
  page.on('pageerror',e => errors.push(e.message))
  page.on('websocket',ws => ws.on('framereceived',({payload}) => {
    if (!payload.toString().startsWith('{')) return
    const reply = JSON.parse(payload)
    if (!reply.event) return
    if (reply.event.type === 'Failed') errors.push(reply.event.reason)
    frames.get(page).push(reply.event.type === 'Update' ? expand(latest(page),reply) : reply)
  }))
  await page.goto((process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173') + '/')
  await page.getByPlaceholder('Player name').fill(name)
  await click(page,'Play')
  await see(page,'Connected')
  return page
}
async function cell(p,grid,x,y) {
  const board = p.getByLabel(grid+' grid')
  await board.scrollIntoViewIfNeeded()
  const box = await board.boundingBox()
  await board.click({position:{x:box.width*(x+1.5)/7,y:box.height*(y+1.5)/7}})
}
async function agree(a,b) {
  await click(a,'Confirm rules')
  await see(b,'Opponent confirmed')
  await click(b,'Confirm rules')
  for (const p of [a,b]) await see(p,'Fleet placement')
}
async function send(p,q,text) {
  await p.getByPlaceholder('Message').fill(text)
  await click(p,'Send')
  await q.getByRole('log').getByText(text).waitFor()
}
try {
  const [a,b] = await Promise.all([open(ada,1180),open(ben,390)])
  await a.getByRole('link',{name:'Multiplayer'}).click()
  await a.getByPlaceholder('Player name').fill(ben)
  await click(a,'Send invitation')
  await click(b,'Accept')
  await click(a,'Set up match')
  await click(b,'Confirm rules')
  await see(a,'Opponent confirmed')
  await click(b,'Withdraw confirmation')
  await see(a,'Waiting for opponent')
  await click(b,'Confirm rules')
  await see(a,'Opponent confirmed')
  await click(a,'Remove Ranger')
  await click(a,'Remove Skeeter')
  await a.getByLabel('Board size').selectOption('6')
  await a.getByLabel('Time per player').selectOption('3')
  await click(a,'Propose changes')
  await see(b,'1 ships')
  await button(b,'Confirm rules').waitFor()
  await b.reload()
  await button(b,'Confirm rules').waitFor()
  assert.equal(await b.getByLabel('Board size').inputValue(),'6')
  await agree(a,b)
  await click(b,'Request rule change')
  await click(a,'Decline')
  await button(b,'Request rule change').waitFor()
  await click(a,'Request rule change')
  await click(b,'Accept')
  await agree(b,a)
  await cell(a,'Placement',0,1)
  await click(a,'Confirm fleet')
  await click(a,'Cancel placement')
  await see(a,'Fleet placement')
  await click(a,'Confirm fleet')
  await see(a,'Waiting for opponent')
  await cell(b,'Placement',4,5)
  await click(b,'Confirm fleet')
  await see(a,'Your turn · 1')
  await see(b,'Opponent’s turn')
  await send(b,a,'Good luck')
  await click(a,'Give opponent 30s')
  await b.locator('.home .clock').getByText('03:30').waitFor()
  await a.reload()
  await see(a,'Your turn · 1')
  await a.getByRole('log').getByText('Good luck').waitFor()
  await cell(a,'Target',2,2)
  await click(a,'Fire 1/1')
  await see(b,'Your turn · 1')
  await b.reload()
  await see(b,'Your turn · 1')
  await cell(b,'Target',3,3)
  await click(b,'Fire 1/1')
  await see(a,'Your turn · 2')
  await cell(a,'Target',4,5)
  await click(a,'Fire 1/1')
  await see(a,'Victory')
  await see(b,'Defeat')
  for (const [page,own,other] of [[a,{x:0,y:1},{x:4,y:5}],[b,{x:4,y:5},{x:0,y:1}]]) {
    const replies = frames.get(page)
    assert(replies.filter(r => r.event.type === 'Snapshot').length >= 7)
    for (const reply of replies) {
      const raw = JSON.stringify(reply)
      assert(!raw.includes('enemyRealBoard') && !raw.includes('puzzleSolution'))
      if (!reply.event.view) continue
      const {view} = reply.event
      assert.deepEqual(view.own.map(p => p.at),view.ready ? [own] : [])
      // Attack coordinates are public, unshot enemy placements are private.
      if (!view.winner || page === b)
        assert(!raw.includes(JSON.stringify(other)))
    }
  }
  await click(a,'Rematch')
  await click(b,'Accept')
  for (const p of [a,b]) {
    await see(p,'Fleet placement')
    assert.deepEqual(latest(p).event.view.own,[])
    assert.deepEqual(latest(p).event.view.mine,[])
  }
  await click(b,'Leave')
  await b.getByRole('dialog').getByText('Leave',{exact:true}).click()
  for (const p of [a,b]) await see(p,'New game')
  assert.deepEqual(errors,[])
  console.log('Multiplayer negotiation, private boards, chat, clock, reconnect, result, rematch and quit passed')
} catch(error) {
  for (const [p,replies] of frames) {
    console.error((await p.locator('body').innerText()).slice(0,600),replies.slice(-3).map(r => r.event.type))
  }
  throw error
} finally {
  await browser.close()
}
