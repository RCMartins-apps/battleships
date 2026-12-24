import { chromium } from 'playwright'
import assert from 'node:assert/strict'

const browser = await chromium.launch({executablePath: process.env.CHROMIUM})
const site = (process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173') + '/'
const errors = []
const button = (page, name) => page.getByRole('button',{name,exact:true})
const click = (p,name) => button(p,name).click()
const see = (p,text) => p.getByText(text,{exact:true}).first().waitFor()
const link = (p,name) => p.getByRole('link',{name,exact:true}).click()
const name = 'Ada'+Date.now().toString().slice(-6)
const peer = 'Ben'+name.slice(3)
async function open(player, width) {
  const page = await browser.newPage({viewport:{width,height:900}})
  page.setDefaultTimeout(9000)
  page.on('pageerror', e => { errors.push(e.message); console.error(e.message) })
  if (player === peer) {
    // NamedRules as written by the old fleets-N cookie encoder.
    const preset = {name:'Coastal',rules:{
      boardSize:{x:8,y:8},gameFleet:{shipCounterList:[[{id:0},[2,0]]]},
      defaultTurnAttacks:[{Simple:{}}],gameBonuses:[],timeLimit:{WithoutRuleTimeLimit:{}}
    }}
    await page.context().addCookies([
      {url:site,name:'fleetsCounter',value:'1'},
      {url:site,name:'fleets-0',value:JSON.stringify(preset)}
    ])
  }
  await page.goto(site)
  await see(page,'Server ready')
  if (player) {
    await page.getByPlaceholder('Player name').fill(player)
    await click(page,'Play')
  } else await click(page,'Play as guest')
  await see(page,'Connected')
  return page
}
async function leave(p) {
  await click(p,'Leave')
  await p.getByRole('dialog').getByText('Leave',{exact:true}).click()
  await see(p,'New game')
}
try {
  const a = await open(name,1240)
  const b = await open(peer,390)
  await click(b,'Coastal')
  assert.equal(await b.getByLabel('Board size').inputValue(),'8')
  await see(b,'2 ships')
  await click(b,'PT')
  await see(b,'Novo jogo')
  await b.reload()
  await see(b,'Ligado')
  assert(await b.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  await click(b,'EN')
  await link(a,'Puzzles')
  await link(a,'Multiplayer')
  await a.getByPlaceholder('Player name').fill(peer)
  await click(a,'Send invitation')
  await click(b,'Accept')
  await a.getByPlaceholder('Message').fill('Your turn')
  await click(a,'Send')
  await b.getByRole('log').getByText('Your turn').waitFor()
  await b.reload()
  await b.getByRole('log').getByText('Your turn').waitFor()
  await click(b,'PT')
  await click(b,'EN')
  await b.getByPlaceholder('Message').fill('Understood')
  await click(b,'Send')
  await a.getByRole('log').getByText('Understood').waitFor()
  assert.equal(await a.getByRole('log').locator('p').count(),2)
  await leave(a)
  await see(b,'New game')
  await link(a,'Against bots')
  await click(a,'Add Submarine')
  await a.getByLabel('Board size').selectOption('9')
  await a.getByLabel('Shots per turn').selectOption('2')
  await a.getByLabel('Time per player').selectOption('3')
  await a.getByLabel('Turn allowance').selectOption('15')
  await a.getByLabel('Radar on first kill').check()
  await a.getByPlaceholder('Preset name').fill('Patrol')
  await click(a,'Save')
  await a.reload()
  await click(a,'Patrol')
  assert.equal(await a.getByLabel('Board size').inputValue(),'9')
  assert.equal(await a.getByLabel('Shots per turn').inputValue(),'2')
  assert.equal(await a.getByLabel('Time per player').inputValue(),'3')
  assert.equal(await a.getByLabel('Turn allowance').inputValue(),'15')
  assert(await a.getByLabel('Radar on first kill').isChecked())
  await click(a,'PT')
  await see(a,'4 navios')
  await click(a,'EN')
  await click(a,'Start bot game')
  await see(a,'9 × 9 · 4 ships')
  await a.reload()
  await see(a,'9 × 9 · 4 ships')
  await leave(a)
  await click(a,'Delete')
  await a.reload()
  await see(a,'Connected')
  assert.equal(await button(a,'Patrol').count(),0)
  await click(a,name+' · Log out')
  await see(a,'Join the game')
  await click(a,'Play as guest')
  await see(a,'Connected')
  assert.deepEqual(errors,[])
  console.log('Phase 5 browser checks passed')
} catch(error) {
  for (const context of browser.contexts()) for(const page of context.pages())
    console.error((await page.locator('body').innerText()).slice(0,600))
  throw error
} finally {
  await browser.close()
}
