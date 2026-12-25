// Run after building core and server in both trees. RELEASE_ROOT is a clean
// git archive of 2ae90e3 with its own browserBundle and server dist.
import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { pathToFileURL } from 'node:url'
import { resolve } from 'node:path'
import { fixture } from '../../server/test/helpers.mjs'
import { createCore, indexedDBPort } from '../build/dist/core.mjs'
import { now, zone, onboard, entry } from './training.mjs'

test('2ae90e3 browser and server upgrade with an open split, history and offline sets', async t => {
  const release = path => import(pathToFileURL(resolve(process.env.RELEASE_ROOT, 'web', path)))
  const old = await release('core/build/dist/core.mjs')
  const original = await (await release('server/test/helpers.mjs')).fixture(t)
  const cookie = await original.login()
  let api = original
  const transport = body => api.sync(cookie, body)
  const options = { transport, now, zone, autoSync: false }
  const name = 'in-place-upgrade'
  const port = await old.indexedDBPort(name)
  const tab = await old.createCore({ ...options, port })
  await onboard(tab, true)
  const start = { type: 'start', variant: 'SHORT', swaps: {}, confirmedSameDay: true }
  async function work(c) {
    do {
      const command = entry(c)
      assert.equal((await c.dispatch(command)).type, 'Saved')
      await c.dispatch({ type: 'skip' })
      if (!command.at.isWarmup) return
    } while (true)
  }
  assert.equal((await tab.dispatch(start)).type, 'Started')
  await work(tab)
  await tab.dispatch({ type: 'finish' })
  assert.equal((await tab.dispatch(start)).type, 'Started')
  assert.equal((await tab.dispatch({ type: 'sync' })).type, 'Ok')
  await work(tab)
  const before = await port.load()
  assert.ok(before.outbox.length > 1)
  const rows = db => db.prepare('SELECT * FROM current_rows ORDER BY seq').all()
  const prior = rows(api.db)
  assert.ok(prior.some(r => r.table === 'ActiveCursor'))
  await original.close()
  api = await fixture(t, false, { dir: original.dir })
  assert.deepEqual(rows(api.db), prior)
  const rejected = await transport({ schema: 6, transactions: before.outbox })
  assert.equal(rejected.status, 409)
  assert.equal(rejected.data.error, 'schema')
  await tab.dispatch({ type: 'sync' })
  assert.equal(tab.getState().sync.status, 'SCHEMA_CONFLICT')
  assert.deepEqual(await port.load(), before)
  await tab.close()

  const reopened = await indexedDBPort(name)
  const c = await createCore({ ...options, port: reopened })
  t.after(() => c.close())
  assert.deepEqual(await reopened.load(), before)
  assert.equal(c.getState().active.preview.type, 'UPPER_A')
  assert.ok(!('schedule' in c.getState().onboarding))
  assert.ok(!/missedWeek|missedTrainingDate|fullSetsByMuscle/.test(JSON.stringify(c.getState())))
  assert.deepEqual(c.getState().active.extras, [])
  assert.equal(api.db.prepare('SELECT count(*) n FROM ExtraRow').get().n, 0)
  assert.equal(c.getState().active.currentSlot.exercise.muscle, 'CHEST')
  assert.equal(c.getState().history[0].plannedSlots[0].exercise.muscle, 'CHEST')
  assert.equal(c.getState().muscles.find(m => m.muscle === 'CHEST').weekHalfSets, 2)
  for (let i = 0; i < 2; i++) assert.equal((await c.dispatch({ type: 'sync' })).type, 'Ok')
  assert.equal((await reopened.load()).outbox.length, 0)
  const exported = (await api.http('/api/export', 'GET', undefined, cookie)).data
  const sorted = items => items.toSorted((a, b) => JSON.stringify([a.table,a.key]).localeCompare(JSON.stringify([b.table,b.key])))
  assert.deepEqual(sorted(exported.rows), sorted(before.rows))
  for (const tx of before.outbox) {
    assert.equal(api.db.prepare('SELECT count(*) n FROM changes WHERE tx=?').get(tx.id).n, tx.changes.length)
  }
  const logged = c.getState().active.records.at(-1)
  assert.equal((await c.dispatch({type:'editSet',setId:logged.id,reps:[9],rating:'OK',loadGrams:20000})).type,'Saved')
  while (c.getState().active.position) {
    const { currentSlot, position } = c.getState().active
    if (!c.getState().catalog[currentSlot.exercise.id].exercise.careful) await work(c)
    else {
      assert.equal((await c.dispatch(entry(c))).cause,'EXERCISE_UNAVAILABLE')
      assert.equal((await c.dispatch({type:'skipSlot',at:position})).type,'Saved')
    }
  }
  assert.equal((await c.dispatch({ type: 'finish' })).summary.status, 'COMPLETED')
  assert.equal(c.getState().history.length, 2)
  await c.dispatch({ type: 'setMuscleLevel', muscle: 'LATS', level: 1 })
  assert.equal((await c.dispatch({ type: 'sync' })).type, 'Ok')
  assert.equal(api.db.prepare('SELECT level FROM MusclePriority').get().level, 1)
  assert.equal(api.db.prepare('SELECT count(*) n FROM ActiveCursor').get().n, 0)
  assert.equal(api.db.prepare('SELECT count(*) n FROM SetLog').get().n,
    c.getState().history.flatMap(s => s.records).length)

  const { newEquipment, equipment, muscles } = c.getState()
  assert.equal(newEquipment.length, 17)
  assert.ok(newEquipment.every(e => e.available))
  assert.equal(equipment.length, 25)
  const pending = { type: 'start', variant: 'FULL', confirmedSameDay: true,
    picks: [{ muscle: 'LATS', exerciseIds: ['assisted_pull_up'] }] }
  assert.ok(muscles.every(m => !m.exerciseIds.includes('assisted_pull_up')))
  assert.equal((await c.dispatch(pending)).type, 'NoAllowedExercises')
  const beforeConfirmation = await reopened.load()
  const items = newEquipment.map(item => ({ ...item, available: item.type !== 'hip_thrust_machine' }))
  const confirm = { type: 'confirmNewEquipment', items }
  for (const invalid of [
    { type: 'updateEquipment', item: items[0] },
    { type: 'save', step: { type: 'Gym', items: [...equipment, ...items], dumbbellMode: 'PER_HAND' } },
    { ...confirm, items: items.slice(1) },
    { ...confirm, items: [...items.slice(0,-1), { ...items.at(-1), id: equipment[0].id }] },
  ]) {
    assert.equal((await c.dispatch(invalid)).cause, 'INVALID_INPUT')
    assert.deepEqual(await reopened.load(), beforeConfirmation)
  }
  assert.equal((await c.dispatch(confirm)).type, 'Ok')
  const after = await reopened.load()
  assert.equal(after.outbox.length, beforeConfirmation.outbox.length + 1)
  assert.equal(after.outbox.at(-1).changes.length, 17)
  assert.ok(after.outbox.at(-1).changes.every(r => r.table === 'EquipmentRow'))
  assert.equal(c.getState().newEquipment.length, 0)
  assert.ok(c.getState().muscles.every(m => !m.exerciseIds.includes('machine_hip_thrust')))
  assert.deepEqual(c.getState().equipment.filter(e => equipment.some(old => old.id === e.id)), equipment)
  assert.equal((await c.dispatch(confirm)).cause, 'INVALID_INPUT')
  assert.deepEqual(await reopened.load(), after)

  assert.equal((await c.dispatch(pending)).type, 'Started')
  const home = c.getState().home.moves[0]
  assert.equal((await c.dispatch({type:"finishExtra", id:home.id, easy:true})).type, "Ok")
  while (c.getState().active.position?.isWarmup) {
    assert.equal((await c.dispatch(entry(c))).cause, 'INVALID_LOAD')
    assert.equal((await c.dispatch({...entry(c),loadGrams:-20000})).type,'Saved')
    await c.dispatch({type:'skip'})
  }
  const balance = c.getState().active.extras.find(e => e.kind === 'BALANCE')
  assert.equal((await c.dispatch({ type:'finishExtra', id:balance.id, easy:true })).type, 'Ok')
  while (c.getState().active.position) {
    const command = entry(c)
    assert.equal((await c.dispatch(command)).cause, 'INVALID_LOAD')
    assert.equal((await c.dispatch({ ...command, loadGrams: -20000 })).type, 'Saved')
    await c.dispatch({ type: 'skip' })
  }
  const last = c.getState().active.records.at(-1)
  const edit = { type: 'editSet', setId: last.id, reps: [10], rating: 'OK', loadGrams: 15000 }
  assert.equal((await c.dispatch(edit)).cause, 'INVALID_LOAD')
  assert.equal((await c.dispatch({ ...edit, loadGrams: -15000 })).type, 'Saved')
  assert.equal((await c.dispatch({ type: 'finish' })).summary.status, 'COMPLETED')
  assert.equal((await c.dispatch({ type: 'sync' })).type, 'Ok')
  assert.equal(api.db.prepare('SELECT loadGrams FROM SetLog WHERE id=?').get(last.id).loadGrams, -15000)
  const download = (await api.http('/api/export', 'GET', undefined, cookie)).data
  assert.equal(download.rows.find(r => r.table === 'SetLog' && r.row.id === last.id).row.loadGrams, -15000)
  const peer = await createCore({ ...options, port: await indexedDBPort('upgraded-peer') })
  t.after(() => peer.close())
  assert.equal((await peer.dispatch({ type: 'sync' })).type, 'Ok')
  assert.deepEqual(peer.getState().newEquipment, [])
  assert.deepEqual(peer.getState().homeHistory, c.getState().homeHistory)
  assert.equal(api.db.prepare('SELECT easy FROM ExtraRow WHERE slot=?').get(home.id).easy, 1)
  assert.equal(api.db.prepare('SELECT easy FROM ExtraRow WHERE slot=?').get(balance.id).easy, 1)
  assert.ok(peer.getState().history.flatMap(h => h.extras).some(e => e.id === balance.id && e.state === 'DONE'))
  assert.equal(JSON.parse(api.db.prepare('SELECT schedule FROM ProfileRow').get().schedule).effectiveFrom,'2026-03-21')
  assert.deepEqual(peer.getState().equipment, c.getState().equipment)
  const sets = peer.getState().history.flatMap(s => s.records).filter(r => r.exerciseId === 'assisted_pull_up')
  assert.deepEqual(sets.filter(r => !r.position.isWarmup).map(r => r.loadGrams), [-20000, -20000, -15000])
})

