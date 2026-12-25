import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import {createCore,indexedDBPort} from '../build/dist/core.mjs'
import {onboard,entry,now,zone} from './training.mjs'
import assert from 'node:assert/strict'
import {snapshot} from './snapshot.mjs'
import {test} from 'node:test'
import {readFileSync} from 'node:fs'

const backup=readFileSync('../../core/data/src/test/resources/fixtures/v6.bsbak')
const key=c=>JSON.stringify([c.table,c.key])
const ordered=rows=>rows.toSorted((a,b)=>key(a).localeCompare(key(b)))
const first=Number(process.env.MODEL_FIRST??1)
const count=Number(process.env.MODEL_COUNT??60)

function replica() {
  const log=[], seen=new Set(), heads=new Map(), deleted=new Set()
  return {
    rows:()=>[...heads.values()],
    post({cursor,deviceId,transactions}) {
      const rebase=transactions.length>0 && cursor!==log.length
      if(!rebase) for(const tx of transactions) {
        if(seen.has(tx.id)) continue
        seen.add(tx.id)
        for(const {insert,...change} of tx.changes) {
          if(change.table==='SetLog') {
            if(!change.row) deleted.add(change.key)
            else if(insert) deleted.delete(change.key)
            else if(deleted.has(change.key)) continue
          }
          log.push({...change,seq:log.length+1,deviceId,receipt:tx.id})
          if(change.row) heads.set(key(change),change)
          else heads.delete(key(change))
        }
      }
      return {applied:rebase?[]:transactions.map(tx=>tx.id),changes:log.slice(cursor),cursor:log.length,rebase,more:false}
    }
  }
}

// The long run also drives the production sync transaction and its Room views.
async function backend() {
  if(!process.env.MODEL_SQL) return replica()
  const {DatabaseSync}=await import('node:sqlite')
  const {migrate,atomic}=await import('../../server/dist/database.js')
  const {sync}=await import('../../server/dist/sync.js')
  const db=new DatabaseSync(':memory:')
  migrate(db)
  return {post:q=>atomic(db,()=>sync(db,q,q.deviceId)),close:()=>db.close(),
    rows:()=>db.prepare('SELECT "table",key,row FROM current_rows').all().map(r=>({...r,row:JSON.parse(r.row)}))}
}

