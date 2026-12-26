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

test('four weeks use exact doses, last choices, capped credit and effort rests', async t=>{
  const v=await visit(t,'weeks')
  const totals=[]
  const span=86400000
  for (let week=0;week<4;week++){
    const sets={}, durations=[]
    for(let day=1;day<=6;day++){
      const s=v.state()
      assert.equal(s.program.day,day)
      assert.equal(s.program.intro,week<2)
      const preview=s.day.preview
      assert.equal(preview.slots.length,day===1 || day===6 ? 5 : 6)
      const weekly=Object.fromEntries(s.muscles.map(m=>[m.muscle,m.weekHalfSets/2]))
      const add=(e,n)=>{
        for(const m of [e.muscle,...e.helpers]){
          const credit=m===e.muscle?n:n/2
          sets[m]=(sets[m]??0)+credit
          weekly[m]+=credit
          assert.ok(weekly[m]<=16,m)
        }
      }
      for(const slot of preview.slots){
        const p=s.program.cards.find(c=>c.key===slot.programKey)
        assert.equal(slot.plannedSets,p.sets)
        if(week<2) assert.ok(slot.plannedSets<=2)
        add(slot.exercise,slot.plannedSets)
      }
      if(day===1) add(s.catalog.suitcase_carry.exercise,2)
      totals.push(preview.slots.reduce((sum,slot)=>sum+slot.plannedSets,day===1?2:0))
      assert.ok(totals.slice(-6).reduce((a,b)=>a+b,0)<=110)
      await v.start()
      const effort=['OK','EASY','HARD','OK'][week]
      while(v.state().active.position){
        const {position,currentSlot,extras}=v.state().active
        const bike=extras.find(e=>e.moveId.startsWith('bike_') && e.state==='OPEN')
        if(bike){
          assert.equal(day,6)
          assert.deepEqual([bike.sets,bike.seconds,bike.restSeconds],[10,15,45])
          await v.ok({type:'finishExtra',id:bike.id,easy:false})
        }
        if(position.isWarmup){await v.work();continue}
        const e=currentSlot.exercise
        const load=e.loadType==='BODYWEIGHT'?0:20000
        await v.ok({type:'logSet',at:position,loadGrams:load,reps:e.repMax,rating:effort},'Saved')
        if(v.state().active.position)assert.equal(v.state().timer.totalSeconds,{EASY:60,HARD:120,OK:90}[effort])
        await v.send({type:'skip'})
      }
      if(day===1){
        const carry=v.state().active.extras.find(e=>e.moveId==='suitcase_carry')
        assert.deepEqual([carry.sets,carry.seconds,carry.perSide],[2,30,true])
        await v.ok({type:'finishExtra',id:carry.id,easy:false,loadGrams:5000})
      }
      durations.push(v.state().active.preview.durationMinutes)
      await v.finish()
      if(day===1)assert.equal(v.state().history[0].extras.find(e=>e.moveId==='suitcase_carry').loadGrams,5000)
      await v.advance(day===6?2*span:span)
    }
    console.log(JSON.stringify({week:week+1,sets,durations,work:totals.slice(-6)}))
  }
})
