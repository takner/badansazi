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
  assert.deepEqual(v.state().program.weekdays,[])
  assert.deepEqual(v.state().preferredLifts,{})
  await v.ok({type:'setFreeDay',day:'MONDAY'})
  assert.equal(day(),5)
  assert.deepEqual(v.state().program.weekdays,['TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY'])
  await v.advance(86400000-1124)
  assert.equal(day(),5)
  await v.advance(1)
  assert.equal(day(),6)
  await v.advance(86400000)
  assert.equal(v.state().day.isFreeDay,true)
  assert.equal(day(),1)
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

test('latest finished visit, tie on reps, edit, undo, sync, recovery warning and swap',async t=>{
  const v=await visit(t,'latest')
  const lift='smith_incline_press'
  const pick=(day,key,id)=>v.ok({type:'programDay',day,key,exerciseId:id})
  const card=key=>v.state().program.cards.find(c=>c.key===key)
  assert.equal(card(11).last,null)
  await pick(1,11,lift)
  await v.start()
  await v.warm()
  await v.work(30000,9)
  const first=v.state().active.records.at(-1).id
  await v.ok({type:'logSet',at:v.state().active.position,loadGrams:40000,reps:9,rating:'OK'},'Saved')
  await v.ok({type:'undo',at:v.state().active.undoPosition},'Saved')
  await v.work(20000,12)
  await v.ok({type:'editSet',setId:first,loadGrams:20000,reps:[10],rating:'OK'},'Saved')
  assert.ok(!v.state().best[lift])
  await v.finish()
  await v.ok({type:'programDay',day:4})
  assert.equal(card(43).selected,lift)
  assert.ok(card(43).recoveryDays>0)
  const best={exerciseId:lift,date:'2026-03-21',grams:20000,reps:12}
  assert.deepEqual(card(43).last,best)
  await v.ok({type:'sync'})
  const peer=await createCore({port:await indexedDBPort('weekly-peer'),transport:v.transport,
    zone,now,autoSync:false,deviceNumber:73})
  t.after(()=>peer.close())
  assert.equal((await peer.dispatch({type:'sync'})).type,'Ok')
  assert.deepEqual(peer.getState().best[lift],best)
  assert.deepEqual(peer.getState().program.cards.find(p=>p.key===43).last,best)
  await v.advance(4*86400000)
  await v.ok({type:'programDay',day:1})
  await v.start()
  const other='incline_dumbbell_press'
  const substitutes=await v.send({type:'substitutes',sessionType:'MUSCLE_DAY',slotOrder:0,swaps:{}})
  assert.ok(substitutes.exercises.some(e=>e.id===other))
  assert.ok(substitutes.exercises.every(e=>card(11).choices.includes(e.id)))
  await v.ok({type:'swap',at:v.state().active.position,exerciseId:other},'Saved')
  const slot=v.state().active.currentSlot
  assert.deepEqual([slot.exercise.id,slot.exercise.repMin,slot.exercise.repMax],[other,8,12])
  assert.ok(!v.state().best[other])
  await v.warm()
  await v.work(10000,11)
  await v.finish()
  await v.reopen()
  assert.equal(card(43).selected,other)
  assert.equal(card(11).last.exerciseId,other)
  await v.ok({type:'setAutomatic',on:true})
  await v.ok({type:'sync'})
  await peer.dispatch({type:'sync'})
  assert.equal(peer.getState().program,null)
})

test('top of the place range earns progression and a lighter last visit replaces an old best',async t=>{
  const v=await visit(t,'progress')
  for(let round=0;round<3;round++){
    await v.ok({type:'programDay',day:1,key:11,exerciseId:'smith_incline_press'})
    await v.start()
    await v.warm()
    const slot=v.state().active.currentSlot
    if(round===2)assert.ok(v.state().active.target.loadGrams>50000,JSON.stringify(v.state().active.target))
    for(let i=0;i<slot.plannedSets;i++)await v.work(round===2?40000:50000,slot.exercise.repMax)
    await v.finish()
    await v.advance(3*86400000)
  }
  assert.equal(v.state().best.smith_incline_press.grams,40000)
})

test('each place checks pain, equipment and explicit limits before selection and at start',async t=>{
  const v=await visit(t,'checks')
  const pres=v.state()
  const ids=new Set(pres.program.cards.flatMap(c=>c.choices))
  const tags=[...new Set([...ids].flatMap(id=>pres.catalog[id]?.exercise.tags??[]))]
  await v.ok({type:'setMovementLimits',tags,fromSpecialist:false,noteFa:null})
  for(const p of v.state().program.cards){
    for(const id of p.choices)assert.deepEqual(pres.catalog[id]?.exercise.tags,[])
  }
  await v.ok({type:'setMovementLimits',tags:[],fromSpecialist:false,noteFa:null})
  const items=pres.equipment.map(item=>({...item,available:false}))
  await v.ok({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})
  for(const p of v.state().program.cards)assert.deepEqual(p.choices,[],p.fa)
  await v.ok({type:'save',step:{type:'Gym',items:pres.equipment,dumbbellMode:'PER_HAND'}})
  await v.ok({type:'sync'})
  const db=await indexedDBPort('checks')
  const load=await db.load()
  await db.close()
  const painRows=[...ids].map(exerciseId=>({table:'ExercisePain',key:exerciseId,
    row:{exerciseId,status:'NEEDS_CHECK',lastEvent:now()}}))
  const port=await indexedDBPort('pain-rows')
  const c=await createCore({port:{...port,load:async()=>({...load,rows:[...load.rows,...painRows]})},
    transport:v.transport,zone,now,autoSync:false})
  t.after(()=>c.close())
  for(const p of c.getState().program.cards){
    assert.ok(p.choices.every(id=>!ids.has(id)),p.fa)
    assert.ok(!ids.has(p.selected))
  }
  const result=await c.dispatch({type:'start',variant:'FULL',picks:pres.day.muscles.map(m=>({
    muscle:m.muscle,exerciseIds:m.picked})),confirmedSameDay:true})
  assert.notEqual(result.type,'Started')
})

