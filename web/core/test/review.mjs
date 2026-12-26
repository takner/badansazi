// Independent review at 46b1ce8. Run from web/core after building the server.
import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import { createCore, indexedDBPort } from '../build/dist/core.mjs'
import { answers, entry, now, onboardAutomatic as onboard, zone } from './training.mjs'
import { snapshot } from './snapshot.mjs'
import { legacyGroups } from '../src/browser/legacy.mjs'
import { DatabaseSync } from 'node:sqlite'
import { migrate, atomic } from '../../server/dist/database.js'
import { sync } from '../../server/dist/sync.js'
import { gzipSync, gunzipSync } from 'node:zlib'
import { readFileSync, writeFileSync } from 'node:fs'
import { pathToFileURL } from 'node:url'
import { test } from 'node:test'
import assert from 'node:assert/strict'

const release = process.env.RELEASE_ROOT
const old = path => import(pathToFileURL(release + '/web/' + path))
const act = (d,type,fields) => d.core.dispatch({type,...fields})
const active = d => d.core.getState().active
const tick = (d,hours) => d.time += hours*3600000
const start = d => act(d,'start',{variant:'SHORT',swaps:{},picks:null,confirmedSameDay:true})
const pain = (d,setId) => act(d,'editSet',{setId,rating:'PAIN',area:'SHOULDER'})
const inspect = (d,file) => act(d,'inspect',{file,password:'synthetic-fixture'})
const confirm = d => act(d,'restore',{confirmed:true,exportedRevision:d.core.getState().restoreRevision})
const fixture = name => readFileSync('../../core/data/src/test/resources/fixtures/'+name+'.bsbak')
const parity = name => readFileSync('../../core/data/build/parity/testDebugUnitTest/'+name+'.bsbak')
async function flush(...devices) {
  for(const d of devices) assert.equal((await act(d,'sync')).type,'Ok')
}
async function work(d,loadGrams=20000) {
  do {
    const command = entry(d.core)
    assert.equal((await d.core.dispatch({...command,loadGrams})).type,'Saved')
    await act(d,'skip')
    if (!command.at.isWarmup) return active(d).records.at(-1)
  } while(true)
}

async function setup(t,legacy=false,sameNumber=false) {
  const db = new DatabaseSync(':memory:')
  let post = legacy ? (await old('server/dist/sync.js')).sync : sync
  let create = legacy ? (await old('core/build/dist/core.mjs')).createCore : createCore
  ;(legacy ? (await old('server/dist/database.js')).migrate : migrate)(db)
  db.exec("INSERT INTO sessions VALUES ('review',9007199254740991)")
  const devices = [11,sameNumber?11:22,33].map(deviceNumber=>({deviceNumber,name:crypto.randomUUID(),time:Date.parse(now())}))
  async function open(d) {
    await d.core?.close()
    d.port = await indexedDBPort(d.name)
    d.core = await create({port:d.port,autoSync:false,zone,deviceNumber:d.deviceNumber,
      now:()=>new Date(d.time).toISOString(),transport:async req=>{
        if (d.offline || (d.interrupt && req.transactions.length)) throw Error('offline')
        await d.before?.(req)
        if (d.rejection) return d.rejection
        let data
        try { data = atomic(db,()=>post(db,req,'review')) }
        catch(e) { if(!e.status) throw e; return {status:e.status,data:{error:e.message}} }
        await d.after?.(req,data)
        return {status:200,data}
      }})
  }
  t.after(async()=>{for(const d of devices) await d.core?.close(); db.close()})
  const [a,b,c] = devices
  await open(a); await open(b)
  const upgrade = async()=>{ migrate(db); post=sync; create=createCore; await open(a); await open(b) }
  const count = table => db.prepare('SELECT count(*) n FROM '+table).get().n
  return {a,b,c,db,open,upgrade,count}
}

test('race reset: an offline confirmation cannot silently lose the restored sets',async t=>{
  const {a,b,c,open,count} = await setup(t)
  await flush(a)
  await inspect(a,parity('cluster'))
  assert.equal((await confirm(a)).type,'Restored')
  await flush(a,b)
  await inspect(a,fixture('v7'))
  assert.equal((await confirm(a)).type,'Restored'); await flush(a,b)
  await inspect(b,parity('cluster'))
  b.offline=true
  assert.equal((await confirm(b)).cause,'NEEDS_CONNECTION')
  assert.equal((await b.port.load()).outbox.length,0)
  b.offline=false
  assert.equal((await confirm(b)).cause,'NEEDS_CONNECTION')
  await flush(b)
  await act(a,'setMuscleLevel',{muscle:'LATS',level:2}); await flush(a)
  assert.equal((await confirm(b)).cause,'EXPORT_OUTDATED')
  assert.equal(count('SetLog'),0)
  await flush(b)
  assert.equal((await confirm(b)).type,'Restored')
  await open(c)
  for(const d of [a,b,c]) {
    assert.equal((await act(d,'loginSync')).type,'Ok')
    assert.equal((await d.port.load()).rows.filter(r=>r.table==='SetLog').length,36)
  }
  assert.equal(count('SetLog'),36)
})

// Store only synthetic old-client input for CI. Regenerate both snapshots
// with RELEASE_ROOT and CAPTURE_QUEUES set against the unmodified release.
for(const name of ['restorepain','orphan']) test(name+' after interrupted legacy pull',async t=>{
  const {a,b,db,upgrade,count} = await setup(t,!!release)
  const file=new URL('./'+name+'.json.gz',import.meta.url)
  if(release) {
    const writes=[]
    a.after=b.after=req=>{if(req.transactions.length) writes.push(req)}
    await onboard(a.core,true); await flush(a,b)
    if(name==='restorepain') {
      await inspect(a,fixture('v6'))
      assert.equal((await act(a,'restore',{confirmed:true,exportDownloaded:true})).type,'Restored')
      await start(b); await work(b); await act(b,'finish')
      await act(b,'updateHealth',{answers:{...answers,currentPain:'YES'}})
    } else for(const d of [a,b]) { await start(d); await work(d) }
    await flush(b)
    a.interrupt=true
    assert.equal((await act(a,'sync')).type,'Failed')
    a.interrupt=false
    if(process.env.CAPTURE_QUEUES) writeFileSync(file,gzipSync(JSON.stringify({
      writes,devices:await Promise.all([a.port.load(),b.port.load()])
    })))
  } else {
    const saved=JSON.parse(gunzipSync(readFileSync(file)))
    for(const req of saved.writes) atomic(db,()=>sync(db,{...req,schema:7},'review'))
    for(const [i,{meta,rows,outbox}] of saved.devices.entries())
      await [a,b][i].port.commit({changes:rows,meta:{...meta,revision:1},replace:outbox})
  }
  await upgrade(); await flush(a,b)
  assert.equal(a.core.getState().restoreDropped,name==='restorepain')
  if(name==='restorepain') {
    assert.equal(count('EquipmentRow'),25)
    assert.equal(a.core.getState().screening.answers.currentPain,'YES')
    assert.equal(a.core.getState().onboarding.currentStep,'COMPLETE')
  } else {
    await act(b,'finish'); await flush(b,a)
    assert.equal(count('SetLog'),4)
    assert.equal(a.core.getState().history.length,2)
    assert.equal(count("Workout WHERE status='ACTIVE'"),0)
  }
})