test('legacy split cannot log retired lift through any command', async t => {
  const old = await import(pathToFileURL(resolve(process.env.RELEASE_ROOT, 'web/core/build/dist/core.mjs')))
  const port = await old.indexedDBPort('legacy-retired')
  const transport = async () => ({status:200,data:{cursor:0,changes:[],applied:[]}})
  const prior = await old.createCore({port, transport, now, zone, autoSync:false})
  await onboard(prior,true)
  await prior.dispatch({type:'start',variant:'SHORT',swaps:{},confirmedSameDay:true})
  assert.equal(prior.getState().active.currentSlot.exercise.id,'barbell_bench_press')
  const data = await port.load()
  await prior.close()
  for (const [type,isWarmup,clusterPart] of [['logWarmup',true,null],['logSet',false,null],
    ['logClusterPart',false,0],['finishCluster',false,2]]) {
    const snapshot=structuredClone(data)
    const row=name=>snapshot.rows.find(r=>r.table===name).row
    const cursor=row('ActiveCursor'), plan=JSON.parse(row('Workout').plan)
    cursor.position=JSON.stringify({...JSON.parse(cursor.position),isWarmup,clusterPart,setIndex:0})
    if(clusterPart!=null) plan.slots[0].clusterPattern=[2,2,2]
    if(clusterPart===2){ cursor.pendingReps='[2,2]';cursor.pendingLoad=20000 }
    row('Workout').plan=JSON.stringify(plan)
    const c=await createCore({port:{load:async()=>snapshot,commit:async()=>{}},transport,now,zone,autoSync:false})
    t.after(()=>c.close())
    assert.equal((await c.dispatch({...entry(c),type})).cause,'EXERCISE_UNAVAILABLE',type)
  }
})