test('remove and restore a place, timed-only carry and easy bike fallback',async t=>{
  const v=await visit(t,'draft')
  assert.ok(!v.state().muscles.some(m=>m.exerciseIds.includes('suitcase_carry')))
  await v.ok({type:'programDay',day:1,key:11,exerciseId:null})
  assert.equal(v.state().day.preview.slots.length,4)
  await v.ok({type:'programDay',day:1,key:11,exerciseId:'incline_dumbbell_press'})
  assert.equal(v.state().day.preview.slots.length,5)
  await v.ok({type:'setExtras',kind:'SPEED',on:false})
  await v.ok({type:'programDay',day:6})
  assert.equal(v.state().program.timed,'bike_easy')
  await v.start()
  assert.equal(v.state().active.extras.find(e=>e.moveId==='bike_easy').seconds,600)
})

test('carry variations persist the actual weight, reserve volume, and stay out of strength choices',async t=>{
  const v=await visit(t,'timed')
  const card=()=>v.state().program.cards.find(c=>c.key===16)
  const options=card().choices
  assert.deepEqual(options,['suitcase_carry','suitcase_march','suitcase_hold'])
  assert.ok(v.state().muscles.every(m=>m.exerciseIds.every(id=>!options.includes(id))))
  await v.ok({type:'programDay',day:1,key:16,exerciseId:'suitcase_hold'})
  await v.start()
  await v.warm()
  await v.work(20000,10)
  while(v.state().active.position)await v.ok({type:'skipSlot',at:v.state().active.position},'Saved')
  const carry=v.state().active.extras.find(e=>e.moveId==='suitcase_hold')
  const done={type:'finishExtra',id:carry.id,easy:false}
  assert.notEqual((await v.send(done)).type,'Ok')
  await v.ok({...done,loadGrams:6000})
  await v.finish()
  await v.reopen()
  assert.equal(card().last.grams,6000)
  assert.equal(card().selected,'suitcase_hold')
  assert.equal(v.state().muscles.find(m=>m.muscle==='OBLIQUES').weekHalfSets,4)
  await v.ok({type:'programDay',day:1})
  assert.equal(v.state().program.timed,'suitcase_hold')
})

test('adding and removing another muscle leaves each original prescription in place',async t=>{
  const v=await visit(t,'addition')
  const before=v.state().day.preview.slots
  const additions=[{muscle:'LATS',exerciseIds:['lat_pulldown']}]
  await v.ok({type:'programDay',day:1,additions})
  assert.deepEqual(v.state().day.preview.slots.slice(0,-1),before)
  assert.equal(v.state().day.preview.slots.at(-1).exercise.id,'lat_pulldown')
  await v.ok({type:'programDay',day:1,additions:[]})
  assert.deepEqual(v.state().day.preview.slots,before)
})

test('an 18-rep place cannot progress at the catalog ceiling of 15',async t=>{
  const v=await visit(t,'place-range')
  const id='seated_dumbbell_lateral_raise'
  for(let round=0;round<5;round++){
    await v.ok({type:'programDay',day:1,key:11,exerciseId:null})
    await v.start()
    await v.warm()
    const {currentSlot:slot,target}=v.state().active
    assert.equal(slot.exercise.id,id)
    assert.equal(v.state().catalog[id].exercise.repMax,15)
    assert.equal(slot.exercise.repMax,18)
    if(round===2)assert.equal(target.loadGrams,20000)
    if(round===4)assert.ok(target.loadGrams>20000,JSON.stringify(target))
    for(let i=0;i<slot.plannedSets;i++)await v.work(20000,round<2?15:18)
    await v.finish()
    await v.advance(3*86400000)
  }
})

test('exact choices precede named alternatives and other parts, with no duplicate lift on a day',async t=>{
  const v=await visit(t,'wider')
  const card=key=>v.state().program.cards.find(p=>p.key===key)
  assert.deepEqual(card(15).choices,['overhead_cable_triceps_extension','rope_triceps_pushdown',
    'cable_triceps_pushdown','horizontal_cable_triceps_extension'])
  assert.deepEqual(card(45).choices,card(15).choices)
  for(const [key,id] of [[15,'rope_triceps_pushdown'],[21,'one_arm_dumbbell_row'],[32,'lying_leg_curl'],
    [31,'cable_glute_kickback'],[63,'machine_hip_abduction'],[64,'high_bench_stand'],
    [34,'leg_extension'],[66,'captains_chair_knee_raise']]){
    assert.ok(card(key).other.includes(id),id)
    assert.ok(card(key).choices.includes(id),id)
  }
  for(let day=1;day<=6;day++){
    await v.ok({type:'programDay',day})
    const cards=v.state().program.cards.filter(c=>Math.floor(c.key/10)===day)
    for(const c of cards){
      assert.equal(c.choices.length,new Set(c.choices).size)
      for(const other of cards)if(c!==other)assert.ok(!c.choices.includes(other.selected))
    }
  }
  await v.ok({type:'programDay',day:6,key:62,exerciseId:'seated_cable_leg_extension'})
  assert.ok(!card(64).choices.includes('seated_cable_leg_extension'))
  assert.notEqual((await v.send({type:'programDay',day:6,key:64,exerciseId:'seated_cable_leg_extension'})).type,'Ok')
  await v.start()
  const slots=v.state().active.preview.slots
  assert.equal(slots.length,new Set(slots.map(s=>s.exercise.id)).size)
  assert.equal(slots[0].exercise.repMin,8)
})