async function visit(t,sameNumber=false) {
  const env = await setup(t,false,sameNumber)
  const {a,b} = env
  await onboard(a.core); await start(a); tick(a,0.24)
  env.set = await work(a); await flush(a,b)
  return env
}
for(const collision of [false,true]) test('wrongset: pain follows a displaced set, same ID '+collision,async t=>{
  const {a,b,db} = await visit(t,collision)
  tick(a,0.24)
  const set = await work(a,25000)
  tick(b,collision?0.48:0.7)
  assert.equal((await act(b,'takeOver')).type,'Ok')
  const other=await work(b,30000)
  assert.equal(other.id===set.id,collision)
  await flush(b)
  tick(a,15); await act(a,'refresh')
  assert.equal((await pain(a,set.id)).type,'Saved')
  await flush(a,b,a)
  for(const d of [a,b]) assert.deepEqual(active(d).records.filter(r=>r.correctedRating).map(r=>r.loadGrams),[25000])
  assert.equal(db.prepare('SELECT loadGrams FROM SetLog s JOIN PainRow p ON s.id=-p.id AND s.token=p.token').get().loadGrams,25000)
})
for(const mode of ['pain','late','late2']) test('twin '+mode,async t=>{
  const {a,b,count,set} = await visit(t)
  if(mode!=='pain') {
    tick(a,4.8)
    for(let i=0;i<5;i++) await work(a,25000)
  }
  const last = active(a).records.at(-1).loggedAt
  for(const d of [a,b]) {tick(d,24);await act(d,'refresh')}
  if(mode==='pain') for(const d of [a,b]) assert.equal((await pain(d,set.id)).type,'Saved')
  if(mode==='late2') await flush(a,b)
  assert.equal((await act(b,'finish')).type,'Finished'); await flush(b,a,b,a)
  if(mode==='pain') {
    assert.equal(count('PainRow'),1)
    assert.equal(count("ExercisePain WHERE status='SUSPENDED'"),0)
  } else for(const d of [a,b]) {
    const visit=d.core.getState().history[0]
    assert.equal(visit.endedAt,last)
    assert.equal(visit.status,'COMPLETED')
  }
})
for(const expired of [true,false]) test('basic clock rollback, expired '+expired,async t=>{
  const {a,open,set} = await visit(t)
  if(expired) {tick(a,12); await act(a,'refresh'); assert.ok(active(a).expired)}
  tick(a,-14); await open(a)
  const result = await a.core.dispatch(entry(a.core))
  if(expired) assert.equal(result.cause,'VISIT_EXPIRED')
  else {
    assert.equal(result.type,'Saved')
    assert.ok(Date.parse(active(a).records.at(-1).loggedAt)>=Date.parse(set.loggedAt))
  }
  assert.ok(Date.parse((await act(a,'finish')).summary.endedAt)>=Date.parse(set.loggedAt))
})

test('first setup: interrupt every upload part and the paginated read after a restart',async t=>{
  const {a,b,open,count}=await setup(t)
  const file=parity('history')
  await flush(a)
  let total=1, committed, probed
  for(let part=0;part<total;part++) for(const after of [false,true]) {
    assert.equal((await inspect(a,file)).type,'Valid')
    let interrupted=false
    const cut=q=>{
      if(!q.upload) return
      total=q.upload.total
      if(q.upload.part!==part) return
      if(after && part===total-1) committed=q.restore.id
      interrupted=a.offline=true
      throw Error('interrupted upload')
    }
    if(after) a.after=cut
    else a.before=cut
    assert.equal((await act(a,'restore',{confirmed:true})).cause,'NEEDS_CONNECTION')
    assert.ok(interrupted && total>1)
    const local=await a.port.load()
    assert.deepEqual(local.outbox,[])
    assert.deepEqual(local.rows,[])
    assert.equal(count('SetLog'),committed ? 6563 : 0)
    a.before=a.after=null
    a.offline=false
    await open(a)
    if(!committed) await flush(a)
  }
  a.after=(q,data)=>{
    if(q.restore) probed=q.restore.id
    if(data.more) throw Error('lost log page')
  }
  assert.equal((await act(a,'sync')).type,'Failed')
  assert.equal(probed,committed)
  assert.deepEqual((await a.port.load()).rows,[])
  a.after=null
  await open(a)
  await flush(a,b)
  const installed=await a.port.load()
  assert.equal(installed.rows.filter(c=>c.table==='SetLog').length,6563)
  assert.deepEqual(installed.rows,(await b.port.load()).rows)
  assert.equal(count('SetLog'),6563)
})

test('foreign and closed changes need a connection, including a race after the pull',async t=>{
  const {a,b,set,count}=await visit(t)
  const edit={setId:set.id,reps:[7],rating:'OK',loadGrams:22500}
  async function refused(d,commands) {
    const before=await d.port.load()
    d.offline=true
    for(const type of commands)
      assert.equal((await act(d,type,edit)).cause,'NEEDS_CONNECTION',type)
    assert.deepEqual(await d.port.load(),before)
    d.offline=false
  }
  async function stoppedOffline(d) {
    d.offline=true
    assert.equal((await pain(d,set.id)).cause,'PAIN_UNCONFIRMED')
    const stopped = await d.port.load()
    assert.ok(stopped.rows.some(c=>c.table==='ExercisePain' && c.row.status==='NEEDS_CHECK'))
    assert.ok(!stopped.rows.some(c=>c.table==='PainRow'))
    assert.ok(stopped.outbox.some(e=>e.changes.some(c=>c.painSet===set.id)))
    d.offline=false
  }
  await refused(b,['finish','takeOver','editSet','deleteSet'])
  b.before=async q=>{
    if(q.transactions.length) {
      b.before=null
      await work(a,30000)
      await flush(a)
    }
  }
  assert.equal((await act(b,'editSet',edit)).cause,'NEEDS_CONNECTION')
  assert.equal(count('SetLog WHERE loadGrams=22500'),0)
  assert.equal((await b.port.load()).outbox.length,0)
  assert.equal((await act(b,'editSet',edit)).type,'Saved')
  assert.equal(count('SetLog WHERE loadGrams=22500'),1)
  assert.equal(b.core.getState().sync.otherDeviceActive,true)
  tick(a,24)
  a.offline=true
  assert.equal((await act(a,'finish')).type,'Finished')
  a.offline=false
  await flush(a,b)
  for(const d of [a,b]) {
    await refused(d,['editSet','deleteSet'])
    await stoppedOffline(d)
  }
  assert.equal((await pain(b,set.id)).type,'Saved')
  assert.equal((await pain(a,set.id)).type,'Saved')
  assert.equal(count('PainRow'),1)
  assert.equal((await act(b,'deleteSet',edit)).type,'Saved')
  assert.equal(count('SetLog WHERE loadGrams=22500'),0)
  assert.equal(count('SetLog WHERE loadGrams=30000'),1)
})

