import { chromium } from 'playwright'
import assert from 'node:assert/strict'

const browser = await chromium.launch({executablePath: process.env.CHROMIUM})
const site = (process.env.BATTLESHIPS_ORIGIN ?? 'http://localhost:5173') + '/'
async function tab() {
  const page = await browser.newPage()
  await page.goto(site + 'health')
  return page
}
const session = (page, method, name) => page.evaluate(async ({method, name}) => {
  const res = await fetch('/api/session', {method, body: method === 'POST' ? JSON.stringify({name}) : undefined})
  return [res.status, await res.text()]
}, {method, name})
const connect = page => page.evaluate(() => new Promise(resolve => {
  window.events = []
  const ws = window.socket = new WebSocket('ws://' + location.host + '/ws')
  ws.onmessage = ({data}) => {
    if (ws !== window.socket) return
    const reply = JSON.parse(data)
    window.events.push(reply)
    if (reply.event.type === 'Joined') resolve(true)
  }
  ws.onerror = () => resolve(false)
}))
async function read(page, type) {
  await page.waitForFunction(t => events.some(r => r.event.type === t), type, {timeout: 5000})
  return page.evaluate(t => events.splice(events.findIndex(r => r.event.type === t), 1)[0], type)
}
const send = (page, id, action, game, revision) => page.evaluate(cmd => socket.send(JSON.stringify(cmd)),
  {version: 1, id, action, game, revision})
try {
  const [a,b,c] = await Promise.all([tab(), tab(), tab()])
  assert.equal(await connect(c), false)
  assert.equal((await session(c, 'POST', 'Bot'))[0], 400)
  assert.equal((await session(a, 'POST', 'Ida'))[0], 200)
  assert.equal((await session(b, 'POST', 'ida'))[0], 400)
  assert.equal((await session(b, 'POST', 'Bob'))[0], 200)
  assert.equal((await session(c, 'POST'))[0], 200)
  assert.equal((await session(a, 'GET'))[1], '{"name":"Ida"}')
  assert.equal(await a.evaluate(() => document.cookie.includes('battle=')), false)
  for (const page of [a,b,c]) assert(await connect(page))
  await send(a, '1', {type:'Invite', name:'Bob', rematch:false})
  assert.equal((await read(b, 'Invitation')).event.from, 'Ida')
  await send(b, '2', {type:'Accept', name:'Ida', answer:true})
  const {game} = await read(a, 'Answer')
  assert(game)
  assert.equal((await read(b, 'Ack')).game, game)
  await send(c, '3', {type:'History'}, game)
  await read(c, 'Failed')
  for (let i=0; i<2; ++i) await send(a, '4', {type:'Say', text:' hello '}, game)
  assert.deepEqual((await read(b,'Chat')).event.messages, [{author:'Ida',text:'hello'}])
  assert(await connect(b))
  await send(b, '5', {type:'History'}, game)
  assert.deepEqual((await read(b,'Chat')).event.messages, [{author:'Ida',text:'hello'}])
  // A chat burst should be refused without taking down either connection.
  await a.evaluate(game => {
    for (let i=0;i<12;i++)
      socket.send(JSON.stringify({version:1,id:'chat'+i,game,action:{type:'Say',text:'Hi'}}))
  }, game)
  assert.equal((await read(a,'Failed')).event.reason,'Busy')
  assert.equal((await session(a, 'DELETE'))[0], 204)
  await read(b, 'Closed')
  const at = {x:0,y:0}
  const rules = {boardSize:{x:1,y:1},gameFleet:{shipCounterList:[[{id:0},[1,0]]]},
    defaultTurnAttacks:[{Simple:{}}],gameBonuses:[],timeLimit:{WithoutRuleTimeLimit:{}}}
  await send(c, 'bot', {type:'Bot', rules})
  const initial = await read(c,'Snapshot')
  assert.deepEqual(initial.event.view.own, [])
  assert.equal(initial.event.view.opponent, 'Bot')
  await send(c,'place',{type:'Place',ships:[{id:{id:0},rotation:0,at}]},initial.game,initial.revision)
  const playing = await read(c,'Snapshot')
  const fire = {type:'Fire',turn:playing.event.view.turn,shots:[{attackType:{Simple:{}},coordinateOpt:at}]}
  await send(c,'fire',fire,initial.game,playing.revision)
  const end = await read(c,'Snapshot')
  assert.equal(end.event.view.winner, (await read(c,'Joined')).event.session.name)
  await send(c,'quit',{type:'Quit'},initial.game)
  await read(c,'Closed')
  for (const page of [b,c]) assert.equal((await session(page, "DELETE"))[0], 204)
  assert.equal((await session(a, 'GET'))[0], 401)
  assert.equal(await connect(a), false)
  console.log('Sessions, invitations, private chat, deduplication, reconnect, bot game and logout passed')
} finally {
  await browser.close()
}