test('pre-program history only marks, later work overrides kept and preferred tools',async t=>{
  const v=await visit(t,'program-only')
  const press='smith_incline_press', db='incline_dumbbell_press', machine='plate_incline_chest_press'
  const card=key=>v.state().program.cards.find(c=>c.key===key)
  const automatic=async id=>{
    await v.ok({type:'setAutomatic',on:true})
    await v.ok({type:'start',variant:'FULL',confirmedSameDay:true,
      picks:[{muscle:'UPPER_CHEST',exerciseIds:[id]}]},'Started')
    await v.warm()
    await v.work(20000,10)
    await v.finish()
    await v.advance(4*86400000)
    await v.ok({type:'setAutomatic',on:false})
  }
  await automatic(press)
  assert.equal(card(11).last.exerciseId,press)
  assert.equal(card(11).selected,db)
  assert.equal(card(43).selected,db)
  await v.start()
  await v.ok({type:'swap',at:v.state().active.position,exerciseId:machine},'Saved')
  await v.ok({type:'preferSwap',at:v.state().active.position,exerciseId:machine})
  await v.finish()
  assert.equal(card(11).selected,machine)
  assert.equal(card(11).last.exerciseId,press)
  await v.ok({type:'programDay',day:1,key:11,exerciseId:press})
  await v.start()
  await v.warm()
  await v.work(25000,11)
  await v.finish()
  await v.advance(4*86400000)
  await v.reopen()
  assert.equal(v.state().preferredLifts.UPPER_CHEST,machine)
  assert.equal(card(11).selected,press)
  assert.equal(card(43).selected,press)
  assert.ok(!card(44).choices.includes(press))
  await automatic(db)
  await v.reopen()
  assert.equal(card(11).selected,db)
  assert.equal(card(43).selected,db)
  assert.equal(card(11).last.exerciseId,db)
})

test('two overlapping places retain the row, the real triceps alternative repeats across days',async t=>{
  const v=await visit(t,'repeat-parts')
  const card=key=>v.state().program.cards.find(c=>c.key===key)
  await v.ok({type:'programDay',day:2,key:21,exerciseId:'one_arm_dumbbell_row'})
  await v.start()
  await v.warm()
  await v.work(10000,10)
  while(v.state().active.position.slotOrder<3)
    await v.ok({type:'skipSlot',at:v.state().active.position},'Saved')
  await v.warm()
  await v.work(5000,11)
  await v.finish()
  assert.equal(card(53).selected,'one_arm_dumbbell_row')
  await v.advance(4*86400000)
  await v.ok({type:'programDay',day:1,key:15,exerciseId:'rope_triceps_pushdown'})
  await v.start()
  while(v.state().active.position.slotOrder<4)
    await v.ok({type:'skipSlot',at:v.state().active.position},'Saved')
  await v.warm()
  await v.work(15000,11)
  await v.finish()
  assert.equal(card(45).selected,'rope_triceps_pushdown')
  assert.equal(card(45).last.grams,15000)
  await v.ok({type:'setMovementLimits',tags:['OVERHEAD'],fromSpecialist:false,noteFa:null})
  assert.ok(!card(45).choices.includes('overhead_cable_triceps_extension'))
})

async function isolate(v,id){
  const day=2
  await v.ok({type:'programDay',day})
  for(const c of v.state().program.cards.filter(c=>Math.floor(c.key/10)===day))
    await v.ok({type:'programDay',day,key:c.key,exerciseId:null})
  const muscle=v.state().catalog[id].exercise.muscle
  await v.ok({type:'programDay',day,additions:[{muscle,exerciseIds:[id]}]})
  await v.start()
  assert.equal(v.state().active.currentSlot.exercise.id,id)
}

for(const id of ['high_bench_stand','supported_squat','supported_calf_raise','supported_hip_abduction',
  'supported_toe_tap','bench_push_up','back_extension_45']){
  test('repetitions only through ramp, log, edit and return: '+id,async t=>{
    const v=await visit(t,'unloaded-'+id)
    await isolate(v,id)
    const active=()=>v.state().active
    assert.equal(active().target.loadGrams,0)
    assert.ok(active().preview.warmup.ramp.every(r=>!r.loadGrams))
    const log=grams=>v.send({type:active().position.isWarmup?'logWarmup':'logSet',
      at:active().position,loadGrams:grams,reps:10,rating:'OK'})
    assert.equal((await log(5000)).cause,'INVALID_LOAD')
    await v.warm()
    assert.equal((await log(-5000)).cause,'INVALID_LOAD')
    assert.equal((await log(5000)).cause,'INVALID_LOAD')
    await v.work(0,10)
    assert.equal(active().target.loadGrams,0)
    const setId=active().records.at(-1).id
    const port=await indexedDBPort('unloaded-'+id)
    assert.equal((await port.load()).rows.find(r=>r.table==='SetLog' && r.row.id===setId).row.suggestedLoadGrams,0)
    await port.close()
    const edit={type:'editSet',setId,loadGrams:5000,reps:[11],rating:'OK'}
    assert.equal((await v.send(edit)).cause,'INVALID_LOAD')
    await v.ok({...edit,loadGrams:0},'Saved')
    await v.work(0,11)
    await v.finish()
    await v.advance(4*86400000)
    await isolate(v,id)
    await v.warm()
    assert.equal(active().target.loadGrams,0)
    assert.ok(active().target.reps>=active().currentSlot.exercise.repMin)
    assert.equal(v.state().catalog[id].repsOnly,true)
  })
}