async function scenario(seed) {
  let x=seed, tick=0
  const random=n=>{x=(Math.imul(x,1664525)+1013904223)>>>0;return Math.floor(x*n/4294967296)}
  const server=await backend()
  const devices=[0,1,2].map(i=>({i,online:true,loss:false}))
  const clock=()=>new Date(Date.parse(now())+tick*60000).toISOString()
  const send=(d,type,data={})=>d.core.dispatch({type,...data})
  const active=d=>d.core.getState().active
  const expected=new Map(), pains=new Set(), extras=new Map(), answered=new Set()
  const trace=[]
  async function open(d) {
    await d.core?.close()
    d.port=await indexedDBPort('model-'+seed+'-'+d.i)
    d.core=await createCore({port:d.port,deviceNumber:seed%2?12:12+d.i,autoSync:false,zone,now:clock,
      transport:async req=>{
        if(!d.online) throw Error('offline')
        const data=server.post(req)
        if(d.loss && req.transactions.length){d.loss=false;throw Error('lost')}
        return {status:200,data}
      }})
  }
  async function flush(d) {
    const result=await send(d,'sync')
    if(d.online && !d.loss && result.type!=='Ok' && d.core.getState().sync.status!=='OFFLINE')
      assert.fail(JSON.stringify(result))
  }
  async function act(d,cmd) {
    const s=d.core.getState(), a=s.active
    trace.push(d.i+cmd)
    const run=(type,data)=>send(d,type,data)
    if(cmd==='start') return run('start',{variant:'SHORT',confirmedSameDay:true,picks:null})
    if(cmd==='home'||cmd==='extra') {
      const e=(cmd==='home'?s.home?.moves:a?.extras)?.find(e=>e.state==='OPEN')
      if(e && (await run('finishExtra',{id:e.id,easy:false})).type==='Ok')
        extras.set(e.id,clock())
      return
    }
    if(cmd==='clear' || cmd==='yes') {
      const f=s.day?.preview.painFollowUps[0]
      if(f) {
        const type=f.kind==='ASK_IF_STILL_IN_PAIN'?'answerStillInPain':'reactivateManually'
        const yes=cmd==='yes'
        if(yes && type!=='answerStillInPain') return
        if((await run(type,{exerciseId:f.exerciseId,yes})).type==='Ok' && !yes) {
          for(const {table,row} of (await d.port.load()).rows)
            if(table==='PainRow' && row.exerciseId===f.exerciseId) answered.add(new Date(row.createdAt).toISOString())
        }
      }
      return
    }
    if(cmd==='take') return run('takeOver')
    if(!a) return
    if(cmd==='finish') return run('finish')
    if(cmd==='undo' && a.undoPosition) {
      const prior=a.records
      if((await run('undo',{at:a.undoPosition})).type==='Saved')
        for(const r of prior) if(!active(d).records.some(n=>n.id===r.id)) expected.delete(r.loggedAt)
    }
    if(cmd==='edit') {
      const r=a.records.find(r=>r.status==='DONE' && !r.position.isWarmup)
      if(r) await run('editSet',{setId:r.id,reps:[9],rating:'OK',loadGrams:r.loadGrams})
    }
    const at=a.position
    if(!at) return
    if(cmd==='log') {
      await run('skip')
      if((await d.core.dispatch(entry(d.core))).type==='Saved') expected.set(clock(),a.currentSlot.exercise.id)
    }
    if(cmd==='skip') await run('skipSlot',{at})
    if(cmd==='swap') {
      const choices=await run('substitutes',{sessionType:'MUSCLE_DAY',slotOrder:at.slotOrder,swaps:{}})
      if(choices.exercises?.length) await run('swap',{at,exerciseId:choices.exercises[0].id})
    }
    if(cmd==='pain' && !a.awaitingPainDecision) {
      await run('reportPain',{at,area:'SHOULDER',noteFa:null})
      if(active(d)?.painEvents.some(p=>Date.parse(p.createdAt)===Date.parse(clock()))) pains.add(clock())
    }
  }
  try {
    for(const d of devices) await open(d)
    const [a,b,c]=devices
    await onboard(a.core); await flush(a); await flush(b); await flush(c)
    // A restore intentionally removes only the snapshot known to its author.
    if(seed%4===0){
      await act(a,'start');await flush(a);await flush(b)
      const stale=b.core.getState().restoreRevision
      await send(b,'inspect',{file:backup,password:'synthetic-fixture'})
      await act(a,'extra');await act(a,'skip');await flush(a);await flush(b)
      assert.equal((await send(b,'restore',{confirmed:true,exportedRevision:stale})).cause,'EXPORT_OUTDATED')
      await act(b,'take')
      assert.equal((await send(b,'restore',{confirmed:true,exportedRevision:b.core.getState().restoreRevision})).cause,'EXPORT_OUTDATED')
      await flush(b)
      const exportedRevision=b.core.getState().restoreRevision
      await act(a,'log')
      assert.equal((await send(b,'restore',{confirmed:true,exportedRevision})).type,'Restored')
      if(seed%8===0) await flush(a)
      await flush(b);await open(a);await flush(a)
    } else {
      for(const d of devices) await act(d,'start')
      for(const d of devices){tick++;await act(d,'log')}
      if(seed%3===0) for(const d of devices) {
        await act(d,'finish')
        if(d!==b) {
          const {meta,outbox}=await d.port.load()
          const replace=outbox.map(({priorRows,priorWorkout,painBasis,...e})=>({...e,
            changes:e.changes.filter(c=>c.table!=='ActiveCursor'||c.row)}))
          await d.port.commit({meta:{...meta,revision:meta.revision+1},changes:[],replace})
          await open(d)
        }
      }
    }
    const actions=['log','log','log','edit','undo','swap','pain','clear','extra','home','finish','skip','start','take']
    for(let i=0;i<42;i++) {
      tick+=i===19 && seed%2===0 ? 30*1440 : 1
      const d=devices[random(3)]
      if(random(6)===0) d.online=!d.online
      if(random(9)===0) d.loss=true
      if(random(3)===0) await flush(d)
      if(i===20 || random(17)===0) await open(d)
      const state=d.core.getState()
      const cmd=state.sync.otherDeviceActive && random(2)?'take':
        !state.active && random(2)?'start':actions[random(actions.length)]
      if((seed+i)%11===0) await act(d,'yes')
      await act(d,cmd)
    }
    for(let round=0;round<3;round++) for(const d of devices){
      d.online=true;d.loss=false;await flush(d)
    }
    for(const d of devices) await send(d,'refresh')
    const rows=ordered(server.rows())
    const table=name=>rows.filter(r=>r.table===name).map(r=>r.row)
    const cursor=table('ActiveCursor')[0]
    assert.deepEqual(table('Workout').filter(w=>w.status==='ACTIVE').map(w=>w.id),cursor?[cursor.sessionId]:[])
    const logs=table('SetLog').filter(r=>r.status==='DONE')
    assert.equal(new Set(logs.map(r=>r.token)).size,logs.length,"duplicate position")
    assert.deepEqual(logs.map(r=>new Date(r.loggedAt).toISOString()).sort(),[...expected.keys()].sort())
    for(const r of logs) assert.equal(r.exerciseId,expected.get(new Date(r.loggedAt).toISOString()))
    assert.deepEqual(table('PainRow').map(r=>new Date(r.createdAt).toISOString()).sort(),[...pains].sort())
    const done=table('ExtraRow').filter(r=>JSON.parse(r.detail).state==='DONE')
    for(const [id,at] of extras) assert.ok(done.some(r=>r.slot===id || new Date(r.at).toISOString()===at),id)
    assert.equal(new Set(done.map(r=>r.at)).size,done.length)
    for(const r of table('PainRow')) if(!answered.has(new Date(r.createdAt).toISOString())) {
      const pain=table('ExercisePain').find(p=>p.exerciseId===r.exerciseId)
      assert.ok(['SUSPENDED','NEEDS_CHECK'].includes(pain?.status),r.exerciseId)
    }
    for(const d of devices){
      const saved=await d.port.load()
      assert.equal(saved.outbox.length,0)
      assert.deepEqual(ordered(saved.rows).map(key),rows.map(key))
      ordered(saved.rows).forEach((row,i)=>assert.deepEqual(row,rows[i],key(row)))
      assert.deepEqual(active(d),active(a))
      assert.deepEqual(d.core.getState().history,a.core.getState().history)
    }
  } catch(e) {
    console.error('model seed',seed,trace.join(' '))
    throw e
  } finally {
    for(const d of devices) await d.core?.close()
    server.close?.()
  }
}
test('three replicas converge without losing owner events',async()=>{
  const seeds = new Set(Array.from({length:count},(_,i)=>first+i))
  // Keep regressions from long SQLite runs in the everyday gate.
  if(!process.env.MODEL_COUNT) for(const seed of [125,167,210,215,402,621,790]) seeds.add(seed)
  for(const seed of seeds) await scenario(seed)
})