test('2ae90e3 interrupted after pulling a competing finish drains both offline histories',async t=>{
  const release=path=>import(pathToFileURL(resolve(process.env.RELEASE_ROOT,'web',path)))
  const old=await release('core/build/dist/core.mjs')
  const original=await (await release('server/test/helpers.mjs')).fixture(t)
  const cookie=await original.login()
  let interrupt=false
  const names=['legacy-finish-a','legacy-finish-b']
  const clients=await Promise.all(names.map(async(name,i)=>old.createCore({
    port:await old.indexedDBPort(name),now,zone,deviceNumber:11+i,autoSync:false,
    transport:body=>{
      if(interrupt && body.transactions.length) throw Error('interrupted')
      return original.sync(cookie,body)
    }
  })))
  const [a,b]=clients
  const sync=c=>c.dispatch({type:'sync'})
  await onboard(a,true);await sync(a);await sync(b)
  let count=0
  for(const c of clients) {
    assert.equal((await c.dispatch({type:'start',variant:'SHORT',swaps:{},confirmedSameDay:true})).type,'Started')
    for(let n=0;n<2;n++) {
      assert.equal((await c.dispatch(entry(c))).type,'Saved')
      await c.dispatch({type:'skip'})
      count++
    }
    await c.dispatch({type:'finish'})
  }
  assert.equal((await sync(b)).type,'Ok')
  interrupt=true
  assert.equal((await sync(a)).type,'Failed')
  for(const c of clients) await c.close()
  await original.close()
  const api=await fixture(t,false,{dir:original.dir})
  const port=await indexedDBPort(names[0])
  const before=await port.load()
  const pending=before.outbox.flatMap(e=>e.changes)
  assert.ok(pending.some(c=>c.table==='ActiveCursor'&&c.row))
  assert.ok(!pending.some(c=>c.table==='ActiveCursor'&&!c.row))
  const upgraded=await createCore({port,now,zone,autoSync:false,transport:body=>api.sync(cookie,body)})
  t.after(()=>upgraded.close())
  assert.equal(upgraded.getState().active,null)
  assert.equal((await sync(upgraded)).type,'Ok')
  assert.equal((await port.load()).outbox.length,0)
  assert.equal(api.db.prepare('SELECT count(*) n FROM ActiveCursor').get().n,0)
  const file=await api.http('/api/export','GET',undefined,cookie)
  assert.equal(file.headers.get('x-restore-revision'),upgraded.getState().restoreRevision)
  const sets=file.data.rows.filter(c=>c.table==='SetLog'&&c.row.status==='DONE')
  assert.equal(sets.length,count)
  assert.equal(new Set(sets.map(c=>c.row.sessionId)).size,2)
})