test('a synced legacy bench load stays in history and cannot seed a new set',async t=>{
  const v=await visit(t,'bench-peer')
  const id='high_bench_stand'
  await isolate(v,id)
  await v.warm()
  await v.work(0,10)
  await v.finish()
  await v.ok({type:'sync'})
  const legacy=async req=>{
    const result=structuredClone(await v.transport(req))
    for(const r of result.data.changes)
      if(r.table==='SetLog' && r.row?.exerciseId===id)r.row.loadGrams=5000
    return result
  }
  const peer=await createCore({port:await indexedDBPort('bench-receiver'),transport:legacy,
    zone,now:()=>new Date(Date.parse(now())+4*86400000).toISOString(),autoSync:false,deviceNumber:73})
  t.after(()=>peer.close())
  assert.equal((await peer.dispatch({type:'sync'})).type,'Ok')
  assert.equal(peer.getState().history[0].records.at(-1).loadGrams,5000)
  await peer.dispatch({type:'programDay',day:3,key:34,exerciseId:id})
  for(const key of [31,32,33])await peer.dispatch({type:'programDay',day:3,key,exerciseId:null})
  assert.equal((await peer.dispatch({type:'start',variant:'FULL',picks:null,confirmedSameDay:true})).type,'Started')
  while(peer.getState().active.position.isWarmup){
    assert.equal((await peer.dispatch({...entry(peer),loadGrams:0})).type,'Saved')
    await peer.dispatch({type:'skip'})
  }
  assert.equal(peer.getState().active.currentSlot.exercise.id,id)
  assert.equal(peer.getState().active.target.loadGrams,0)
})

test('automatic fallback keeps unsent program work, editing, last choice and the next day',async t=>{
  const v=await visit(t,'fallback')
  const active=()=>v.state().active
  const id='seated_dumbbell_lateral_raise'
  const toggle=on=>v.ok({type:'setAutomatic',on})
  await v.ok({type:'sync'})
  await v.start()
  const keys=slots=>slots.map(s=>s.programKey)
  const expected=[11,12,13,14,15]
  await v.warm()
  await v.work(12500,10)
  await v.work(12500,10)
  assert.equal(active().currentSlot.exercise.id,id)
  await v.ok({type:'logSet',at:active().position,loadGrams:7500,reps:12,rating:'OK'},'Saved')
  const before=active()
  assert.ok(v.state().sync.pending>0)
  await toggle(true)
  await v.reopen()
  assert.ok(v.state().sync.pending>0)
  for(const field of ['records','position','timer','target','preview'])
    assert.deepEqual(active()[field],before[field],field)
  await v.ok({type:'skip'})
  assert.equal(active().target.loadGrams,7500)
  assert.deepEqual(keys(active().preview.slots),expected)
  const setId=active().records.at(-1).id
  const edit={type:'editSet',setId,reps:[14],rating:'OK',loadGrams:7500}
  await v.ok(edit,'Saved')
  await v.finish()
  await toggle(false)
  assert.equal(v.state().program.day,2)
  assert.equal(v.state().program.cards.find(c=>c.key===12).last.reps,14)
  await toggle(true)
  await v.reopen()
  assert.equal(v.state().summary.records.at(-1).loadGrams,7500)
  await v.ok({...edit,loadGrams:8000},'Saved')
  await v.ok({type:'sync'})
  assert.equal(v.state().sync.pending,0)
  assert.deepEqual(keys(v.state().history[0].plannedSlots),expected)
  assert.equal(v.state().best[id].grams,8000)
  await toggle(false)
  await v.reopen()
  assert.equal(v.state().program.day,2)
  const card=v.state().program.cards.find(c=>c.key===42)
  assert.equal(card.selected,id)
  assert.deepEqual(card.last,v.state().best[id])
  assert.deepEqual(keys(v.state().history[0].plannedSlots),expected)
})

for(const mode of ['planned','skipped','pain','swapped']){
  test('automatic catalog keeps program references after sync: '+mode,async t=>{
    const v=await visit(t,'references-'+mode)
    const id='seated_dumbbell_lateral_raise'
    await v.ok({type:'programDay',day:4,key:42,exerciseId:id})
    await v.start()
    if(mode!=='planned'){
      await v.ok({type:'skipSlot',at:v.state().active.position},'Saved')
      if(mode==='swapped'){
        await v.ok({type:'swap',at:v.state().active.position,exerciseId:'dumbbell_lateral_raise'},'Saved')
        await v.ok({type:'swap',at:v.state().active.position,exerciseId:id},'Saved')
      }
      if(mode==='pain')await v.send({type:'reportPain',at:v.state().active.position,area:'SHOULDER',noteFa:null})
      else await v.ok({type:'skipSlot',at:v.state().active.position},'Saved')
    }
    await v.finish()
    await v.ok({type:'setAutomatic',on:true})
    await v.ok({type:'sync'})
    const peer=await createCore({port:await indexedDBPort('ref-peer-'+mode),transport:v.transport,
      zone,now,autoSync:false,deviceNumber:73})
    t.after(()=>peer.close())
    assert.equal((await peer.dispatch({type:'sync'})).type,'Ok')
    for(const s of [v.state(),peer.getState()]){
      assert.ok(s.summary.plannedSlots.some(slot=>slot.exercise.id===id))
      assert.ok(!s.best[id])
      assert.ok(s.catalog[id]?.exercise.nameFa)
      assert.equal(s.catalog[id].media.type,'Animated')
      assert.ok(!s.muscles.some(m=>m.exerciseIds.includes(id)))
      if(mode==='pain')assert.ok(s.day.preview.painFollowUps.some(p=>p.exerciseId===id))
    }
  })
}