test('a queued finish uses late history already uploaded by the displaced holder',async t=>{
  const {a,b}=await visit(t)
  tick(b,1)
  assert.equal((await act(b,'takeOver')).type,'Ok')
  await act(b,'reportPain',{at:active(b).position,area:'SHOULDER',noteFa:null})
  await flush(b)
  b.offline=true
  assert.equal((await act(b,'finish')).summary.status,'INCOMPLETE')
  tick(a,2)
  for(let i=0;i<5;i++) await work(a,25000)
  const last=active(a).records.at(-1).loggedAt
  await flush(a)
  b.offline=false
  await flush(b,a)
  for(const d of [a,b]) {
    const visit=d.core.getState().history[0]
    assert.equal(visit.endedAt,last)
    assert.equal(visit.doneWorkSets,6)
    assert.equal(visit.status,'COMPLETED')
  }
})

for (const cut of ['reply','read','before post']) test('pending restore survives offline reload and login: '+cut, async t=>{
  const {a,open,set,count} = await visit(t)
  await inspect(a,fixture('v7'))
  const edit = {setId:set.id,loadGrams:30000,reps:[8],rating:'OK'}
  const previous = await a.port.load()
  const interrupt = () => { a.offline=true; throw Error('offline') }
  a.before = q => {
    if (q.restore && q.transactions.length && cut==='before post') interrupt()
  }
  a.after = q => {
    if (cut==='reply' && q.restore && q.transactions.length || cut==='read' && !q.restore) interrupt()
  }
  assert.equal((await confirm(a)).cause,'NEEDS_CONNECTION')
  assert.equal(count('SetLog'),cut==='before post' ? previous.rows.filter(c=>c.table==='SetLog').length : 0)
  a.before=a.after=null
  await open(a)
  for (const type of ['editSet','deleteSet','finish','start','restore','updateHealth','dismissRestoreNotice'])
    assert.equal((await act(a,type,edit)).cause,'NEEDS_CONNECTION',type)
  assert.equal(a.core.getState().restorePending,true)
  assert.equal(active(a).records.at(-1).id,set.id)
  tick(a,13)
  await act(a,'refresh')
  await open(a)
  const locked=await a.port.load()
  assert.ok(locked.meta.receipt)
  assert.deepEqual(locked.outbox,[])
  assert.deepEqual(locked.rows,previous.rows)
  a.offline=false
  a.rejection={status:409,data:{error:'schema'}}
  assert.equal((await act(a,'sync')).type,'Failed')
  assert.equal(a.core.getState().restorePending,true)
  assert.equal((await act(a,'editSet',edit)).cause,'NEEDS_CONNECTION')
  a.rejection={status:401}
  assert.equal((await act(a,'sync')).type,'Failed')
  assert.equal(a.core.getState().sync.status,'LOGIN_EXPIRED')
  assert.equal(a.core.getState().restorePending,true)
  a.rejection=null
  tick(a,-13)
  assert.equal((await act(a,'loginSync')).type,'Ok')
  assert.equal(a.core.getState().restorePending,false)
  assert.ok(!(await a.port.load()).meta.receipt)
  if (cut==='before post') {
    const workout=previous.rows.find(c=>c.table==='Workout').row
    workout.plan=JSON.stringify({...JSON.parse(workout.plan),visitExpired:true})
    assert.deepEqual((await a.port.load()).rows,previous.rows)
    assert.equal((await act(a,'editSet',edit)).type,'Saved')
  } else assert.equal(active(a),null)
})

test('the receipt blocks writes during the final request and the log read', async t=>{
  const {a,set} = await visit(t)
  await inspect(a,fixture('v7'))
  const attempts=[]
  a.before = q => {
    if (q.restore || attempts.length) {
      attempts.push([a.core.getState().restorePending, act(a,'deleteSet',{setId:set.id})])
    }
  }
  assert.equal((await confirm(a)).type,'Restored')
  assert.ok(attempts.length>=2)
  for (const [pending,result] of attempts) {
    assert.equal(pending,true)
    assert.equal((await result).cause,'NEEDS_CONNECTION')
  }
  assert.equal(a.core.getState().restorePending,false)
  assert.deepEqual((await a.port.load()).outbox,[])
})

for (const fresh of [false,true]) test('legacy restore without deletions, first setup '+fresh,{skip:!release},async t=>{
  const {a,b,db,upgrade} = await setup(t,true)
  if (fresh) await flush(a)
  const base = fresh ? b : a
  await onboard(base.core,true)
  await flush(base)
  const rows = (await base.port.load()).rows
  assert.equal(rows.length,47)
  const file = snapshot(rows,now(),6)
  if (!fresh) {
    tick(a,1)
    await act(a,'updateHealth',{answers:{...answers,currentPain:'UNKNOWN'}})
    await flush(a,b)
  }
  a.offline=true
  assert.equal((await inspect(a,file)).type,'Valid')
  assert.equal((await act(a,'restore',{confirmed:true,exportDownloaded:true})).type,'Restored')
  const [entry] = (await a.port.load()).outbox
  assert.ok(entry.changes.every(c=>c.row))
  assert.equal(entry.changes.length,fresh ? 47 : 2)
  tick(b,2)
  await act(b,'updateHealth',{answers:{...answers,currentPain:'YES'}})
  await flush(b)
  const before=db.prepare('SELECT count(*) n FROM changes').get().n
  a.offline=false
  await upgrade()
  await flush(a,b,a)
  assert.equal(db.prepare('SELECT count(*) n FROM changes').get().n,before)
  assert.equal(a.core.getState().restoreDropped,true)
  for (const d of [a,b]) {
    assert.equal(d.core.getState().screening.answers.currentPain,'YES')
    assert.notEqual(d.core.getState().gate.type,'Open')
    assert.equal(d.core.getState().sync.pending,0)
  }
})

