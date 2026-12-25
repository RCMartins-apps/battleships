import { chromium } from 'playwright'
import assert from 'node:assert/strict'

// Recreate the visible clues from the reported 7x7 board, with no answer data.
const at = name => ({x:name.charCodeAt(0)-65,y:Number(name.slice(1))-1})
function turn(currentTurn,cells,hits) {
  return {turn:{currentTurn},turnAttacks:cells.map(name =>
    ({attackType:{Simple:{}},coordinateOpt:at(name)})),
    hitHints:hits.map(id => id === null ? {Water:{}} : {ShipHit:{shipId:{id},destroyed:false}})}
}
const marks = Array.from({length:7},() => Array.from({length:7},() => [null,{Empty:{}}]))
for (const name of ['A6','A5','F4','G3','B1','B2']) {
  const {x,y} = at(name)
  marks[x][y] = [null,['A6','A5','F4'].includes(name) ? {ShipHit:{}} : {Water:{}}]
}
const mixed = ['D3','E2','F6']
const misses = ['G3','B1','B2']
const clues = {boardSize:{x:7,y:7},gameFleet:{shipCounterList:[4,20,12].map(id=>[{id},[1,0]])},
  initialBoardMarks:marks,puzzleObjective:{CorrectShipBoardMarks:{}},
  turnPlayHistory:[turn(3,mixed,[12,20,null]),turn(2,misses,[null,null,null]),turn(1,['A6','A5','F4'],[4,4,20])]}

const browser = await chromium.launch({executablePath:process.env.CHROMIUM})
try {
  const page = await browser.newPage({viewport:{width:1257,height:1000}})
  page.setDefaultTimeout(6000)
  await page.route('**/api/puzzles',route => route.fulfill({json:{id:'clues',clues,solved:0,total:1000,completed:false}}))
  await page.goto((process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173')+'/')
  await page.getByRole('button',{name:'Play as guest'}).click()
  await page.getByRole('link',{name:'Puzzles'}).click()
  const focus = page.locator('.turn-focus')
  await focus.getByText('2 hits · 1 miss').waitFor()
  for (const name of ['Hole Star','Small Snake'])
    await focus.getByRole('img',{name}).waitFor()
  const grid = page.getByLabel('Puzzle grid')
  async function checkOutline(names) {
    await page.waitForFunction(expected => {
      const canvas = document.querySelector('.puzzle canvas')
      const ctx = canvas.getContext('2d')
      const outlined = []
      for(let x=0;x<7;x++) for(let y=0;y<7;y++) {
        const [r,g,b] = ctx.getImageData((x+1.06)*canvas.width/8,(y+1.5)*canvas.height/8,1,1).data
        if(r<35 && g>95 && g<145 && b>80 && b<135) outlined.push(String.fromCharCode(65+x)+(y+1))
      }
      return outlined.join() === expected
    },[...names].sort().join())
  }
  await checkOutline(mixed)
  for (const name of mixed) {
    const pixel = await grid.evaluate((canvas,{x,y}) => Array.from(canvas.getContext('2d')
      .getImageData((x+1.30)*canvas.width/8,(y+1.5)*canvas.height/8,1,1).data),at(name))
    assert.deepEqual(pixel,[255,221,156,255])
  }
  if (process.env.CLUE_PREVIEW) await page.locator('.puzzle .boards').screenshot({path:process.env.CLUE_PREVIEW})
  await page.getByRole('button',{name:/Turn 2/}).click()
  await checkOutline(misses)
  await page.getByRole("button",{name:/Turn 1/}).click()
  await focus.getByText("×2").waitFor()
  assert.equal(await focus.locator(".shape").count(),2)
  const box = await grid.boundingBox()
  const position = {x:box.width*4.5/8,y:box.height*3.5/8}
  await grid.click({position})
  await page.getByText('Ship cells · 4/14').waitFor()
  await grid.click({position})
  await grid.click({position})
  await page.getByText('Ship cells · 3/14').waitFor()
  await page.setViewportSize({width:390,height:850})
  await page.getByRole('button',{name:'PT'}).click()
  await focus.getByText('2 acertos · 1 falha').waitFor()
  await checkOutline(mixed)
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  console.log('Mixed puzzle clues and selectable turns passed')
} finally { await browser.close() }