test('new glutes default is program-only and explicit Off survives a style save',async t=>{
  const v=await visit(t,'fresh-levels')
  const level=()=>v.state().muscles.find(m=>m.muscle==='GLUTES').level
  assert.equal(level(),3)
  await v.ok({type:'setAutomatic',on:true})
  assert.equal(level(),0)
  await v.ok({type:'setAutomatic',on:false})
  await v.ok({type:'setMuscleLevel',muscle:'GLUTES',level:0})
  await v.ok({type:'save',step:{type:'TrainingStyle',bodyweight:true,clusters:false}})
  await v.reopen()
  assert.equal(level(),0)
})

test('unconfigured first lifts ask for a light entry on ramp and work without estimating',async t=>{
  const {readFileSync}=await import('node:fs')
  const lifts=JSON.parse(readFileSync(new URL('../../program/lifts.json',import.meta.url)))
  const weighted=lifts.filter(e=>e.loadType!=='BODYWEIGHT'&&!e.id.startsWith('suitcase_'))
  assert.equal(weighted.length,27)
  for(const {id} of weighted){
    const v=await visit(t,'first-'+id)
    await isolate(v,id)
    const check=()=>{
      const {target}=v.state().active
      assert.equal(target.loadGrams,null,id)
      assert.equal(target.reason.code,'FIRST_LOG',id)
    }
    check()
    await v.warm()
    check()
    await v.work(20000,10)
    assert.equal(v.state().active.target.loadGrams,20000,id)
    await v.finish()
  }
})

for(const source of ['addition','automatic']){
  test('last shoulder choice includes later '+source+' work after the program begins',async t=>{
    const v=await visit(t,'later-'+source)
    const id='machine_lateral_raise', first='seated_dumbbell_lateral_raise'
    const pick={muscle:'SIDE_DELT',exerciseIds:[id]}
    const train=async(lift,grams,reps)=>{
      while(v.state().active.currentSlot.exercise.id!==lift)
        await v.ok({type:'skipSlot',at:v.state().active.position},'Saved')
      await v.warm()
      await v.work(grams,reps)
      await v.finish()
      await v.advance(4*86400000)
    }
    await v.start()
    await train(first,7500,12)
    if(source==='addition'){
      await v.ok({type:'programDay',day:2,additions:[pick]})
      await v.start()
    }else{
      await v.ok({type:'setAutomatic',on:true})
      await v.ok({type:'start',variant:'FULL',picks:[pick],confirmedSameDay:true},'Started')
    }
    await train(id,15000,14)
    await v.ok({type:'setAutomatic',on:false})
    await v.reopen()
    for(const key of [12,42]){
      const card=v.state().program.cards.find(c=>c.key===key)
      assert.equal(card.selected,id)
      assert.deepEqual(card.last,v.state().best[id])
      assert.equal(card.last.grams,15000)
    }
  })
}

test('an offered hamstring helper starts under its requested muscle and still counts the actual lift',async t=>{
  const v=await visit(t,'ham-helper')
  const id='back_extension_45'
  const pick={muscle:'HAMSTRINGS',exerciseIds:[id]}
  const options=()=>v.state().muscles.find(m=>m.muscle===pick.muscle).exerciseIds
  assert.ok(options().includes(id))
  const add={type:'programDay',day:1,additions:[pick]}
  await v.ok(add)
  assert.deepEqual(v.state().program.additions,[pick])
  const slot=v.state().day.preview.slots.at(-1)
  assert.equal(slot.exercise.id,id)
  assert.equal(slot.targetMuscle,pick.muscle)
  assert.equal(slot.exercise.muscle,'LOWER_BACK')
  await v.ok({...add,additions:[]})
  await v.ok({type:'setMuscleLevel',muscle:'HAMSTRINGS',level:0})
  assert.equal((await v.send(add)).cause,'EXERCISE_UNAVAILABLE')
  await v.ok({type:'setMuscleLevel',muscle:'HAMSTRINGS',level:3})
  await v.ok(add)
  await v.start()
  while(v.state().active.currentSlot.exercise.id!==id)
    await v.ok({type:'skipSlot',at:v.state().active.position},'Saved')
  await v.work(0,10)
  await v.finish()
  const credit=muscle=>v.state().muscles.find(m=>m.muscle===muscle).weekHalfSets
  assert.equal(credit('LOWER_BACK'),2)
  assert.equal(credit('HAMSTRINGS'),1)
})

