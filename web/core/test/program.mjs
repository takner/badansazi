import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import { createCore, indexedDBPort } from '../build/dist/core.mjs'
import { test } from 'node:test'
import assert from 'node:assert/strict'

import { now, zone, answers, onboard, entry } from './training.mjs'

// Simulate ordered, paginated, idempotent HTTP responses. No network access.
function server() {
  const log = [], ids = new Set()
  const transport = async ({ cursor, transactions, deviceId, schema }) => {
    assert.equal(schema, 7)
    const applied = []
    for (const { id, changes } of transactions) {
      if (!ids.has(id)) {
        for (const change of changes) log.push({ ...change, seq: log.length + 1, deviceId, receipt:id })
        ids.add(id)
      }
      applied.push(id)
    }
    const changes = log.slice(cursor, cursor + 4)
    cursor += changes.length
    return { status: 200, data: { applied, changes, cursor, more: cursor < log.length } }
  }
  return { transport, log }
}

async function visit(t, name) {
  let time=Date.parse(now()), c
  const {transport}=server()
  const reopen=async()=>{
    if(c) await c.close()
    c=await createCore({port:await indexedDBPort(name),transport,zone,deviceNumber:42,autoSync:false,now:()=>new Date(time).toISOString()})
  }
  await reopen()
  t.after(()=>c.close())
  await onboard(c)
  const state=()=>c.getState(), send=cmd=>c.dispatch(cmd)
  const ok=async(cmd,type='Ok')=>{
    const r=await send(cmd)
    assert.equal(r.type,type,JSON.stringify([cmd,r]))
    return r
  }
  const advance=async n=>{time+=n;await ok({type:'refresh'})}
  const start=async()=>{
    const {day,program}=state()
    await ok({type:'start',picks:day.muscles.map(m=>({muscle:m.muscle,exerciseIds:m.picked})),programDay:program.day,
      timed:program.timed,variant:'FULL',confirmedSameDay:true},'Started')
    assert.deepEqual(state().active.preview.slots,day.preview.slots)
  }
  const work=async(grams,reps,rating='OK')=>{
    const {target}=state().active
    await ok({...entry(c),loadGrams:grams??target.loadGrams??5000,reps:reps??target.reps,rating},'Saved')
    await send({type:'skip'})
  }
  const warm=async()=>{while(state().active.position?.isWarmup)await work()}
  const finish=()=>ok({type:'finish'},'Finished')
  return {state,send,ok,reopen,advance,start,work,warm,finish,transport}
}

test('weekly default follows local weekdays, free day, midnight and missed dates', async t=>{
  const v=await visit(t,'calendar')
  const day=()=>v.state().program.day
  assert.equal(day(),1)
  assert.deepEqual(v.state().preferredLifts,{})
  await v.ok({type:'setFreeDay',day:'MONDAY'})
  assert.equal(day(),5)
  await v.advance(86400000-1124)
  assert.equal(day(),5)
  await v.advance(1)
  assert.equal(day(),6)
  await v.advance(86400000)
  assert.equal(v.state().day.isFreeDay,true)
  await v.advance(86400000)
  assert.equal(day(),1)
  await v.advance(3*86400000)
  assert.equal(day(),4)
  await v.ok({type:'programDay',day:2})
  assert.equal(day(),2)
  await v.advance(86400000)
  assert.equal(day(),5)
  await v.ok({type:'setAutomatic',on:true})
  await v.reopen()
  assert.equal(v.state().program,null)
  await v.ok({type:'setAutomatic',on:false})
  assert.equal(day(),5)
})

test('every place has its own allowed options and prescription, never an excluded lift',async t=>{
  const v=await visit(t,'prescriptions')
  for(let day=1;day<=6;day++){
    await v.ok({type:'programDay',day})
    const s=v.state(), cards=s.program.cards.filter(p=>Math.floor(p.key/10)===day)
    assert.equal(cards.length,6)
    for(const p of cards){
      assert.ok(p.choices.length>0 && p.choices.length<=5,p.fa)
      assert.ok(p.choices.includes(p.selected))
      for(const id of p.choices){
        if(id.startsWith('bike_')) continue
        const e=s.catalog[id].exercise
        assert.ok(!e.careful && !e.tags.includes('FLOOR_CONTACT'))
      }
      if(p.seconds)continue
      const slot=s.day.preview.slots.find(x=>x.programKey===p.key)
      assert.equal(slot.exercise.id,p.selected)
      assert.deepEqual([slot.plannedSets,slot.exercise.repMin,slot.exercise.repMax],[2,p.low,p.high])
    }
    await v.start()
    await v.finish()
  }
})