test('only a less cautious legacy entry against a newer foreign health row is dropped',()=>{
  for (const [table,field,values] of [
    ['AnswerRow','answer',['NO','UNKNOWN','YES']],
    ['ExercisePain','status',['ACTIVE','RETURNING','NEEDS_CHECK','SUSPENDED']],
  ]) {
    const change = value => ({table,key:'x',row:{[field]:value}})
    for (const old of values) for (const current of values) {
      const entry = {id:'a',group:'both',changes:[change(old)]}
      const head = {...change(current),seq:3,deviceId:'other'}
      const groups = (base,device) => [...legacyGroups([entry],[head],base,device)]
      assert.deepEqual(groups(2,'mine'),values.indexOf(old)<values.indexOf(current) ? ['both'] : [])
      assert.deepEqual(groups(3,'mine'),[])
      assert.deepEqual(groups(2,'other'),[])
    }
  }
})

const press = {muscle:'CHEST',exerciseIds:['machine_chest_press']}
const begin = (d,pick=press) => act(d,'start',{variant:'FULL',picks:[pick],confirmedSameDay:true})
for (const first of ['holder','displaced']) for (const assisted of [false,true])
test('takeover merges the lower visit ceiling, first '+first+', assisted '+assisted,async t=>{
  const pick = assisted ? {muscle:'LATS',exerciseIds:['assisted_pull_up']} : press
  const lift = pick.exerciseIds[0]
  const minimum = assisted ? -90000 : 10000
  const {a,b,open,db} = await setup(t)
  await onboard(a.core)
  await begin(a,pick)
  for (const value of assisted ? [-20000,-20000,-20000] : [60000,40000,60000]) await work(a,value)
  await act(a,'finish')
  for (const d of [a,b]) tick(d,30*24)
  await begin(a,pick)
  await work(a,assisted ? -50000 : 45000)
  await flush(a,b)
  const ceiling = d => active(d).preview.loadCeilings[lift]
  async function lower(d,value) {
    tick(d,0.05)
    const low=await work(d,value)
    assert.equal((await act(d,'deleteSet',{setId:low.id})).type,'Saved')
    await open(d)
    assert.equal(ceiling(d),value)
  }
  a.offline=true
  await lower(a,minimum)
  assert.equal((await act(b,'takeOver')).type,'Ok')
  await lower(b,assisted ? -70000 : 30000)
  a.offline=false
  if (first==='holder') await flush(b)
  await flush(a,b,a)
  const plan = () => JSON.parse(db.prepare('SELECT plan FROM Workout WHERE id=?').get(id).plan)
  const id=active(a).id
  assert.equal(plan().loadCeilings[lift],minimum)
  for (const d of [a,b]) {
    await open(d)
    assert.equal(ceiling(d),minimum)
    assert.ok(active(d).target.loadGrams<=minimum)
    assert.equal(d.core.getState().sync.otherDeviceActive,d===a)
  }
  assert.equal((await act(b,'finish')).type,'Finished')
  await flush(b,a)
  assert.equal(plan().loadCeilings,undefined)
})

for (const swap of [false,true]) test('late pain stays with the removed set, swap '+swap,async t=>{
  const {a,b,db,open,count} = await setup(t)
  await onboard(a.core)
  await begin(a)
  while (active(a).position.isWarmup) {
    assert.equal((await a.core.dispatch(entry(a.core))).type,'Saved')
    await act(a,'skip')
  }
  tick(a,0.01)
  assert.equal((await a.core.dispatch({...entry(a.core),loadGrams:25000})).type,'Saved')
  const original = active(a).records.at(-1)
  await flush(a,b)
  a.offline=true
  tick(a,0.002)
  assert.equal((await act(a,'undo',{at:active(a).undoPosition})).type,'Saved')
  if (swap) assert.equal((await act(a,'swap',{at:active(a).position,exerciseId:'dumbbell_bench_press'})).type,'Saved')
  const replacement = await work(a,30000)
  assert.notEqual(original.id,replacement.id)
  for (const d of [a,b]) tick(d,13)
  await act(b,'refresh')
  assert.equal((await pain(b,original.id)).type,'Saved')
  await flush(b)
  a.offline=false
  await open(a)
  await flush(a,b,a)
  const check = visit => {
    assert.equal(visit.painEvents.length,1)
    assert.equal(visit.painEvents[0].exerciseId,original.exerciseId)
    const set = visit.records.find(r=>r.id===replacement.id)
    assert.equal(set.rating,'OK')
    assert.equal(set.correctedRating,undefined)
  }
  for (const d of [a,b]) check(active(d))
  check((await act(a,'finish')).summary)
  await flush(a,b)
  for (const d of [a,b]) {
    await open(d)
    check(d.core.getState().history[0])
  }
  assert.equal(db.prepare('SELECT id FROM PainRow').get().id,-original.id)
  for (const d of [a,b]) assert.equal((await pain(d,replacement.id)).type,'Saved')
  await flush(a,b)
  assert.equal(count('PainRow'),2)
  for (const d of [a,b]) assert.equal(d.core.getState().history[0].records.find(r=>r.id===replacement.id).correctedRating,'PAIN')
})

for (const outcome of ['negative','erased',400,409,413])
test('restore lock survives interrupted full read after '+outcome,async t=>{
  const {a,set,db,open} = await visit(t)
  const previous = await a.port.load()
  await inspect(a,fixture('v7'))
  const reads = []
  a.before = q => {
    if (!q.restore) {
      reads.push(q.cursor)
      throw Error('interrupted read')
    }
    if (typeof outcome==='number') a.rejection={status:outcome,data:{error:'restore_outdated'}}
  }
  if (typeof outcome==='number') {
    assert.equal((await confirm(a)).type,'Failed')
    a.rejection=null
  } else {
    if (outcome==='negative') a.offline=true
    else a.after = () => { a.offline=true; throw Error('lost reply') }
    assert.equal((await confirm(a)).cause,'NEEDS_CONNECTION')
    if (outcome==='erased') db.exec('DELETE FROM heads; DELETE FROM changes; DELETE FROM transactions')
    a.offline=false
    a.after=null
    await open(a)
    assert.equal((await act(a,'loginSync')).type,'Failed')
  }
  await open(a)
  assert.equal(a.core.getState().restorePending,true)
  assert.deepEqual(reads,[0])
  const edit={setId:set.id,loadGrams:30000,reps:[8],rating:'OK'}
  assert.equal((await act(a,'editSet',edit)).cause,'NEEDS_CONNECTION')
  const locked=await a.port.load()
  assert.deepEqual(locked.rows,previous.rows)
  assert.deepEqual(locked.outbox,[])
  a.before=null
  await flush(a)
  assert.equal(a.core.getState().restorePending,false)
  if (outcome==='erased') assert.deepEqual((await a.port.load()).rows,[])
  else assert.equal((await act(a,'editSet',edit)).type,'Saved')
})