test('an addition at the exercise limit identifies the day limit without changing the plan',async t=>{
  const v=await visit(t,'add-limit')
  const original=v.state().day.preview.slots
  const ids=new Set(original.map(s=>s.exercise.id))
  const additions=[]
  for(const m of v.state().muscles){
    if(!m.level || original.some(s=>s.targetMuscle===m.muscle))continue
    const id=m.exerciseIds.find(x=>!ids.has(x)&&v.state().catalog[x].exercise.muscle===m.muscle)
    if(!id)continue
    ids.add(id)
    additions.push({muscle:m.muscle,exerciseIds:[id]})
    if(ids.size===11)break
  }
  assert.equal(ids.size,11)
  await v.ok({type:'programDay',day:1,additions:additions.slice(0,-1)})
  const plan=v.state().day.preview.slots
  assert.equal(plan.length,10)
  assert.equal((await v.send({type:'programDay',day:1,additions})).cause,'DAY_EXERCISE_LIMIT')
  assert.deepEqual(v.state().day.preview.slots,plan)
})

test('an old awaiting-entry marker cannot block a repetitions-only field after reopening',async t=>{
  const name='legacy-unloaded', id='supported_squat'
  const v=await visit(t,name)
  await isolate(v,id)
  await v.warm()
  const db=await indexedDBPort(name)
  const saved=await db.load()
  await db.close()
  const workout=saved.rows.find(r=>r.table==='Workout').row
  const plan=JSON.parse(workout.plan)
  plan.loadCeilings={['awaiting-entry:'+id]:0}
  workout.plan=JSON.stringify(plan)
  const port=await indexedDBPort(name)
  const restored=await createCore({port:{...port,load:async()=>saved},zone,now,deviceNumber:42,autoSync:false})
  t.after(()=>restored.close())
  assert.equal(restored.getState().active.target.loadGrams,0)
  const logged=await restored.dispatch({...entry(restored),loadGrams:0})
  assert.equal(logged.type,'Saved',JSON.stringify(logged))
  assert.equal(restored.getState().active.target.loadGrams,0)
})

test('off weekly places name only a muscle that can restore a choice, even offline',async t=>{
  const v=await visit(t,'off-place')
  const card=key=>v.state().program.cards.find(p=>p.key===key)
  const levels=()=>v.state().muscles.map(m=>[m.muscle,m.level])
  const set=(muscle,level)=>v.ok({type:'setMuscleLevel',muscle,level})
  await set('GLUTES',0)
  const off=levels()
  for(const [day,key] of [[3,31],[6,63]]){
    await v.ok({type:'programDay',day})
    assert.equal(card(key).disabledMuscle,'GLUTES')
    assert.deepEqual(card(key).choices,[])
    assert.equal(card(key).emptyReason,null)
    assert.deepEqual(levels(),off)
  }
  await set('GLUTES',2)
  assert.deepEqual(levels(),off.map(([m,l])=>[m,m==='GLUTES'?2:l]))
  for(const key of [31,63]){
    assert.equal(card(key).disabledMuscle,null)
    assert.ok(card(key).choices.includes(card(key).selected))
  }
  await v.reopen()
  assert.equal(new Map(levels()).get('GLUTES'),2)
  await set('INNER_ARM',0)
  assert.ok(card(26).choices.length)
  assert.equal(card(26).disabledMuscle,null)
  await set('OBLIQUES',0)
  assert.equal(card(16).disabledMuscle,'OBLIQUES')
  assert.equal(card(61).disabledMuscle,null)
})

test('a health limit beats the off action before and after enabling glutes',async t=>{
  const v=await visit(t,'off-health')
  await v.ok({type:'setMuscleLevel',muscle:'GLUTES',level:0})
  await v.ok({type:'setMovementLimits',tags:['HIP_HINGE'],fromSpecialist:false,noteFa:null})
  for(const level of [0,2]){
    if(level)await v.ok({type:'setMuscleLevel',muscle:'GLUTES',level})
    for(const key of [31,63]){
      const card=v.state().program.cards.find(p=>p.key===key)
      assert.deepEqual(card.choices,[])
      assert.equal(card.disabledMuscle,null)
      assert.equal(card.emptyReason,null)
    }
  }
})

for(const legacy of [5000,-3750])test('editing legacy reps-only history preserves signed grams '+legacy,async t=>{
  const name='old-reps-'+legacy, v=await visit(t,name)
  await isolate(v,legacy>0?'back_extension_45':'high_bench_stand')
  await v.warm()
  await v.work(0,10)
  await v.ok({type:'sync'})
  const port=await indexedDBPort(name), saved=await port.load()
  const setId=v.state().active.records.at(-1).id
  saved.rows.find(r=>r.table==='SetLog' && r.row.id===setId).row.loadGrams=legacy
  const c=await createCore({port:{...port,load:async()=>saved},transport:v.transport,
    zone,now,autoSync:false,deviceNumber:42})
  t.after(()=>c.close())
  const last=()=>c.getState().active.records.at(-1)
  assert.equal(last().loadGrams,legacy)
  const edit={type:'editSet',setId,loadGrams:0,reps:[11],rating:'OK'}
  const before=await port.load()
  for(const loadGrams of [0,legacy])
    assert.equal((await c.dispatch({...edit,reps:[10],loadGrams})).type,'Saved')
  assert.deepEqual(await port.load(),before)
  assert.equal((await c.dispatch(edit)).type,'Saved')
  assert.equal(last().loadGrams,legacy)
  assert.deepEqual(last().reps,[11])
  assert.equal((await c.dispatch({...edit,loadGrams:legacy,rating:'HARD'})).type,'Saved')
  assert.equal(last().rating,'HARD')
  assert.equal((await c.dispatch({...edit,loadGrams:-legacy})).cause,'INVALID_LOAD')
  assert.equal(last().loadGrams,legacy)
  assert.equal(c.getState().active.target.loadGrams,0)
  const at=c.getState().active.position
  assert.equal((await c.dispatch({type:'logSet',at,reps:10,loadGrams:0,rating:'OK'})).type,'Saved')
  assert.equal((await c.dispatch({type:'undo',at})).type,'Saved')
  assert.equal(last().loadGrams,legacy)
  assert.equal((await c.dispatch({type:'sync'})).type,'Ok')
  const peer=await createCore({port:await indexedDBPort(name+'-peer'),transport:v.transport,
    zone,now,autoSync:false,deviceNumber:73})
  t.after(()=>peer.close())
  assert.equal((await peer.dispatch({type:'sync'})).type,'Ok')
  assert.equal(peer.getState().active.records.at(-1).loadGrams,legacy)
  assert.equal((await c.dispatch({type:'finish'})).type,'Finished')
  assert.equal((await c.dispatch({type:'editSet',setId,rating:'PAIN',area:'OTHER'})).type,'Saved')
  assert.equal((await peer.dispatch({type:'sync'})).type,'Ok')
  const record=peer.getState().history[0].records.at(-1)
  assert.equal(record.correctedRating,'PAIN')
  assert.equal(record.loadGrams,legacy)
})