test('a 2ae90e3 split already idle for twelve hours can only close at its last entry',async t=>{
  const old=await import(pathToFileURL(resolve(process.env.RELEASE_ROOT,'web/core/build/dist/core.mjs')))
  const name='legacy-expired'
  const transport=async()=>({status:200,data:{cursor:0,changes:[],applied:[]}})
  const prior=await old.createCore({port:old.indexedDBPort(name),transport,now,zone,autoSync:false})
  await onboard(prior,true)
  await prior.dispatch({type:'start',variant:'SHORT',swaps:{},confirmedSameDay:true})
  await prior.close()
  const late=()=>new Date(Date.parse(now())+12*3600000).toISOString()
  const c=await createCore({port:indexedDBPort(name),transport,now:late,zone,autoSync:false})
  t.after(()=>c.close())
  assert.equal(c.getState().active.expired,true)
  assert.equal((await c.dispatch({type:'skipSlot',at:c.getState().active.position})).cause,'VISIT_EXPIRED')
  assert.equal(Date.parse((await c.dispatch({type:'finish'})).summary.endedAt),Date.parse(now()))
})

import {readFileSync} from 'node:fs'

for(const manual of [false,true]) test('three devices, restored sets survive every part loss and login reset, manual delete '+manual,async t=>{
  const api=await fixture(t)
  const cookie=await api.login()
  const cluster=readFileSync('../../core/data/build/parity/testDebugUnitTest/cluster.bsbak')
  const empty=readFileSync('../../core/data/src/test/resources/fixtures/v7.bsbak')
  const sets=()=>api.db.prepare('SELECT * FROM SetLog ORDER BY id').all()
  const name='parts-'+manual
  const send=(c,type)=>c.dispatch({type})
  let lose=-1
  async function open(i){
    const port=await indexedDBPort(name+i)
    const c=await createCore({port,autoSync:false,now,zone,deviceNumber:i,transport:async q=>{
      const reply=await api.sync(cookie,q)
      if(lose>=0 && q.transactions.length && (q.upload?.part??0)===lose) {
        assert.equal(reply.status,200)
        lose=-1
        throw Error('lost upload acknowledgement')
      }
      return reply
    }})
    t.after(()=>c.close())
    return c
  }
  async function restore(c,file){
    assert.equal((await c.dispatch({type:'inspect',file,password:'synthetic-fixture'})).type,'Valid')
    assert.equal((await c.dispatch({type:'restore',confirmed:true,exportedRevision:c.getState().restoreRevision})).type,'Restored')
  }
  let a=await open(1)
  const b=await open(2),c=await open(3)
  await onboard(a);await send(a,'sync')
  await restore(a,cluster);await send(a,'sync')
  const original=sets()
  assert.equal(original.length,36)
  await send(b,'sync')
  if(manual) assert.equal((await a.dispatch({type:'deleteSet',setId:original.at(-1).id})).type,'Saved')
  else await restore(a,empty)
  await send(a,'sync');await send(c,'sync')
  const between=sets()
  assert.equal(between.length,manual?35:0)
  await restore(a,cluster);await a.close()
  // Divide the small real restore just as the 4 MiB writer divides a large one.
  const port=await indexedDBPort(name+1)
  const {outbox:[entry],meta}=await port.load()
  const parts=Math.min(3,entry.changes.length)
  const replace=Array.from({length:parts},(_,i)=>({...entry,index:entry.index+i,
    id:i?crypto.randomUUID():entry.id,group:parts>1?entry.id:undefined,
    changes:entry.changes.slice(Math.floor(i*entry.changes.length/parts),Math.floor((i+1)*entry.changes.length/parts))}))
  await port.commit({changes:[],meta:{...meta,revision:meta.revision+1},replace});port.close()
  for(let i=0;i<parts;i++){
    a=await open(1)
    lose=i
    assert.equal((await send(a,i?'loginSync':'sync')).type,'Failed')
    assert.equal(lose,-1)
    assert.deepEqual(sets(),i===parts-1?original:between)
    await a.close()
  }
  a=await open(1)
  for(const peer of [a,b,c,a,b]){
    assert.equal((await send(peer,'loginSync')).type,'Ok')
    assert.equal(peer.getState().sync.pending,0)
    assert.deepEqual(sets(),original)
  }
})