test('expiry observed under a pending restore survives rewind and a negative receipt',async t=>{
  const {a,open} = await visit(t)
  const previous = await a.port.load()
  await inspect(a,fixture('v7'))
  a.offline=true
  assert.equal((await confirm(a)).cause,'NEEDS_CONNECTION')
  tick(a,12+30/3600)
  await open(a)
  assert.equal(active(a).expired,true)
  const locked = await a.port.load()
  assert.deepEqual(locked.rows,previous.rows)
  assert.deepEqual(locked.outbox,[])
  tick(a,-1/60)
  await open(a)
  assert.equal(active(a).expired,true)
  a.offline=false
  const commits=[]
  const commit=a.port.commit
  a.port.commit=async change=>{ await commit(change); commits.push(await a.port.load()) }
  await flush(a)
  const installed=commits.find(c=>!c.meta.receipt)
  assert.equal(JSON.parse(installed.rows.find(c=>c.table==='Workout').row.plan).visitExpired,true)
  assert.equal(installed.outbox.length,1)
  await open(a)
  assert.equal((await a.core.dispatch(entry(a.core))).cause,'VISIT_EXPIRED')
})

for (const locked of [false,true])
test('warm-up reductions bind every planned lift before publication, locked '+locked,async t=>{
  const {a,open,db} = await setup(t)
  await onboard(a.core)
  const assist={muscle:'LATS',exerciseIds:['assisted_pull_up']}
  for (const [pick,grams] of [[press,60000],[assist,-20000]]) {
    assert.equal((await begin(a,pick)).type,'Started')
    await work(a,grams)
    assert.equal((await act(a,'finish')).type,'Finished')
  }
  tick(a,14*24-30/3600)
  assert.equal((await act(a,'start',{variant:'FULL',picks:[press,assist],confirmedSameDay:true})).type,'Started')
  await flush(a)
  assert.ok(active(a).position.isWarmup)
  assert.equal(active(a).preview.loadCeilings,undefined)
  if (locked) {
    await inspect(a,fixture('v7'))
    a.offline=true
    assert.equal((await confirm(a)).cause,'NEEDS_CONNECTION')
  }
  const prior = await a.port.load()
  tick(a,1/60)
  const commit = a.port.commit
  a.port.commit = async () => { throw Error('aborted commit') }
  assert.equal((await act(a,'refresh')).cause,'SAVE_FAILED')
  assert.equal(active(a).preview.loadCeilings,undefined)
  assert.deepEqual(await a.port.load(),prior)
  a.port.commit = commit
  assert.equal((await act(a,'refresh')).type,'Ok')
  const limits = active(a).preview.loadCeilings
  assert.equal(limits.machine_chest_press,54000)
  assert.ok(limits.assisted_pull_up < -20000)
  const stored = await a.port.load()
  if (locked) {
    assert.deepEqual(stored.rows,prior.rows)
    assert.deepEqual(stored.outbox,[])
  } else assert.equal(stored.outbox.length,1)
  tick(a,-1/60)
  await open(a)
  assert.deepEqual(active(a).preview.loadCeilings,limits)
  assert.deepEqual(await a.port.load(),stored)
  a.offline=false
  await flush(a)
  assert.deepEqual(JSON.parse(db.prepare("SELECT plan FROM Workout WHERE status='ACTIVE'").get().plan).loadCeilings,limits)
})

for (const cut of ['reply','read']) test('late pain blocks offline after lost '+cut, async t=>{
  const {a,open,count} = await setup(t)
  await onboard(a.core)
  await begin(a)
  const set = await work(a,25000)
  await act(a,'finish')
  await flush(a)
  tick(a,72)
  await open(a)
  a.after = (req,res) => {
    const tx = req.transactions.find(x => x.changes.some(c => c.table==='PainRow'))
    if (tx && res.applied.includes(tx.id)) {
      a.offline = true
      if (cut==='reply') throw Error('lost reply')
    }
  }
  assert.equal((await pain(a,set.id)).type,'Failed')
  assert.equal(count('PainRow'),1)
  assert.equal(count("ExercisePain WHERE status='NEEDS_CHECK'"),1)
  await open(a)
  assert.equal((await begin(a)).type,'NoAllowedExercises')
})

async function closedPress(t) {
  const env = await setup(t)
  const {a,b} = env
  await onboard(a.core)
  await begin(a)
  const first = await work(a,25000)
  const second = await work(a,25000)
  assert.equal(second.exerciseId,first.exerciseId)
  await act(a,'finish')
  await flush(a,b)
  tick(a,72); tick(b,72)
  return {...env,first,second}
}

function assertBlocked(d,exerciseId) {
  const {day,muscles} = d.core.getState()
  assert.ok(day.preview.painFollowUps.some(p=>p.exerciseId===exerciseId && p.kind==='ASK_IF_STILL_IN_PAIN'))
  const offered = [...muscles.flatMap(m=>m.exerciseIds), ...day.muscles.flatMap(m=>m.picked),
    ...day.muscles.flatMap(m=>m.suggestions.map(s=>s.exerciseId)), ...day.preview.slots.map(s=>s.exercise.id)]
  assert.ok(!offered.includes(exerciseId))
}

for (const cut of ['offline','stop request','stop reply','history request',401,409,'conflict','install'])
test('late pain stop survives '+cut+' and a restart before retry',async t=>{
  const {a,b,open,first,count} = await closedPress(t)
  const {id,exerciseId} = first
  let seen = false
  a.offline = cut==='offline'
  a.before = async req=>{
    const changes = req.transactions.flatMap(x=>x.changes)
    if (cut==='stop request' && changes.some(c=>c.painSet===id)) {
      seen = true
      throw Error('stop lost')
    }
    if (!changes.some(c=>c.table==='PainRow')) return
    seen = true
    if (cut==='history request') throw Error('event lost')
    if (typeof cut==='number') a.rejection={status:cut}
    if (cut==='conflict') {
      await act(b,'setMuscleLevel',{muscle:'LATS',level:2})
      await flush(b)
    }
    if (cut==='install') a.port.commit = async ()=>{throw Error('aborted read install')}
  }
  a.after = req=>{
    if (cut==='stop reply' && req.transactions.some(x=>x.changes.some(c=>c.painSet===id))) {
      seen = true
      throw Error('stop reply lost')
    }
  }
  assert.equal((await pain(a,id)).cause,'PAIN_UNCONFIRMED')
  assert.equal(seen,cut!=='offline')
  if (cut===401) assert.equal(a.core.getState().sync.status,'LOGIN_EXPIRED')
  assert.equal(count('PainRow'),cut==='install'?1:0)
  assert.equal(a.core.getState().history[0].painEvents.length,1)
  assertBlocked(a,exerciseId)
  a.offline = true
  a.before = a.after = a.rejection = null
  await open(a)
  assertBlocked(a,exerciseId)
  assert.equal((await begin(a)).type,'NoAllowedExercises')
  assert.equal((await act(a,'planDay',{variant:'FULL',picks:[press]})).cause,'INVALID_INPUT')
  const {outbox,rows} = await a.port.load()
  assert.ok(!outbox.flatMap(e=>e.changes).some(c=>c.table==='PainRow'))
  assert.equal(rows.find(c=>c.table==='ExercisePain').row.lastEvent,first.loggedAt)
  a.offline = false
  await flush(a,b)
  assertBlocked(b,exerciseId)
  assert.equal(count('PainRow'),cut==='install'?1:0)
  assert.equal(a.core.getState().history[0].painEvents.length,1)
  for (let i=0;i<2;i++) assert.equal((await pain(a,id)).type,'Saved')
  assert.equal(count('PainRow'),1)
  assert.equal(count("changes WHERE \"table\"='PainRow'"),1)
  assert.equal(count("ExercisePain WHERE status='NEEDS_CHECK'"),1)
})