test('unchanged edit writes nothing and leaves undo available',async t=>{
  const v=await visit(t,'noop-edit')
  await v.start()
  await v.warm()
  await v.ok({type:'logSet',at:v.state().active.position,loadGrams:5000,reps:10,rating:'OK'},'Saved')
  const r=v.state().active.records.at(-1), port=await indexedDBPort('noop-edit')
  t.after(()=>port.close())
  const before=await port.load()
  await v.ok({type:'editSet',setId:r.id,loadGrams:5000,reps:[10],rating:'OK'},'Saved')
  const after=await port.load()
  assert.equal(after.outbox.length,before.outbox.length)
  assert.deepEqual(after,before)
  await v.ok({type:'undo',at:r.position},'Saved')
})

for(const reason of ['level','helper','limit','equipment'])test('discard stale additions before the next choice: '+reason,async t=>{
  const v=await visit(t,'stale-'+reason)
  const id='back_extension_45'
  const retained=reason==='helper'?[{muscle:'LATS',exerciseIds:['lat_pulldown']}]:[]
  const add={type:'programDay',day:1,additions:[{muscle:'HAMSTRINGS',exerciseIds:[id]},...retained]}
  await v.ok(add)
  if(reason==='level')await v.ok({type:'setMuscleLevel',muscle:'HAMSTRINGS',level:0})
  if(reason==='helper')await v.ok({type:'setMuscleLevel',muscle:'LOWER_BACK',level:0})
  if(reason==='limit')await v.ok({type:'setMovementLimits',tags:['HIP_HINGE'],fromSpecialist:false,noteFa:null})
  if(reason==='equipment'){
    const type=v.state().catalog[id].exercise.equipmentType
    const items=v.state().equipment.map(e=>e.type===type?{...e,available:false}:e)
    await v.ok({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})
  }
  assert.deepEqual(v.state().program.additions,retained)
  await v.ok({type:'programDay',day:1,key:12,exerciseId:'machine_lateral_raise'})
  assert.equal((await v.send(add)).cause,'EXERCISE_UNAVAILABLE')
  await v.ok({type:'programDay',day:1,key:13,exerciseId:null})
  assert.deepEqual(v.state().program.additions,retained)
})

const handPicks=[
  ['UPPER_CHEST','incline_dumbbell_press'],['SIDE_DELT','machine_lateral_raise'],
  ['LATS','lat_pulldown'],['BICEPS','dumbbell_curl'],['TRICEPS','rope_triceps_pushdown'],
].map(([muscle,id])=>({muscle,exerciseIds:[id]}))

test('restoring glutes keeps every hand pick and rejects overflow without changing the draft',async t=>{
  for(let i=0;i<handPicks.length;i++){
    const v=await visit(t,'full-glutes-'+i)
    const set=level=>v.ok({type:'setMuscleLevel',muscle:'GLUTES',level})
    await set(0)
    const additions=handPicks.slice(i).concat(handPicks.slice(0,i))
    const day={type:'programDay',day:3}
    for(let j=1;j<=5;j++)await v.ok({...day,additions:additions.slice(0,j)})
    const before=v.state().day.preview.slots
    assert.equal(before.length,10)
    await set(2)
    const card=()=>v.state().program.cards.find(x=>x.key===31)
    assert.deepEqual(v.state().program.additions,additions)
    assert.deepEqual(v.state().day.preview.slots,before)
    assert.equal(card().selected,null)
    assert.equal(card().emptyReason,'DAY_FULL')
    assert.ok(card().choices.length)
    const pick={...day,key:31,exerciseId:card().choices[0]}
    assert.equal((await v.send(pick)).cause,'DAY_EXERCISE_LIMIT')
    assert.deepEqual(v.state().day.preview.slots,before)
    await v.ok({...day,additions:additions.slice(1)})
    await v.ok(pick)
    assert.equal(card().selected,pick.exerciseId)
    assert.deepEqual(v.state().program.additions,additions.slice(1))
    await v.start()
  }
})