// Release builds are deliberately not shipped in the repository. For the
// everyday gate replay small captured IndexedDB and server snapshots made
// by the same driver against the unmodified 2ae90e3 browser bundle.
import {gzipSync,gunzipSync} from 'node:zlib'
import {writeFileSync} from 'node:fs'
import {pathToFileURL} from 'node:url'
const release=process.env.RELEASE_ROOT
const legacy=release && await import(pathToFileURL(release+'/web/core/build/dist/core.mjs'))
const captureFile=new URL('./legacy-queues.json.gz',import.meta.url)
const captured=legacy?{}:JSON.parse(gunzipSync(readFileSync(captureFile)))

async function upgradeScenario(seed) {
  let x=seed,tick=0
  const random=n=>{x=(Math.imul(x,1664525)+1013904223)>>>0;return Math.floor(x*n/4294967296)}
  const clock=()=>new Date(Date.parse(now())+tick*1000).toISOString()
  const server=await backend(), transcript=[], trace=[]
  const devices=Array.from({length:1+seed%3},(_,i)=>({i}))
  const send=(d,type,data={})=>d.core.dispatch({type,...data})
  const active=d=>d.core.getState().active
  const expected=new Map(),deleted=new Set(),pain=new Set(),done=new Set()
  const name=d=>'release-'+seed+'-'+d.i
  async function open(d,old){
    await d.core?.close()
    d.port=await indexedDBPort(name(d))
    d.core=await (old?legacy.createCore:createCore)({port:d.port,autoSync:false,zone,now:clock,deviceNumber:21+d.i,
      transport:async q=>{
        if(d.offline || (d.pullOnly && q.transactions.length)) throw Error('offline')
        // The old wire envelope used schema 6. Its tables are a subset of 7.
        const req={...q,schema:7}
        const data=server.post(req)
        if(old && q.transactions.length) transcript.push(req)
        if(d.lost && q.transactions.length){d.lost=false;throw Error('lost ack')}
        return {status:200,data}
      }})
  }
  async function log(d) {
    if(!active(d)?.position) return
    tick++
    await send(d,'skip')
    const command=entry(d.core)
    if((await d.core.dispatch(command)).type==='Saved')
      expected.set(clock(),{load:20000,reps:8})
  }
  async function edit(d) {
    const record=active(d)?.records.find(r=>!r.position.isWarmup&&r.status==='DONE')
    if(!record) return
    if((await send(d,'editSet',{setId:record.id,loadGrams:25000,reps:[9],rating:'OK'})).type==='Saved')
      if(!deleted.has(record.id)) expected.set(new Date(record.loggedAt).toISOString(),{load:25000,reps:9})
  }
  async function undo(d) {
    const a=active(d)
    if(!a?.undoPosition) return
    if((await send(d,'undo',{at:a.undoPosition})).type==='Saved')
      for(const r of a.records) if(!active(d).records.some(n=>n.id===r.id)) {
        expected.delete(new Date(r.loggedAt).toISOString());deleted.add(r.id)
      }
  }
  async function report(d) {
    const at=active(d)?.position
    if(!at) return
    tick++
    await send(d,'reportPain',{at,area:'SHOULDER',noteFa:null})
    if(active(d)?.painEvents.some(p=>Date.parse(p.createdAt)===Date.parse(clock()))) pain.add(clock())
  }
  const start=d=>send(d,'start',{variant:'SHORT',confirmedSameDay:true,swaps:{},picks:null})
  const sync=d=>send(d,'sync')
  try {
    const [a,b]=devices
    if(legacy){
      for(const d of devices) await open(d,true)
      await onboard(a.core,true)
      await sync(a)
      for(let visit=0;visit<1+seed%2;visit++) {
        tick++; await start(a)
        while(active(a)?.position?.isWarmup) await log(a)
        await log(a)
        if(visit+1<1+seed%2){await send(a,'finish');await sync(a)}
      }
      await sync(a)
      for(const d of devices.slice(1)) await sync(d)
      a.offline=true
      await edit(a);await sync(a)
      if(b) {
        await send(b,'takeOver');await sync(b)
        if(random(2)){await undo(b);await log(b);await sync(b)}
      }
      for(const d of devices) {
        tick++
        if(random(2)) await log(d)
        if(random(5)===0) await report(d)
        if(random(2)) await send(d,'finish')
        if(random(3)===0) {
          await send(d,'inspect',{file:backup,password:'synthetic-fixture'})
          d.restore=(await send(d,'restore',{confirmed:true,exportDownloaded:true})).type==='Restored'
        }
        d.offline=false
        if(!d.restore && random(2)) {
          d.pullOnly=!!random(2);d.lost=true;await sync(d)
          d.pullOnly=false;d.lost=false
        }
      }
      if(process.env.CAPTURE_QUEUES) captured[seed]={tick,x,transcript,expected:[...expected],deleted:[...deleted],pain:[...pain],
        snapshots:await Promise.all(devices.map(async d=>({...await d.port.load(),restore:d.restore})))}
    } else {
      const saved=captured[seed]
      tick=saved.tick;x=saved.x
      for(const q of saved.transcript) server.post(q)
      for(const [id,e] of saved.expected) expected.set(id,e)
      for(const id of saved.deleted) deleted.add(id)
      for(const at of saved.pain) pain.add(at)
      for(const d of devices) {
        const {rows,meta,outbox,restore}=saved.snapshots[d.i]
        d.restore=restore
        const port=await indexedDBPort(name(d))
        await port.commit({changes:rows,meta:{...meta,revision:1},replace:outbox})
        port.close()
      }
    }
    const waiting=[...devices],ready=[]
    while(waiting.length) {
      const [d]=waiting.splice(random(waiting.length),1)
      ready.push(d);trace.push(d.i)
      await open(d,false)
      await send(d,random(2)?'loginSync':'sync')
      if(d.restore) {
        assert.equal(d.core.getState().restoreDropped,true)
        await open(d,false)
        assert.equal(d.core.getState().restoreDropped,true)
        await send(d,'dismissRestoreNotice')
        assert.equal(d.core.getState().restoreDropped,false)
      }
      for(let i=random(6)+1;i>0;i--){
        tick++
        const peer=ready[random(ready.length)]
        const op=random(9);trace.push(peer.i+'.'+op)
        if(op===0) await send(peer,'takeOver')
        else if(op===1) await send(peer,'finish')
        else if(op===2) await edit(peer)
        else if(op===3) await undo(peer)
        else if(op===4) await report(peer)
        else if(op===5) { peer.lost=true;await sync(peer);peer.lost=false }
        else if(!active(peer)) await start(peer)
        else if(op===6) {
          const block=active(peer).extras.find(e=>e.state==='OPEN')
          if(block && (await send(peer,'finishExtra',{id:block.id,easy:false})).type==='Ok') done.add(block.id)
        } else await log(peer)
      }
    }
    for(let i=0;i<3;i++) for(const d of devices) assert.equal((await sync(d)).type,'Ok')
    const rows=ordered(server.rows())
    const table=name=>rows.filter(r=>r.table===name).map(r=>r.row)
    const logs=table('SetLog').filter(r=>r.status==='DONE')
    assert.equal(new Set(logs.map(r=>r.token)).size,logs.length,'duplicate position')
    for(const row of logs) {
      assert.ok(!deleted.has(row.id),'resurrected set')
      assert.deepEqual({load:row.loadGrams,reps:JSON.parse(row.reps)[0]},expected.get(new Date(row.loggedAt).toISOString()))
    }
    assert.deepEqual(logs.map(r=>new Date(r.loggedAt).toISOString()).sort(),[...expected.keys()].sort())
    assert.deepEqual(table('PainRow').map(r=>new Date(r.createdAt).toISOString()).sort(),[...pain].sort())
    for(const id of done) assert.ok(table('ExtraRow').some(r=>r.slot===id&&JSON.parse(r.detail).state==='DONE'))
    assert.deepEqual(table('Workout').filter(r=>r.status==='ACTIVE').map(r=>r.id),table('ActiveCursor').map(r=>r.sessionId))
    for(const d of devices){
      const data=await d.port.load()
      assert.equal(data.outbox.length,0)
      assert.deepEqual(ordered(data.rows),rows)
    }
    // A confirmed restore can deliberately reinsert an ID that has a
    // tombstone. Compare full rows, including the earlier edits and tokens.
    const owner=devices[random(devices.length)]
    if(active(owner)) {
      await send(owner,'takeOver')
      await send(owner,'finish')
      assert.equal((await sync(owner)).type,'Ok')
    }
    const baseline=(await owner.port.load()).rows
    const archive=snapshot(baseline,clock())
    const sets=rows=>ordered(rows.filter(r=>r.table==='SetLog'))
    const original=sets(baseline)
    assert.ok(original.length)
    async function restore(file) {
      assert.equal((await send(owner,'inspect',{file,password:'synthetic-fixture'})).type,'Valid')
      const exportedRevision=owner.core.getState().restoreRevision
      assert.equal((await send(owner,'restore',{confirmed:true,exportedRevision})).type,'Restored')
      owner.lost=!!random(2)
      await sync(owner)
      owner.lost=false
      assert.equal((await sync(owner)).type,'Ok')
    }
    async function signIn(expected) {
      assert.deepEqual(sets(server.rows()),expected)
      for(let i=random(3);i>=0;i--) {
        const peer=devices[random(devices.length)]
        assert.equal((await send(peer,'loginSync')).type,'Ok')
        assert.deepEqual(sets((await peer.port.load()).rows),expected)
        assert.deepEqual(sets(server.rows()),expected)
      }
    }
    for(let n=1+random(2);n>0;n--) {
      trace.push('replace')
      await restore(backup)
      assert.deepEqual(sets(server.rows()),[])
      trace.push('restore')
      await restore(archive)
      await signIn(original)
      tick++
      assert.equal((await start(owner)).type,'Started')
      await log(owner)
      const later=sets((await owner.port.load()).rows).filter(c=>c.row.sessionId===active(owner).id)
      assert.equal(later.length,1)
      await send(owner,'finish')
      await sync(owner)
      await signIn(ordered([...original,...later]))
    }
    for(const d of devices) {
      assert.equal((await sync(d)).type,'Ok')
      const data=await d.port.load()
      assert.equal(data.outbox.length,0)
      assert.deepEqual(ordered(data.rows),ordered(server.rows()))
    }
  } catch(error) {console.error('upgrade seed',seed,trace.join(' '));throw error}
  finally {for(const d of devices) await d.core?.close();server.close?.()}
}
test('interleaved upgrades preserve legacy offline actions',async()=>{
  const seeds=legacy?Array.from({length:Number(process.env.UPGRADE_COUNT??10)},(_,i)=>first+i):Object.keys(captured).map(Number)
  if(process.env.CAPTURE_QUEUES) seeds.push(644,712,805,904)
  for(const seed of seeds) await upgradeScenario(seed)
  if(process.env.CAPTURE_QUEUES) writeFileSync(captureFile,gzipSync(JSON.stringify(captured)))
})