test('late pain aborts before any request on local failure and a running visit loses its target on commit',async t=>{
  const {a,open,first} = await closedPress(t)
  await begin(a)
  await flush(a)
  const before = await a.port.load()
  const commit = a.port.commit
  let calls = 0
  a.before = ()=>{ calls++ }
  a.port.commit = batch=>commit({...batch,append:{...batch.append,invalid(){}}})
  assert.equal((await pain(a,first.id)).cause,'SAVE_FAILED')
  assert.equal(calls,0)
  assert.deepEqual(await a.port.load(),before)
  assert.ok(active(a).target)
  a.port.commit = commit
  a.offline = true
  const stale = entry(a.core)
  assert.equal((await pain(a,first.id)).cause,'PAIN_UNCONFIRMED')
  for (let i=0;i<2;i++) {
    assert.equal(active(a).target,null)
    assert.equal((await a.core.dispatch(stale)).cause,'EXERCISE_UNAVAILABLE')
    await open(a)
  }
})

test('a foreign late stop alone removes a live substitute without taking over or changing history',async t=>{
  const {a,b,first,count,open} = await closedPress(t)
  await begin(a,{muscle:'CHEST',exerciseIds:['dumbbell_bench_press']})
  await flush(a,b)
  const offers = async d=>(await act(d,'substitutes',{sessionType:'MUSCLE_DAY',slotOrder:0,swaps:{}}))
    .exercises.map(e=>e.id)
  assert.ok((await offers(b)).includes(first.exerciseId))
  b.offline = true
  assert.equal((await pain(b,first.id)).cause,'PAIN_UNCONFIRMED')
  await open(b)
  assert.ok(!(await offers(b)).includes(first.exerciseId))
  b.offline = false
  await flush(b,a)
  assert.ok(!(await offers(a)).includes(first.exerciseId))
  assert.equal(b.core.getState().sync.otherDeviceActive,true)
  assert.equal(count('PainRow'),0)
  assert.equal(count("ExercisePain WHERE status='NEEDS_CHECK'"),1)
})

for (const order of ['stop first','event first','answer first','lost reply'])
test('late pain is one report across replicas and respects a later answer: '+order,async t=>{
  const {a,b,open,first,count,db} = await closedPress(t)
  const {id,exerciseId} = first
  a.offline = order!=='lost reply'
  if (!a.offline) a.after = req=>{
    if (req.transactions.some(x=>x.changes.some(c=>c.table==='PainRow'))) {
      a.offline = true
      throw Error('lost reply')
    }
  }
  assert.equal((await pain(a,id)).cause,'PAIN_UNCONFIRMED')
  await open(a)
  assertBlocked(a,exerciseId)
  const clear = async d=>{
    assert.equal((await act(d,'answerStillInPain',{exerciseId,yes:false})).type,'Ok')
    assert.equal(d.core.getState().day.preview.painFollowUps.length,0)
  }
  if (order==='stop first') {
    a.offline = false
    await flush(a,b)
    assert.equal(count('PainRow'),0)
    assertBlocked(b,exerciseId)
    await clear(b)
    await flush(b)
    await open(b)
    assert.equal((await pain(b,id)).type,'Saved')
  } else if (order==='event first') {
    assert.equal((await pain(b,id)).type,'Saved')
    await clear(b)
    await flush(b)
  } else {
    await clear(a)
    if (order==='answer first') assert.equal((await pain(b,id)).type,'Saved')
  }
  a.offline = false
  a.after = null
  await open(a)
  assert.equal((await pain(a,id)).type,'Saved')
  await flush(b,a)
  assert.equal(count("changes WHERE \"table\"='PainRow'"),1)
  assert.equal(count('changes WHERE painSet IS NOT NULL'),1)
  assert.equal(db.prepare('SELECT status FROM ExercisePain').get().status,'RETURNING')
  for (const d of [a,b]) {
    await open(d)
    assert.equal(d.core.getState().day.preview.painFollowUps.length,0)
    assert.equal(d.core.getState().history[0].painEvents.length,1)
    assert.equal(d.core.getState().sync.pending,0)
  }
})

for (const reverse of [false,true]) test('two distinct late stops suspend at the same clock, reversed '+reverse,async t=>{
  const {a,b,open,first,second,count,db} = await closedPress(t)
  assert.equal(first.loggedAt,second.loggedAt)
  for (const [d,set] of [[a,first],[b,second]]) {
    d.offline = true
    assert.equal((await pain(d,set.id)).cause,'PAIN_UNCONFIRMED')
    assertBlocked(d,set.exerciseId)
    d.offline = false
  }
  const order = reverse ? [b,a] : [a,b]
  await flush(...order,...order)
  assert.equal(count('PainRow'),0)
  assert.equal(db.prepare('SELECT status FROM ExercisePain').get().status,'SUSPENDED')
  for (const d of order) {
    await open(d)
    assert.equal(d.core.getState().day.preview.painFollowUps[0].kind,'DISCUSS_REPEATED_PAIN_WITH_CLINICIAN')
    for (const set of [second,first]) assert.equal((await pain(d,set.id)).type,'Saved')
  }
  assert.equal(count('PainRow'),2)
  assert.equal(count('changes WHERE painSet IS NOT NULL'),2)
  assert.equal(db.prepare('SELECT status FROM ExercisePain').get().status,'SUSPENDED')
})