test('a new hip place cannot take a manual back extension',async t=>{
  const v=await visit(t,'duplicate-manual')
  const level=value=>v.ok({type:'setMuscleLevel',muscle:'HAMSTRINGS',level:value})
  await level(0)
  const day={type:'programDay',day:3}
  const exerciseId='back_extension_45'
  const additions=[{muscle:'LOWER_BACK',exerciseIds:[exerciseId]}]
  await v.ok({...day,additions})
  await level(2)
  const card=key=>v.state().program.cards.find(p=>p.key===key)
  assert.deepEqual(v.state().program.additions,additions)
  assert.equal(card(32).selected,null)
  assert.equal(card(33).selected,'seated_leg_curl')
  assert.equal((await v.send({...day,key:32,exerciseId})).cause,'DUPLICATE_EXERCISE')
  assert.deepEqual(v.state().program.additions,additions)
  await v.ok({...day,additions:[]})
  await v.ok({...day,key:32,exerciseId})
  assert.equal(card(32).selected,exerciseId)
})

test('one shared hamstring lift leaves a duplicate, not a weekly cap',async t=>{
  const v=await visit(t,'duplicate-hamstring')
  const items=v.state().equipment.map(e=>['cable','lying_leg_curl_machine','back_extension_bench'].includes(e.type)
    ?{...e,available:false}:e)
  await v.ok({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})
  const set=level=>v.ok({type:'setMuscleLevel',muscle:'HAMSTRINGS',level})
  const card=key=>v.state().program.cards.find(p=>p.key===key)
  await set(0)
  await v.ok({type:'programDay',day:3})
  assert.equal(card(33).disabledMuscle,'HAMSTRINGS')
  await set(2)
  assert.equal(card(32).selected,'seated_leg_curl')
  assert.deepEqual(card(33).choices,[])
  assert.equal(card(33).emptyReason,'DUPLICATE_EXERCISE')
  assert.equal(card(32).emptyReason,null)
  await v.ok({type:'programDay',day:1})
  assert.equal(card(33).emptyReason,'DUPLICATE_EXERCISE')
})

test('a weekly muscle limit wins over duplicates only when a distinct lift exceeds it',async t=>{
  const v=await visit(t,'mixed-limit')
  for(let i=0;i<7;i++){
    await isolate(v,'seated_leg_curl')
    await v.warm()
    for(let n=0;n<2;n++)await v.work(5000,10)
    await v.finish()
    await v.advance(3600000)
  }
  assert.equal(v.state().muscles.find(m=>m.muscle==='HAMSTRINGS').weekHalfSets,28)
  const items=v.state().equipment.map(e=>e.type==='back_extension_bench'?{...e,available:false}:e)
  await v.ok({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})
  await v.ok({type:'programDay',day:3})
  const card=key=>v.state().program.cards.find(p=>p.key===key)
  assert.equal(card(32).selected,'seated_leg_curl')
  assert.deepEqual(card(33).choices,[])
  assert.equal(card(33).emptyReason,'SET_LIMIT')
  assert.equal((await v.send({type:'programDay',day:3,key:33,exerciseId:'lying_leg_curl'})).cause,'MUSCLE_SET_LIMIT')
})

test('a 401 clears both copies of the draft before login can be renewed',async t=>{
  const port=await indexedDBPort('expired-draft'),api=server()
  let expired=false
  const c=await createCore({port,zone,now,autoSync:false,transport:req=>expired?{status:401}:api.transport(req)})
  t.after(()=>c.close())
  await onboard(c)
  const key='weekly-draft:'+(await port.load()).meta.deviceId
  const draft={type:'programDay',day:3,additions:[{muscle:'LATS',exerciseIds:['lat_pulldown']}]}
  assert.equal((await c.dispatch(draft)).type,'Ok')
  assert.ok(sessionStorage.getItem(key))
  expired=true
  assert.equal((await c.dispatch({type:'sync'})).cause,'SYNC_FAILED')
  assert.equal(c.getState().sync.status,'LOGIN_EXPIRED')
  assert.equal(sessionStorage.getItem(key),null)
  assert.equal(c.getState().program.day,1)
  expired=false
  assert.equal((await c.dispatch({type:'loginSync'})).type,'Ok')
  assert.deepEqual(c.getState().program.additions,[])
})

for(const event of ['automatic','start','finish','start and finish'])test('remote '+event+' ends the draft, ordinary sync keeps it',async t=>{
  const v=await visit(t,'draft-'+event)
  const sync=()=>v.ok({type:'sync'})
  await sync()
  const peer=await createCore({port:await indexedDBPort('other-'+event),transport:v.transport,
    zone,now,autoSync:false,deviceNumber:73})
  t.after(()=>peer.close())
  const send=async (cmd,type='Ok')=>assert.equal((await peer.dispatch(cmd)).type,type)
  await send({type:'sync'})
  const draft={type:'programDay',day:3,additions:[{muscle:'LATS',exerciseIds:['lat_pulldown']}]}
  await v.ok(draft)
  await send({type:'setFreeDay',day:'MONDAY'})
  await send({type:'save',step:{...peer.getState().onboarding.profile,bodyWeightGrams:80000}})
  await send({type:'sync'})
  await sync()
  assert.deepEqual(v.state().program.additions,draft.additions)
  if(event==='automatic'){
    await send({type:'setAutomatic',on:true})
    await send({type:'setAutomatic',on:false})
  }else{
    await send({type:'start',variant:'FULL',picks:null,confirmedSameDay:true},'Started')
    if(event==='finish'){
      await send({type:'sync'})
      await sync()
      await v.ok(draft)
      assert.deepEqual(v.state().program.additions,draft.additions)
    }
    if(event!=='start')await send({type:'finish'},'Finished')
  }
  await send({type:'sync'})
  await sync()
  assert.deepEqual(v.state().program.additions,[])
  await v.reopen()
  assert.deepEqual(v.state().program.additions,[])
})
