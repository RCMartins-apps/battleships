import assert from 'node:assert/strict'

// Reconstruct the player's history independently of the Scala.js client.
export function expand(previous, reply) {
  const {base, view} = reply.event
  assert.equal(previous.game, reply.game)
  assert.equal(base, previous.revision)
  assert.equal(reply.revision, base+1)
  assert.deepEqual(view.own, [])
  const old = previous.event.view
  assert.equal(old.round, view.round)
  const marks = new Map([...old.marks,...view.marks].map(pair => [JSON.stringify(pair[0]),pair]))
  return {...reply,event:{type:'Snapshot', rules:previous.event.rules,view:{
    ...view,own:old.own,mine:[...view.mine,...old.mine],incoming:[...view.incoming,...old.incoming],
    marks:[...marks.values()]
  }}}
}