test('a new late set outside the recurrence window asks again and its retry does not suspend',async t=>{
  const {a,first,count} = await closedPress(t)
  assert.equal((await pain(a,first.id)).type,'Saved')
  await act(a,'answerStillInPain',{exerciseId:first.exerciseId,yes:false})
  tick(a,15*24)
  await begin(a)
  const later = await work(a)
  await act(a,'finish')
  await flush(a)
  for (let i=0;i<2;i++) assert.equal((await pain(a,later.id)).type,'Saved')
  assert.equal(count('PainRow'),2)
  assert.equal(count("ExercisePain WHERE status='NEEDS_CHECK'"),1)
  assertBlocked(a,first.exerciseId)
})

test('late pain is durable before even the first read, including on a foreign running visit',async t=>{
  const {a,b,set,count,open} = await visit(t)
  const reading = Promise.withResolvers()
  const release = Promise.withResolvers()
  b.before = async req=>{
    reading.resolve(req)
    await release.promise
    throw Error('interrupted before upload')
  }
  const request = pain(b,set.id)
  try {
    assert.deepEqual((await reading.promise).transactions,[])
    const saved = await b.port.load()
    assert.equal(saved.outbox.at(-1).changes.find(c=>c.table==='ExercisePain').painSet,set.id)
    assert.ok(!saved.rows.some(c=>c.table==='PainRow'))
    assert.equal(active(b).target,null)
    await open(b)
    assert.equal(active(b).target,null)
    assert.equal(b.core.getState().sync.otherDeviceActive,true)
  } finally { release.resolve() }
  assert.equal((await request).cause,'PAIN_UNCONFIRMED')
  assert.equal(count('ExercisePain'),0)
  b.before = null
  assert.equal((await pain(b,set.id)).type,'Saved')
  await flush(a)
  assert.equal(active(a).target,null)
  assert.equal(count('PainRow'),1)
  assert.equal(a.core.getState().sync.otherDeviceActive,false)
})

const markPain = (d,id,area,noteFa) => act(d,'editSet',{setId:id,rating:'PAIN',area,noteFa})
function cutHistory(d,cut) {
  d.before = req=>{
    if (cut==='request' && req.transactions.some(x=>x.changes.some(c=>c.table==='PainRow')))
      throw Error('lost request')
  }
  d.after = (req,res)=>{
    const tx = req.transactions.find(x=>x.changes.some(c=>c.table==='PainRow'))
    if (tx && res.applied.includes(tx.id)) {
      d.offline = true
      if (cut==='reply') throw Error('lost reply')
    }
  }
}

for (const prior of [false,true]) test('pending pain blocks home display and a stale completion, prior '+prior,async t=>{
  const {a,b,open,count} = await setup(t)
  await onboard(a.core)
  if (prior) {
    await begin(a)
    const old = await work(a,25000)
    await act(a,'finish')
    assert.equal((await markPain(a,old.id,'ELBOW','first')).type,'Saved')
    tick(a,72); tick(b,72)
    await open(a)
    await act(a,'answerStillInPain',{exerciseId:old.exerciseId,yes:false})
  }
  assert.equal((await begin(a)).type,'Started')
  const set = await work(a)
  await act(a,'finish')
  await flush(a,b)
  const id = a.core.getState().home.moves[0].id
  if (prior) cutHistory(a,'read')
  else a.offline = true
  assert.equal((await markPain(a,set.id,'LOWER_BACK','second')).cause,'PAIN_UNCONFIRMED')
  assert.equal(count('PainRow'),prior?2:0)
  if (!prior) await act(a,'answerStillInPain',{exerciseId:set.exerciseId,yes:false})
  const immediate = a.core.getState().home
  await open(a)
  assert.equal((await act(a,'finishExtra',{id,easy:true})).type,'Failed')
  assert.equal(immediate,null)
  assert.equal(a.core.getState().home,null)
  assert.equal(a.core.getState().history[0].painEvents.length,1)
  assert.equal((await a.port.load()).rows.filter(c=>c.table==='PainRow').length,prior?1:0)
  if (!prior) {
    a.offline = false
    await flush(a,b)
    assert.equal(b.core.getState().home,null)
    assert.equal((await act(b,'finishExtra',{id,easy:true})).type,'Failed')
    assert.equal(count("ExercisePain WHERE status='RETURNING'"),1)
    tick(b,24)
    await open(b)
    assert.ok(b.core.getState().home)
  } else {
    tick(a,24)
    await open(a)
    assert.equal(a.core.getState().home,null)
  }
})

for (const cut of ['request','reply','read','background']) test('late pain keeps the first accepted details after lost '+cut,async t=>{
  const {a,b,first,open,db,count} = await closedPress(t)
  const {id,exerciseId} = first
  cutHistory(a,cut)
  assert.equal((await markPain(a,id,'ELBOW','first')).cause,'PAIN_UNCONFIRMED')
  assert.equal(count('PainRow'),cut==='request'?0:1)
  a.before = a.after = null
  await open(a)
  await act(a,'answerStillInPain',{exerciseId,yes:false})
  a.offline = true
  assert.deepEqual(await markPain(a,id,'ELBOW','first'),{type:'Failed',cause:'PAIN_UNCONFIRMED',stopped:false})
  a.offline = false
  if (cut==='background') await flush(a)
  const [area,note] = cut==='request' ? ['LOWER_BACK','second'] : ['ELBOW','first']
  const retry = await markPain(a,id,'LOWER_BACK','second')
  if (cut==='request') assert.equal(retry.type,'Saved')
  else assert.equal(retry.cause,'PAIN_ALREADY_SAVED')
  const read = ()=>db.prepare('SELECT * FROM PainRow').get()
  const original = read()
  assert.equal(original.area,area)
  assert.equal(original.noteFa,note)
  assert.equal(original.id,-id)
  assert.equal(original.createdAt,first.loggedAt)
  assert.equal((await markPain(a,id,area,note)).type,'Saved')
  for (const [other,text] of [[area,null],[area,'changed'],['KNEE',note]])
    assert.equal((await markPain(a,id,other,text)).cause,'PAIN_ALREADY_SAVED')
  assert.deepEqual(read(),original)
  assert.equal(count("changes WHERE \"table\"='PainRow'"),1)
  assert.equal(count('PainRow'),1)
  assert.equal(count('changes WHERE painSet IS NOT NULL'),1)
  assert.equal(count("ExercisePain WHERE status='RETURNING'"),1)
  await flush(b)
  for (const d of [a,b]) {
    await open(d)
    const events = d.core.getState().history[0].painEvents
    assert.equal(events.length,1)
    assert.equal(events[0].area,area)
    assert.equal(events[0].noteFa,note)
  }
})

for (const kind of ['STRETCH','POSTURE']) test('pending pain closes active '+kind+' on the owning device',async t=>{
  const {a,b,open,count} = await setup(t)
  await onboard(a.core)
  assert.equal((await act(a,'start',{variant:'FULL',picks:kind==='STRETCH'?[press]:null,confirmedSameDay:true})).type,'Started')
  while (active(a).position && !(kind==='POSTURE' && active(a).restMove)) {
    assert.equal((await a.core.dispatch(entry(a.core))).type,'Saved')
    if (kind==='STRETCH' || !active(a).restMove) await act(a,'skip')
  }
  const offer = ()=>kind==='STRETCH' ? active(a).extras.find(e=>e.kind===kind && e.state==='OPEN') : active(a).restMove
  const {id} = offer()
  const first = active(a).records.find(r=>!r.position.isWarmup)
  await flush(a,b)
  cutHistory(b,'request')
  assert.equal((await pain(b,first.id)).cause,'PAIN_UNCONFIRMED')
  await flush(a)
  assert.equal(count('PainRow'),0)
  assert.equal(active(a).painEvents.length,1)
  assert.ok(!offer())
  await open(a)
  assert.ok(!offer())
  assert.equal((await act(a,'finishExtra',{id,easy:true})).type,'Failed')
})

test('deleting a pending set clears its marker but retains the lift caution',async t=>{
  const {a,b,first,open,count} = await closedPress(t)
  a.offline = true
  assert.equal((await pain(a,first.id)).cause,'PAIN_UNCONFIRMED')
  a.offline = false
  assert.equal((await act(a,'deleteSet',{setId:first.id})).type,'Saved')
  await flush(b)
  for (const d of [a,b]) {
    await open(d)
    assert.deepEqual((await d.port.load()).meta.painStops,{})
    assertBlocked(d,first.exerciseId)
  }
  assert.equal(count('PainRow'),0)
})

test('a competing retry before readback cannot change the accepted pain details',async t=>{
  const {a,b,first,db,count} = await closedPress(t)
  let peer
  a.after = async req=>{
    if (req.transactions.some(x=>x.changes.some(c=>c.table==='PainRow')))
      peer = await markPain(b,first.id,'ELBOW','peer')
  }
  assert.equal((await markPain(a,first.id,'ELBOW','mine')).type,'Saved')
  assert.equal(peer.cause,'PAIN_ALREADY_SAVED')
  assert.equal(db.prepare('SELECT noteFa FROM PainRow').get().noteFa,'mine')
  assert.equal(count("changes WHERE \"table\"='PainRow'"),1)
  assert.equal(count('changes WHERE painSet IS NOT NULL'),1)
})

test('offline deletion in an expired visit removes an acknowledged stop marker immediately',async t=>{
  const {a,b,set,open,count} = await visit(t)
  tick(a,13)
  await open(a)
  cutHistory(a,'request')
  assert.equal((await pain(a,set.id)).cause,'PAIN_UNCONFIRMED')
  assert.equal((await a.port.load()).meta.painStops[set.id],set.exerciseId)
  a.offline = true
  assert.equal((await act(a,'deleteSet',{setId:set.id})).type,'Saved')
  await open(a)
  assert.deepEqual((await a.port.load()).meta.painStops,{})
  assert.equal(active(a).painEvents.length,0)
  a.offline = false
  await flush(a,b)
  assert.equal(count("ExercisePain WHERE status='NEEDS_CHECK'"),1)
  assert.deepEqual((await b.port.load()).meta.painStops,{})
})

for (const cut of ['request','reply','read']) test('stored knee pain survives a retry with lost '+cut,async t=>{
  const {a,first,open,db,count} = await closedPress(t)
  const quad = a.core.getState().home.moves.find(m=>m.moveId==='quad_set')
  assert.ok(quad)
  assert.equal((await markPain(a,first.id,'KNEE','first')).type,'Saved')
  const original = db.prepare('SELECT * FROM PainRow').get()
  let reads = 0
  a.before = req=>{
    assert.equal(req.transactions.length,0)
    if (++reads>1 || cut==='request') throw Error('lost read')
  }
  a.after = ()=>{ if (cut==='reply') throw Error('lost reply') }
  const retry = ()=>markPain(a,first.id,'ELBOW','replacement')
  assert.equal((await retry()).cause,cut==='read'?'PAIN_ALREADY_SAVED':'PAIN_UNCONFIRMED')
  assert.equal(reads,1)
  a.offline = true
  await open(a)
  assert.ok(!a.core.getState().home?.moves.some(m=>m.moveId==='quad_set'))
  assert.equal((await act(a,'finishExtra',{id:quad.id,easy:true})).type,'Failed')
  a.offline = false
  a.before = a.after = null
  assert.equal((await retry()).cause,'PAIN_ALREADY_SAVED')
  assert.deepEqual(db.prepare('SELECT * FROM PainRow').get(),original)
  assert.deepEqual((await a.port.load()).rows.find(c=>c.table==='PainRow').row,{...original})
  assert.equal(count("changes WHERE \"table\"='PainRow'"),1)
  assert.equal(count('changes WHERE painSet IS NOT NULL'),1)
})

test('simple9 direct: a change to knee cannot diverge from the offline elbow report',async t=>{
  const {a,first,open,db,count} = await closedPress(t)
  assert.equal((await markPain(a,first.id,'ELBOW','original')).type,'Saved')
  const original = db.prepare('SELECT * FROM PainRow').get()
  const home = a.core.getState().home
  assert.ok(home.moves.some(m=>m.moveId==='quad_set'))
  cutHistory(a,'read')
  const result = await markPain(a,first.id,'KNEE','original')
  a.offline = true
  await open(a)
  assert.deepEqual(db.prepare('SELECT * FROM PainRow').get(),original)
  assert.deepEqual((await a.port.load()).rows.find(c=>c.table==='PainRow').row,{...original})
  assert.deepEqual(a.core.getState().home,home)
  assert.equal(result.cause,'PAIN_ALREADY_SAVED')
  assert.equal(count("changes WHERE \"table\"='PainRow'"),1)
})

test('simple9 untouched: reopening before a lost read recovers cannot clear either field',async t=>{
  const {a,first,open,db,count} = await closedPress(t)
  cutHistory(a,'read')
  assert.equal((await markPain(a,first.id,'ELBOW','original')).cause,'PAIN_UNCONFIRMED')
  const original = db.prepare('SELECT * FROM PainRow').get()
  await open(a)
  assert.equal(a.core.getState().history[0].painEvents[0].pending,true)
  assert.equal(a.core.getState().home,null)
  a.offline = false
  a.after = null
  const retry = await markPain(a,first.id,undefined,null)
  assert.deepEqual(db.prepare('SELECT * FROM PainRow').get(),original)
  assert.deepEqual((await a.port.load()).rows.find(c=>c.table==='PainRow').row,{...original})
  assert.equal(retry.cause,'PAIN_ALREADY_SAVED')
  assert.equal(count("changes WHERE \"table\"='PainRow'"),1)
})
