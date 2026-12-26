import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import { createCore, indexedDBPort, loadEntry } from '../build/dist/core.mjs'
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

import { now, zone, answers, onboard as onboardWeekly, onboardAutomatic as onboard, entry } from './training.mjs'
import { snapshot } from './snapshot.mjs'
const connect = (port, transport, deviceNumber = 42) => createCore({ port, transport, autoSync: false, now, zone, deviceNumber })
const sync = c => c.dispatch({ type: 'sync' })
const file = n => readFileSync('../../core/data/src/test/resources/fixtures/' + n + '.bsbak')
const inspect = (c, file, password = 'synthetic-fixture') => c.dispatch({ type: 'inspect', file, password })
const restore = c => c.dispatch({ type: 'restore', confirmed: true, exportedRevision: c.getState().restoreRevision })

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

async function setup(c) {
  await onboard(c)
  assert.equal((await c.dispatch({ type:'start', variant:'SHORT', picks:null, confirmedSameDay:false })).type,'Started')
}

test('fresh offline, 401, 409, paged pull, lost push response and retry', async () => {
  const { transport, log } = server()
  const port = await indexedDBPort('replay')
  let mode = 'offline'
  const c = await connect(port, async req => {
    if (mode === 'offline') throw new Error()
    if (typeof mode === 'number') return { status: mode }
    const response = await transport(req)
    if (mode === 'lost' && req.transactions.length) throw new Error()
    return response
  })
  await sync(c)
  assert.equal(c.getState().sync.ready, false)
  assert.equal((await c.dispatch({type:'updateHealth',answers})).cause, 'INITIAL_SYNC_REQUIRED')
  mode = 'ok'
  await onboardWeekly(c)
  assert.equal((await c.dispatch(begin(null))).type,'Started')
  const original = await port.load()
  for (const [code, status] of [[401, 'LOGIN_EXPIRED'], [409, 'SCHEMA_CONFLICT'], ['lost', 'OFFLINE']]) {
    mode = code
    await sync(c)
    assert.equal(c.getState().sync.status, status)
    assert.deepEqual((await port.load()).outbox, original.outbox)
  }
  assert.equal((await c.dispatch(entry(c))).type, 'Saved')
  mode = 'ok'
  assert.equal((await sync(c)).type,'Ok')
  assert.equal(c.getState().sync.pending, 0)
  assert.equal(log.filter(x => x.table === 'SetLog').length,1)
  assert.equal(log.filter(x => x.table === 'ProfileRow').length,4)
  assert.ok(log.filter(x => x.table === 'ProfileRow').every(x => x.row.schedule === null))
  await c.close()
})

test('IDB abort, restart after every action, duplicate taps and monotone ids', async () => {
  const { transport } = server()
  let reject = false, commits = 0
  async function open() {
    const port = await indexedDBPort('restart')
    return connect({ ...port, async commit(batch) {
      commits++
      if (reject) {
        // Real DataCloneError after row puts, before outbox insert.
        await port.commit({ ...batch, append: { ...batch.append, invalid() {} } })
      } else await port.commit(batch)
    } }, transport)
  }
  let c = await open()
  await setup(c)
  const start = Date.parse(now()) * 1000 + 42
  assert.equal(c.getState().active.id, start)
  let observed
  const unsub = c.subscribe(state => { observed = state.active })
  const before = observed
  reject = true
  assert.equal((await c.dispatch(entry(c))).cause, 'SAVE_FAILED')
  assert.deepEqual(observed, before)
  unsub()
  reject = false
  async function reopen() {
    const snapshot = c.getState()
    await c.close()
    c = await open()
    assert.deepEqual(c.getState().active, snapshot.active)
    assert.deepEqual(c.getState().history, snapshot.history)
    assert.equal(c.getState().sync.pending, snapshot.sync.pending)
  }
  await reopen()
  const command = entry(c)
  const count = commits
  assert.deepEqual((await Promise.all([c.dispatch(command), c.dispatch(command)])).map(r => r.type), ['Saved','AlreadyLogged'])
  assert.equal(commits, count + 1)
  assert.equal(c.getState().active.records[0].id, start + 1)
  await reopen()
  const at = c.getState().active.undoPosition
  assert.equal((await c.dispatch({type:'undo', at})).type, 'Saved')
  await reopen()
  while (c.getState().active.position) {
    assert.equal((await c.dispatch(entry(c))).type,'Saved')
    await reopen()
    assert.equal((await c.dispatch({type:'skip'})).type,'Ok')
    await reopen()
  }
  assert.ok(c.getState().active.records[0].id > start + 1)
  assert.equal((await c.dispatch({ type:'finish' })).summary.status,'COMPLETED')
  await reopen()
  await c.close()
})

test('foreign active device blocks writes, takeover preserves offline sets', async () => {
  const { transport } = server()
  const a = await connect(await indexedDBPort('device-a'),transport)
  const b = await connect(await indexedDBPort('device-b'),transport,72)
  await setup(a)
  await sync(a)
  await sync(b)
  assert.ok(b.getState().sync.otherDeviceActive)
  assert.equal((await b.dispatch(entry(b))).cause, 'OTHER_DEVICE_ACTIVE')
  assert.equal((await b.dispatch({type:'takeOver'})).type, 'Ok')
  await sync(b)
  assert.equal((await b.dispatch(entry(b))).type,'Saved')
  await sync(b)
  assert.equal((await a.dispatch(entry(a))).type,'Saved')
  await sync(a)
  assert.ok(a.getState().sync.otherDeviceActive)
  await sync(b)
  assert.equal(b.getState().sync.otherDeviceActive,false)
  assert.equal(new Set(b.getState().active.records.map(r=>r.id)).size,2)
  await a.close()
  await b.close()
})

test('import schemas 1–7, skip photos, wrong password and damaged archive preserve rows', async () => {
  const port = await indexedDBPort('import')
  const c = await connect(port,server().transport)
  await setup(c); await sync(c)
  const original = await port.load()
  for (const name of ['v1','v2','v3','v4','v4-photo','v5','v6','v7','shipped-v01','shipped-v02']) {
    const result = await inspect(c,file(name))
    assert.equal(result.type,'Valid',name)
    assert.equal(result.info.photoCount,['shipped-v02','v4-photo'].includes(name) ? 1 : 0)
    assert.equal((await c.dispatch({type:'restore',confirmed:true})).cause,'EXPORT_OUTDATED')
  }
  const f = file('shipped-v02')
  assert.equal((await inspect(c,f,'wrong')).cause,'WRONG_PASSWORD')
  assert.equal((await inspect(c,f.subarray(0,-1))).cause,'CORRUPT')
  const changed = f.slice()
  changed[100] ^= 1
  assert.equal((await inspect(c,changed)).cause,'CORRUPT')
  assert.equal((await restore(c)).cause,'PREVIEW_REQUIRED')
  assert.deepEqual(await port.load(), original)
  assert.equal((await inspect(c,file('shipped-v02'))).type, 'Valid')
  assert.equal((await restore(c)).type, 'Restored')
  const saved = await port.load()
  assert.ok(saved.rows.some(r=>r.table==='Workout'))
  assert.ok(!JSON.stringify(saved).includes('"table":"Photo'))
  await c.close()
})

test('fresh encrypted Android export resumes an imported 0.3 cluster', async () => {
  const port = await indexedDBPort('cluster')
  const c = await connect(port,server().transport)
  await sync(c)
  const f = readFileSync('../../core/data/build/parity/testDebugUnitTest/cluster.bsbak')
  assert.ok(f.length > 65536)
  const before = await port.load()
  const bad = readFileSync('../../core/data/build/parity/testDebugUnitTest/invalid-nested.bsbak')
  assert.equal((await inspect(c,bad)).cause,'CORRUPT')
  assert.deepEqual(await port.load(),before)
  assert.equal((await inspect(c,f)).type,'Valid')
  assert.equal((await restore(c)).type,'Restored')
  const saved = await port.load()
  assert.equal(c.getState().newEquipment.length, 17)
  assert.ok(saved.rows.filter(r => r.table === 'EquipmentRow').every(r =>
    !c.getState().newEquipment.some(e => e.type === JSON.parse(r.row.item).type)))
  assert.equal(saved.rows.filter(r => r.table === 'MealEntry').length,120)
  assert.equal(saved.rows.filter(r => r.table === 'ReminderSent').length,0)
  assert.deepEqual(c.getState().active.pendingClusterReps,[2,2])
  assert.equal((await c.dispatch({...entry(c),type:'finishCluster',loadGrams:30000,reps:1})).type,'Saved')
  assert.deepEqual(c.getState().active.records.at(-1).reps,[2,2,1])
  await c.close()
})

test('interrupt each IDB request boundary in a set commit and reopen from durable rows only', async () => {
  const { transport } = server()
  const port = await indexedDBPort('boundaries')
  let c = await connect(port, transport)
  await setup(c)
  const before = await port.load()
  const command = entry(c)
  let interrupted = 0
  for (let stop = 1; stop < 10; stop++) {
    const { put, add } = IDBObjectStore.prototype
    let writes = 0
    function intercept(fn) {
      return function (...args) {
        const req = fn.apply(this, args)
        if (++writes === stop) req.onsuccess = () => req.transaction.abort()
        return req
      }
    }
    let result
    try {
      IDBObjectStore.prototype.put = intercept(put)
      IDBObjectStore.prototype.add = intercept(add)
      result = await c.dispatch(command)
    } finally {
      Object.assign(IDBObjectStore.prototype, { put, add })
    }
    await c.close()
    const recovered = await indexedDBPort('boundaries')
    c = await connect(recovered, transport)
    if (stop > writes) {
      assert.equal(result.type,'Saved')
      assert.equal(c.getState().active.records.length,1)
      assert.equal(c.getState().sync.pending,before.outbox.length + 1)
      break
    }
    interrupted++
    assert.equal(result.cause,'SAVE_FAILED')
    assert.deepEqual(await recovered.load(),before)
    assert.deepEqual(c.getState().active.position,command.at)
  }
  assert.equal(interrupted,5) // cursor, set, receipt, outbox, metadata
  await c.close()
})

test('in-flight pull never blocks logging or loses new writes', async () => {
  const { transport } = server()
  let resume
  const gate = new Promise(resolve => { resume = resolve })
  let pause = false
  const c = await connect(await indexedDBPort('inflight'),async request => {
    if (pause) await gate
    return transport(request)
  })
  await setup(c)
  pause = true
  const pulling = sync(c)
  assert.equal((await c.dispatch(entry(c))).type,'Saved')
  resume()
  assert.equal((await pulling).type,'Ok')
  assert.equal(c.getState().sync.pending,0)
  assert.equal(c.getState().active.records.length,1)
  await c.close()
})

test('concurrent offline starts preserve the displaced workout as history', async () => {
  const { transport } = server()
  const a = await connect(await indexedDBPort('concurrent-a'), transport, 123)
  const b = await connect(await indexedDBPort('concurrent-b'), transport, 789)
  await setup(a)
  await setup(b)
  await a.dispatch(entry(a))
  await b.dispatch(entry(b))
  const id = a.getState().active.id
  await sync(b)
  assert.equal((await sync(a)).type, 'Ok')
  assert.ok(a.getState().sync.otherDeviceActive)
  assert.equal((await sync(b)).type, 'Ok')
  assert.equal(b.getState().history.find(s => s.id === id).records.length, 1)
  assert.ok(b.getState().history.find(s => s.id === id).extras.every(e => e.state !== "OPEN"))
  assert.equal(b.getState().active.records.length, 1)
  await a.close()
  await b.close()
})

test('browser catalog returns the bundled media records and locally verified files', async () => {
  const c = await connect(await indexedDBPort('media'), server().transport)
  const { catalog } = c.getState()
  const base = '../../core/data/src/main/assets/'
  const manifest = JSON.parse(readFileSync(base + 'media/manifest.json'))
  assert.equal(Object.values(catalog).filter(x => x.media.type === 'Animated').length, manifest.filter(r => r.posterFile).length)
  for (const record of manifest) {
    const { exercise, media } = catalog[record.exerciseId]
    assert.equal(exercise.id, record.exerciseId)
    if (!record.posterFile) { assert.equal(media.type, "Placeholder"); continue }
    assert.equal(media.posterPath, "media/" + record.posterFile)
    const poster = await crypto.subtle.digest("SHA-256", readFileSync(base + media.posterPath))
    assert.equal(Buffer.from(poster).toString("hex"), record.posterSha256)
    assert.equal(media.path, 'media/' + record.file)
    assert.equal(media.sourceNote, record.licenseNote)
    assert.equal(media.releaseReady, record.releaseReady)
    const hash = await crypto.subtle.digest('SHA-256',readFileSync(base + media.path))
    assert.equal(Buffer.from(hash).toString('hex'),record.sha256)
  }
  await c.close()
})

test('a single oversized change is rejected visibly without publishing or poisoning the outbox',async () => {
  const port = await indexedDBPort('oversize')
  const c = await connect(port,server().transport)
  await sync(c)
  const result = await c.dispatch({type:'setMovementLimits',tags:[],fromSpecialist:false,noteFa:'ن'.repeat(2 ** 21)})
  assert.equal(result.cause,'TOO_LARGE')
  assert.equal(c.getState().screening.limits.length,0)
  assert.equal((await port.load()).outbox.length,0)
  await c.close()
})

test('401 survives restart, replaces stale rows and overlays only unsent edits',async () => {
  const old = server(), fresh = server()
  let expired = false
  const open = async transport => connect(await indexedDBPort('new-login'),transport)
  const a = await open(req => expired ? {status:401} : old.transport(req))
  await setup(a)
  await sync(a)
  await a.dispatch({type:'setMovementLimits',tags:['OVERHEAD'],fromSpecialist:false,noteFa:null})
  expired = true
  await sync(a)
  await a.close()
  let first
  const b = await open(req => { first ??= req; return fresh.transport(req) })
  assert.equal((await sync(b)).type,'Ok')
  assert.equal(first.cursor,0)
  assert.equal(b.getState().active,null)
  assert.equal(b.getState().onboarding.currentStep,'DISCLAIMER')
  assert.deepEqual(b.getState().screening.limits[0].tags,['OVERHEAD'])
  assert.deepEqual(fresh.log.map(c => c.table),['LimitRow'])
  await b.close()
})

test('restore before a workout retains the parent of unsent sets without re-uploading old sets', async () => {
  let backend = server()
  const port = await indexedDBPort('lost-parent')
  const c = await connect(port, req => backend.transport(req))
  await setup(c)
  assert.equal((await c.dispatch(entry(c))).type,'Saved')
  await c.dispatch({type:'skip'})
  await sync(c)
  const oldSet = c.getState().active.records[0].id
  assert.equal((await c.dispatch(entry(c))).type,'Saved')
  backend = server()
  assert.equal((await c.dispatch({type:'loginSync'})).type,'Ok')
  const saved = await port.load()
  assert.equal(saved.outbox.length,0)
  assert.equal(backend.log.filter(x => x.table === 'Workout').length,1)
  assert.equal(backend.log.filter(x => x.table === 'SetLog').length,1)
  assert.ok(!saved.rows.some(c => c.table === 'SetLog' && c.row.id === oldSet))
  assert.equal(saved.rows.length,backend.log.length)
  await c.close()
})

test('late sets from the old owner cannot block the new position or be erased by undo', async () => {
  const {transport} = server()
  const a = await connect(await indexedDBPort('receipt-a'),transport)
  const b = await connect(await indexedDBPort('receipt-b'),transport,92)
  await setup(a)
  await sync(a)
  await sync(b)
  await b.dispatch({type:'takeOver'})
  await sync(b)
  assert.equal((await a.dispatch(entry(a))).type,'Saved')
  await sync(a)
  await sync(b)
  assert.equal((await b.dispatch({...entry(b), reps:11})).type,'Saved')
  assert.equal((await b.dispatch({type:'undo',at:b.getState().active.undoPosition})).type,'Saved')
  await sync(b)
  await sync(a)
  assert.deepEqual(a.getState().active.records.map(x=>x.reps),[[8]])
  await a.close()
  await b.close()
})

test('a clock behind the last synced id cannot overwrite an offline set at takeover', async () => {
  const {transport} = server()
  const a = await connect(await indexedDBPort('clock-a'),transport)
  const b = await createCore({port:indexedDBPort('clock-b'), transport, autoSync:false,
    deviceNumber:77, zone, now:()=>'2026-03-20T14:30:01.123Z'})
  await setup(a)
  await sync(a)
  await sync(b)
  await b.dispatch({type:'takeOver'})
  await sync(b)
  assert.equal((await b.dispatch({...entry(b), reps:11})).type,'Saved')
  await sync(b)
  assert.equal((await a.dispatch(entry(a))).type,'Saved')
  await sync(a)
  await sync(b)
  assert.deepEqual(b.getState().active.records.map(x=>x.reps[0]).sort((x,y)=>x-y),[8,11])
  await a.close()
  await b.close()
})

test('offline starts with identical clocks and device numbers keep both sessions and their sets', async () => {
  const {transport} = server()
  const a = await connect(await indexedDBPort('same-a'),transport)
  const b = await connect(await indexedDBPort('same-b'),transport)
  await setup(a)
  await setup(b)
  await a.dispatch(entry(a))
  await b.dispatch({...entry(b),reps:11})
  await sync(b)
  assert.equal((await sync(a)).type,'Ok')
  assert.equal((await sync(b)).type,'Ok')
  assert.deepEqual(b.getState().active.records.map(x=>x.reps),[[11]])
  assert.deepEqual(b.getState().history.map(x=>x.records.map(y=>y.reps)),[[[8]]])
  await a.close()
  await b.close()
})

test('offline finish losing to a takeover does not leave an active session in history', async () => {
  const {transport} = server()
  const a = await connect(await indexedDBPort('ended-a'),transport)
  const b = await connect(await indexedDBPort('ended-b'),transport,92)
  await setup(a)
  await sync(a)
  await sync(b)
  await b.dispatch({type:'takeOver'})
  await sync(b)
  await a.dispatch({type:'finish'})
  await sync(a)
  assert.ok(a.getState().active)
  assert.deepEqual(a.getState().history,[])
  await a.close()
  await b.close()
})

for (const first of ['clearance','answers']) test('concurrent '+first+' cannot clear a different red flag',async () => {
  const {transport} = server()
  const a = await connect(await indexedDBPort(first+'-a'),transport)
  const b = await connect(await indexedDBPort(first+'-b'),transport,67)
  await setup(a)
  await a.dispatch({type:'finish'})
  const prior = structuredClone(answers)
  prior.redFlags.EXERTIONAL_CHEST_PAIN = 'YES'
  await a.dispatch({type:'updateHealth',answers:prior})
  await sync(a)
  await sync(b)
  await a.dispatch({type:'confirmClearance',date:'2026-03-21'})
  assert.equal(a.getState().gate.type,'Open')
  prior.redFlags.ADVISED_AGAINST_EXERCISE = 'YES'
  await b.dispatch({type:'updateHealth',answers:prior})
  assert.equal(b.getState().gate.type,'Blocked')
  for (const c of first === 'clearance' ? [a,b,a] : [b,a,b]) assert.equal((await sync(c)).type,'Ok')
  for (const c of [a,b]) {
    assert.equal(c.getState().gate.type,'Blocked')
    assert.equal((await c.dispatch({type:'start',variant:'FULL',picks:null,confirmedSameDay:true})).type,'GateClosed')
    await c.close()
  }
})

test('idle sync in a second tab does not break the first tab and refresh reads durable edits',async () => {
  const {transport} = server()
  const a = await connect(await indexedDBPort('tabs'),transport)
  await setup(a)
  await sync(a)
  const b = await connect(await indexedDBPort('tabs'),transport)
  await sync(b)
  assert.equal((await a.dispatch(entry(a))).type,'Saved')
  await b.dispatch({type:'refresh'})
  assert.deepEqual(b.getState().active.records,a.getState().active.records)
  assert.equal((await sync(b)).type,'Ok')
  await a.dispatch({type:'refresh'})
  assert.equal(a.getState().sync.pending,0)
  assert.equal((await a.dispatch({type:'skip'})).type,'Ok')
  assert.equal((await a.dispatch(entry(a))).type,'Saved')
  await a.close()
  await b.close()
})

test('a reset_cursor response triggers a fresh pull without flushing pending work or retrying schema errors',async () => {
  let backend = server()
  const c = await connect(await indexedDBPort('reset-cursor'), req => req.cursor > backend.log.length
    ? {status:409,resetCursor:true} : backend.transport(req))
  await setup(c)
  await sync(c)
  await c.dispatch(entry(c))
  backend = server()
  assert.equal((await sync(c)).type,'Ok')
  assert.equal(backend.log.filter(c => c.table === 'SetLog').length,1)
  assert.equal(c.getState().sync.pending,0)
  await c.close()
})

test('a timezone change during a live tab affects the next local calendar decision', async () => {
  const {transport} = server()
  const prior = process.env.TZ
  try {
    process.env.TZ = 'Asia/Tehran'
    const c = await createCore({port:indexedDBPort('new-zone'),autoSync:false,now,transport})
    await setup(c)
    while (c.getState().active.position.isWarmup) {
      await c.dispatch(entry(c))
      await c.dispatch({ type: 'skip' })
    }
    await c.dispatch(entry(c))
    await c.dispatch({type:'finish'})
    assert.deepEqual(c.getState().day.trainedDays, ['2026-03-21'])
    process.env.TZ = 'America/Los_Angeles'
    await c.dispatch({type:'refresh'})
    assert.deepEqual(c.getState().day.trainedDays, ['2026-03-20'])
    assert.equal((await c.dispatch({type:'save',step:{type:'Schedule',days:['MONDAY'],time:'12:00',canReschedule:true}})).cause, 'INVALID_INPUT')
    await c.close()
  } finally {
    if (prior === undefined) delete process.env.TZ
    else process.env.TZ = prior
  }
})

test('a lost acknowledgement followed by a takeover edit must not replay the original set',async () => {
  const {transport} = server()
  let drop = false
  const a = await connect(await indexedDBPort('ack-a'), async req => {
    const result = await transport(req)
    if (drop && req.transactions.length) throw new Error('lost reply')
    return result
  })
  const b = await connect(await indexedDBPort('ack-b'),transport,99)
  await setup(a)
  while (a.getState().active.position.isWarmup) {
    await a.dispatch(entry(a))
    await a.dispatch({type:'skip'})
  }
  await sync(a)
  drop = true
  await a.dispatch(entry(a))
  assert.equal((await sync(a)).type,'Failed')
  drop = false
  await sync(b)
  await b.dispatch({type:'takeOver'})
  const setId = b.getState().active.records.at(-1).id
  assert.equal((await b.dispatch({type:'editSet',setId,loadGrams:12000,reps:[7],rating:'OK'})).type,'Saved')
  await sync(b)
  await sync(a)
  assert.deepEqual(a.getState().active.records,b.getState().active.records)
  await a.close()
  await b.close()
})

const planDay = (picks, variant = 'FULL') => ({ type: 'planDay', variant, picks })
const begin = (picks, confirmedSameDay = true) => ({ type: 'start', variant: 'FULL', picks, confirmedSameDay })
const pick = (muscle, ...exerciseIds) => ({ muscle, exerciseIds })
const limits = tags => ({ type: 'setMovementLimits', tags, fromSpecialist: false, noteFa: null })
const substitutes = { type: 'substitutes', sessionType: 'MUSCLE_DAY', slotOrder: 0, swaps: {} }

test('priorities are sparse, durable, synced and reset. Manual picks drive both preview and start', async t => {
  const { transport } = server()
  const port = await indexedDBPort('priority')
  const c = await connect(port, transport)
  t.after(() => c.close())
  assert.equal(c.getState().muscles.length, 21)
  assert.equal(c.getState().day, null)
  await onboard(c)
  const defaults = c.getState().muscles
  assert.equal(c.getState().day.preview.slots.length, 5)
  assert.ok(Number(c.getState().day.preview.durationMinutes.split('..')[1]) <= 70)
  assert.equal(c.getState().day.preview.type, 'MUSCLE_DAY')
  assert.equal(Object.keys(c.getState().catalog).length, 98)
  const level = level => c.dispatch({ type: 'setMuscleLevel', muscle: 'LATS', level })
  assert.equal((await level(5)).cause, 'INVALID_INPUT')
  assert.equal((await level(1)).type, 'Ok')
  const priorities = async () => (await port.load()).rows.filter(r => r.table === 'MusclePriority')
  assert.deepEqual(await priorities(), [{ table: 'MusclePriority', key: 'LATS', row: { muscle: 'LATS', level: 1 } }])
  await sync(c)
  const peer = await connect(await indexedDBPort('peer-priority'), transport, 73)
  t.after(() => peer.close())
  await sync(peer)
  assert.deepEqual(peer.getState().muscles, c.getState().muscles)
  await level(3)
  assert.deepEqual(await priorities(), [])
  await level(4)
  await c.dispatch({ type: 'resetMuscleLevels' })
  await sync(c)
  await sync(peer)
  assert.deepEqual(peer.getState().muscles, defaults)
  assert.deepEqual(await priorities(), [])
  await c.dispatch(planDay(null, 'SHORT'))
  assert.equal(c.getState().day.preview.slots.length, 3)
  const minutes = () => c.getState().day.preview.durationMinutes.split('..').map(Number)
  const short = minutes()
  assert.ok(short[0] > 0 && short[1] > short[0])
  const choices = defaults.slice(0, 10).map(s => pick(s.muscle, s.exerciseIds[0]))
  await c.dispatch(planDay(choices))
  assert.equal(c.getState().day.preview.slots.reduce((n, s) => n + s.plannedSets, 0), 30)
  const duration = minutes()
  assert.ok(duration[0] > short[0] && duration[1] > short[1])
  await c.dispatch({ type:'setExtras', kind:'STRETCH', on:false })
  assert.ok(minutes()[0] < duration[0])
  await c.dispatch({ type:'setExtras', kind:'STRETCH', on:true })
  assert.deepEqual(minutes(), duration)
  for (const invalid of [[...choices, pick('LOWER_BACK','back_extension_45')], [choices[0], choices[0]],
    [pick('LATS','lat_pulldown','lat_pulldown')], [pick('CHEST','lat_pulldown')],
    [pick('CHEST','pec_deck_fly','machine_chest_press')], [pick('LATS','one_arm_dumbbell_row','lat_pulldown','pull_up')]]) {
    assert.equal((await c.dispatch(planDay(invalid))).cause, 'INVALID_INPUT')
    assert.equal((await c.dispatch(begin(invalid))).type, 'NoAllowedExercises')
    assert.equal(c.getState().active, null)
  }
  const picks = [pick('TRAPS','dumbbell_shrug'), pick('CHEST','high_to_low_cable_fly','machine_chest_press')]
  await c.dispatch(planDay(picks))
  const { slots } = c.getState().day.preview
  assert.deepEqual(slots.map(s => s.exercise.id), ['machine_chest_press','high_to_low_cable_fly','dumbbell_shrug'])
  assert.equal((await c.dispatch(begin(picks))).type, 'Started')
  assert.deepEqual(c.getState().active.preview.slots, slots)
  await c.dispatch({ type: 'finish' })
  assert.equal((await c.dispatch(begin(null, false))).type, 'ConfirmSameDay')
})

test('stale picks fail at start under every single and pair of movement limits and every missing station', async t => {
  const c = await connect(await indexedDBPort('stale'), server().transport)
  t.after(() => c.close())
  await onboard(c)
  const catalog = Object.values(c.getState().catalog).map(x => x.exercise)
  const tags = [...new Set([...catalog.flatMap(e => e.tags), 'FLOOR_CONTACT'])]
  const check = async (banned, change) => {
    const forbidden = catalog.filter(banned)
    const stale = forbidden.find(e => !e.careful)
    const picks = stale && [pick(stale.muscle, stale.id)]
    if (picks) assert.equal((await c.dispatch(planDay(picks))).type, 'Ok')
    assert.equal((await c.dispatch(change)).type, 'Ok')
    const { day, muscles } = c.getState()
    const ids = new Set([...muscles.flatMap(m => m.exerciseIds), ...day.muscles.flatMap(m => m.picked),
      ...day.muscles.flatMap(m => m.suggestions.map(s => s.exerciseId)), ...day.preview.slots.map(s => s.exercise.id)])
    for (const ex of forbidden) assert.ok(!ids.has(ex.id))
    for (const ex of forbidden) {
      assert.equal((await c.dispatch(begin([pick(ex.muscle, ex.id)]))).type, 'NoAllowedExercises', ex.id)
      assert.equal(c.getState().active, null)
    }
  }
  await check(ex => ex.careful !== null, limits([]))
  for (const [i, tag] of tags.entries()) {
    for (const combination of [[tag], ...tags.slice(i + 1).map(other => [tag, other])]) {
      await check(ex => ex.tags.some(x => combination.includes(x)), limits(combination))
      await c.dispatch(limits([]))
    }
  }
  for (const item of c.getState().equipment) {
    await check(ex => ex.requiredEquipmentTypes.includes(item.type), { type: 'updateEquipment', item: { ...item, available: false } })
    await c.dispatch({ type: 'updateEquipment', item })
  }
  await check(ex => ex.loadType === 'BODYWEIGHT', { type: 'save', step: { type: 'TrainingStyle', bodyweight: false, clusters: false } })
  const pending = [pick('UPPER_CHEST', 'incline_dumbbell_press')]
  await c.dispatch(planDay(pending))
  await c.dispatch({ type: 'updateHealth', answers: { ...answers, currentPain: 'UNKNOWN' } })
  assert.equal(c.getState().day, null)
  assert.ok(c.getState().muscles.every(s => !s.exerciseIds.length && s.blocked))
  assert.equal((await c.dispatch(begin(pending))).type, 'GateClosed')
})

test('helper selection, live swaps, pain exclusions and stale pain picks all use current eligibility', async t => {
  const c = await connect(await indexedDBPort('swap-health'), server().transport)
  t.after(() => c.close())
  await onboard(c)
  await c.dispatch(limits(['SPINAL_FLEXION']))
  const helper = [pick('UPPER_ABS','pallof_press')]
  await c.dispatch(planDay(helper))
  assert.equal(c.getState().day.muscles.find(m => m.muscle === 'UPPER_ABS').suggestions[0].helper, true)
  assert.equal((await c.dispatch(begin(helper))).type, 'Started')
  await c.dispatch(limits([]))
  assert.ok((await c.dispatch(substitutes)).exercises.every(e => e.muscle === 'UPPER_ABS'))
  const swap = exerciseId => c.dispatch({ type: 'swap', at: c.getState().active.position, exerciseId })
  await c.dispatch(limits(['SPINAL_FLEXION']))
  assert.equal((await swap('standing_cable_crunch')).cause, 'SUBSTITUTE_UNAVAILABLE')
  await c.dispatch(limits([]))
  assert.equal((await swap('standing_cable_crunch')).type, 'Saved')
  const stale = [pick('UPPER_ABS','standing_cable_crunch')]
  for (const repeated of [false, true]) {
    const alternatives = await c.dispatch({ type: 'reportPain', at: c.getState().active.position, area: 'OTHER', noteFa: null })
    assert.ok(alternatives.exercises.length > 0)
    assert.ok(alternatives.exercises.every(e => e.id !== 'standing_cable_crunch'))
    assert.equal((await swap('standing_cable_crunch')).cause, 'SUBSTITUTE_UNAVAILABLE')
    await c.dispatch({ type: 'finish' })
    assert.equal((await c.dispatch(begin(stale))).type, 'NoAllowedExercises')
    const follow = c.getState().day.preview.painFollowUps.find(f => f.exerciseId === 'standing_cable_crunch')
    assert.equal(follow.kind, repeated ? 'DISCUSS_REPEATED_PAIN_WITH_CLINICIAN' : 'ASK_IF_STILL_IN_PAIN')
    await c.dispatch({ type: 'answerStillInPain', exerciseId: follow.exerciseId, yes: false })
    assert.equal((await c.dispatch(begin(stale))).type, repeated ? 'NoAllowedExercises' : 'Started')
  }
})

test('a new gym has the fixed EZ bars, both barbell stations and filtered elliptical warm-ups', async t => {
  const c = await connect(await indexedDBPort('machines'), server().transport)
  t.after(() => c.close())
  assert.deepEqual(c.getState().newEquipment, [])
  assert.equal(c.getState().equipment.length, 42)
  await onboard(c)
  const gear = type => c.getState().equipment.find(e => e.type === type)
  const step = (type, fromGrams, up = true) => c.dispatch({ type: 'loadStep', equipmentId: gear(type).id, fromGrams, up })
  const ez = gear('ez_bar')
  assert.deepEqual([ez.minGrams, ez.stepGrams, ez.maxGrams, ez.barWeightGrams], [10000, 5000, 30000, null])
  for (const g of [10000, 15000, 20000, 25000]) assert.equal((await step('ez_bar', g)).grams, g + 5000)
  assert.equal((await step('ez_bar', 30000)).grams, null)
  for (const [muscle, id] of [['UPPER_CHEST','incline_barbell_press'], ['FRONT_DELT','seated_barbell_shoulder_press']]) {
    const { exercise } = c.getState().catalog[id]
    assert.equal(exercise.careful, 'BAR_OVER_BODY')
    assert.equal((await c.dispatch(planDay([pick(muscle, id)]))).cause, 'INVALID_INPUT')
    assert.equal(exercise.loadType, 'TOTAL')
    assert.equal(exercise.equipmentType, gear('barbell').type)
    assert.equal((await step('barbell', 0)).grams, gear('barbell').barWeightGrams)
  }
  const elliptical = () => c.getState().day.preview.warmup.activities.includes('ELLIPTICAL')
  assert.ok(elliptical())
  await c.dispatch(limits(['DEEP_KNEE']))
  assert.ok(!elliptical())
  await c.dispatch(limits([]))
  assert.ok(elliptical())
  await c.dispatch({ type: 'updateEquipment', item: { ...gear('elliptical'), available: false } })
  assert.ok(!elliptical())
  const assistance = gear('assisted_pullup_machine')
  const input = g => loadEntry('BODYWEIGHT', 1, 'PER_HAND', g, true, assistance)
  assert.equal(input(-20001).nearest, -25000)
  assert.equal(input(-1).nearest, -5000)
  assert.equal(input(-20000).stored, -20000)
  assert.ok(input(1).high)
  assert.ok(input(assistance.minGrams - 1).high)
  assert.equal((await step(assistance.type, -20000, false)).grams, -25000)
  assert.equal((await step(assistance.type, -20000)).grams, -15000)
  assert.equal((await step(assistance.type, 0)).grams, null)
})

test('signed goals and assisted sets survive encrypted Room export, browser import and sync', async t => {
  const backend = server()
  const port = await indexedDBPort('negative')
  const c = await connect(port, backend.transport)
  t.after(() => c.close())
  await sync(c)
  const file = readFileSync('../../core/data/build/parity/testDebugUnitTest/assisted.bsbak')
  assert.equal((await inspect(c, file)).type, 'Valid')
  assert.equal((await restore(c)).type, 'Restored')
  async function verify(core, storage) {
    const { history, newEquipment } = core.getState()
    assert.equal(newEquipment.length, 16)
    assert.ok(newEquipment.every(e => e.type !== 'assisted_pullup_machine'))
    const work = history.flatMap(s => s.records).filter(r => r.exerciseId === 'assisted_pull_up')
    assert.deepEqual(work.map(r => r.loadGrams), [-20000, -20000, -20000])
    const goal = (await storage.load()).rows.find(r => r.table === 'GoalRow').row.goal
    assert.deepEqual(JSON.parse(goal).keyLifts.assisted_pull_up, { start: -30000, target: -10000 })
  }
  await verify(c, port)
  assert.equal((await sync(c)).type, 'Ok')
  const other = await indexedDBPort('negative-copy')
  const peer = await connect(other, backend.transport, 97)
  t.after(() => peer.close())
  assert.equal((await sync(peer)).type, 'Ok')
  await verify(peer, other)
  const { equipment, newEquipment } = peer.getState()
  const existing = [{ ...equipment.find(e => e.type === 'barbell'), barWeightGrams: 15000 }]
  const items = newEquipment.map(e => e.type === 'biceps_machine' ? { ...e, stepGrams: 2500 } : e)
  const submit = { type: 'confirmNewEquipment', items, existing, dumbbellMode: 'BOTH_HANDS' }
  assert.equal((await peer.dispatch(submit)).cause, 'OTHER_DEVICE_ACTIVE')
  assert.equal((await peer.dispatch({ type: 'takeOver' })).type, 'Ok')
  const snapshot = await other.load()
  const invalid = items.map(e => e.type === 'ez_bar' ? { ...e, stepGrams: 2500 } : e)
  assert.equal((await peer.dispatch({ ...submit, items: invalid })).cause, 'INVALID_INPUT')
  assert.deepEqual(await other.load(), snapshot)
  assert.equal((await peer.dispatch(submit)).type, 'Ok')
  assert.equal((await other.load()).outbox.length, snapshot.outbox.length + 1)
  assert.equal(peer.getState().onboarding.gym.dumbbellMode, 'BOTH_HANDS')
  const gear = type => peer.getState().equipment.find(e => e.type === type)
  assert.equal(gear('barbell').barWeightGrams, 15000)
  assert.equal(gear('biceps_machine').stepGrams, 2500)
  assert.equal(gear('assisted_pullup_machine').minGrams, -120000)
  assert.deepEqual(peer.getState().newEquipment, [])
})

test('open extras survive restart, recheck safety, and stay outside every strength measure', async t => {
  const name = 'extra-isolation'
  const { transport } = server()
  let day = 0
  const clock = () => new Date(Date.parse(now()) + day * 86400000).toISOString()
  let port, c
  async function reopen() {
    if (c) await c.close()
    port = await indexedDBPort(name)
    c = await createCore({ port, transport, now: clock, zone, autoSync: false, deviceNumber: 81 })
  }
  await reopen()
  t.after(() => c.close())
  await onboard(c)
  assert.equal(c.getState().moves.length, 36)
  const id = 'machine_chest_press'
  const picks = [pick('CHEST', id)]
  const kind = (blocks, type) => blocks.find(e => e.kind === type)
  const active = () => c.getState().active
  const speed = () => kind(active().extras, 'SPEED')
  const plan = () => c.getState().day
  const profile = () => c.getState().muscles.find(m => m.muscle === 'CHEST')
  const log = async () => {
    assert.equal((await c.dispatch({...entry(c), loadGrams: 35000, reps: 10})).type, 'Saved')
    await c.dispatch({ type: 'skip' })
  }
  for (day = 0; day < 4; day += 2) {
    assert.equal((await c.dispatch(begin(picks))).type, 'Started')
    assert.equal(speed(), undefined)
    while (active().position) await log()
    assert.equal((await c.dispatch({ type:'finish' })).summary.status,'COMPLETED')
  }
  await c.dispatch(planDay(picks))
  assert.equal(kind(plan().extras, 'SPEED').loadGrams, 15000)
  await c.dispatch(limits(['HIGH_BRACING']))
  assert.equal((await c.dispatch(begin(picks))).type, 'Started')
  assert.equal(speed(), undefined)
  await c.dispatch({type:'finish'})
  await c.dispatch(limits([]))
  await c.dispatch(begin([pick('UPPER_CHEST','incline_dumbbell_press'),...picks]))
  assert.equal(active().currentSlot.exercise.id,'incline_dumbbell_press')
  await c.dispatch({type:'skipSlot',at:active().position})
  assert.equal(active().currentSlot.exercise.id,id)
  assert.equal(speed(),undefined)
  assert.equal((await c.dispatch(finishBlock(active().id+'-1'))).cause,'INVALID_INPUT')
  await c.dispatch({type:'finish'})
  await c.dispatch(begin(picks))
  await warm(c)
  const swappedSpeed = speed().id
  const swap = exerciseId => c.dispatch({type:'swap',at:active().position,exerciseId})
  const replacement = (await c.dispatch(substitutes)).exercises[0].id
  assert.equal((await swap(replacement)).type,'Saved')
  assert.equal((await c.dispatch(finishBlock(swappedSpeed))).cause,'INVALID_INPUT')
  assert.equal((await swap(id)).type,'Saved')
  assert.equal((await c.dispatch(finishBlock(swappedSpeed))).cause,'INVALID_INPUT')
  await c.dispatch({type:'finish'})
  await c.dispatch(begin(picks))
  const staleSpeed = active().id + '-1'
  await c.dispatch({type:"skipSlot",at:active().position})
  assert.equal((await c.dispatch(finishBlock(staleSpeed))).cause,'INVALID_INPUT')
  assert.equal(speed(),undefined)
  await c.dispatch({type:"finish"})
  await c.dispatch(begin(picks))
  await c.dispatch(planDay(picks))
  assert.deepEqual(plan().extras.map(b => b.kind), ['BALANCE','SPEED','STRETCH'])
  while (active().position.isWarmup) await log()
  const before = active().extras
  assert.deepEqual(before.map(b => b.kind), ['BALANCE','SPEED'])
  await reopen()
  assert.deepEqual(active().extras, before)
  const block = speed()
  const finish = { type: 'finishExtra', id: block.id, easy: false }
  await c.dispatch(limits(['HIGH_BRACING','SHOULDER_EXTENSION']))
  await reopen()
  assert.deepEqual(active().extras.map(b => b.kind), ['BALANCE'])
  assert.equal((await c.dispatch(finish)).cause, 'INVALID_INPUT')
  await c.dispatch(limits([]))
  await c.dispatch({type:'updateHealth', answers:{...answers, currentPain:'UNKNOWN'}})
  await reopen()
  assert.deepEqual(active().extras, [])
  await c.dispatch({type:'updateHealth', answers})
  await c.dispatch({ type:'setExtras', kind:'STRETCH', on:false })
  await reopen()
  assert.equal(c.getState().extrasEnabled.STRETCH, false)
  assert.ok(!kind(active().extras,'STRETCH'))
  while (active().position.isWarmup) await log()
  const load = active().target
  const records = active().records
  const prior = profile()
  const priorRows = (await port.load()).rows.filter(r => r.table !== 'ExtraRow')
  assert.equal((await c.dispatch(finish)).type, 'Ok')
  assert.equal((await c.dispatch(finish)).cause, 'INVALID_INPUT')
  await reopen()
  assert.equal(speed().state, 'DONE')
  assert.deepEqual(active().target, load)
  assert.deepEqual(active().records, records)
  assert.equal(active().doneWorkSets, 0)
  assert.deepEqual((await port.load()).rows.filter(r => r.table !== 'ExtraRow'), priorRows)
  const summary = (await c.dispatch({type:'finish'})).summary
  assert.equal(summary.doneWorkSets, 0)
  assert.equal(summary.workReps, 0)
  assert.deepEqual(summary.records, records)
  assert.deepEqual(profile(), prior) // Includes volume, parts, recovery and dates.
  assert.equal(plan().daysSinceSession, 2)
  await c.dispatch(planDay(picks))
  assert.equal(plan().muscles[0].suggestions.find(e => e.exerciseId === id).lastLoadGrams, 35000)
  await c.dispatch(begin(picks))
  assert.equal(speed(), undefined)
  while (active().position.isWarmup) await log()
  assert.deepEqual(active().target, load)
  const balance = kind(active().extras, 'BALANCE')
  assert.equal((await c.dispatch({type:'skipExtra',id:balance.id})).type,'Ok')
  assert.equal(kind(active().extras, 'BALANCE').state, 'SKIPPED')
})

test('daily home round is independent, resumable and synchronized, with fresh gate checks', async t => {
  const { transport } = server()
  const open = async () => connect(await indexedDBPort('daily-home'), transport)
  let c = await open()
  t.after(() => c.close())
  assert.equal(c.getState().home, null)
  await onboard(c)
  const { home, muscles, day } = c.getState()
  assert.equal(home.minutes, 12)
  assert.equal(home.moves.length, 6)
  assert.ok(home.moves.every(x => x.kind === 'HOME' && !x.loadGrams))
  const [first, second, third] = home.moves
  const answer = { type:'finishExtra', id:first.id, easy:true }
  assert.equal((await c.dispatch(answer)).type, 'Ok')
  assert.equal((await c.dispatch(answer)).cause, 'INVALID_INPUT')
  assert.equal((await c.dispatch({ type:'skipExtra', id:second.id })).type, 'Ok')
  await c.close()
  c = await open()
  assert.deepEqual(c.getState().home.moves.slice(0,3).map(x => x.state), ['DONE','SKIPPED','OPEN'])
  assert.equal(c.getState().home.daysSince, 0)
  assert.deepEqual(c.getState().day, day)
  assert.deepEqual(c.getState().muscles, muscles)
  assert.deepEqual(c.getState().history, [])
  assert.equal(c.getState().active, null)
  await c.dispatch({ type:'setExtras', kind:'HOME', on:false })
  assert.equal(c.getState().home, null)
  await c.dispatch({ type:'setExtras', kind:'HOME', on:true })
  await c.dispatch({ type:'updateHealth', answers:{...answers, currentPain:'UNKNOWN'} })
  assert.equal(c.getState().home, null)
  assert.equal((await c.dispatch({...answer, id:third.id})).cause,'INVALID_INPUT')
  await c.dispatch({ type:'updateHealth', answers })
  await c.dispatch(limits(['HIGH_BRACING']))
  assert.equal((await c.dispatch({...answer, id:third.id})).cause,'INVALID_INPUT')
  await sync(c)
  const peer = await connect(await indexedDBPort('home-peer'), transport, 85)
  t.after(() => peer.close())
  await sync(peer)
  assert.deepEqual(peer.getState().home, c.getState().home)
  assert.deepEqual(peer.getState().homeHistory, c.getState().homeHistory)
  assert.equal(peer.getState().homeHistory[0].moves.length, 2)
})

test('type switches reach start, real rests protect neighbours and never grow', async t => {
  const { transport } = server()
  const open = async () => connect(await indexedDBPort('posture'), transport)
  let c = await open()
  t.after(() => c.close())
  await onboard(c)
  const active = () => c.getState().active
  const plan = () => c.getState().day
  for (const focus of ['PUSH','KNEE_AND_BACK','PULL','SHOULDERS_ARMS']) {
    assert.equal((await c.dispatch({...planDay(null), focus})).type,'Ok')
    assert.equal(plan().focus, focus)
    assert.ok(plan().muscles.every(m => m.why))
  }
  const preview = plan().preview
  assert.equal((await c.dispatch(begin(null))).type,'Started')
  assert.deepEqual(active().preview, preview)
  let done = 0
  while (active().position) {
    const { at } = entry(c)
    assert.equal((await c.dispatch(entry(c))).type,'Saved')
    if (at.isWarmup || at.slotOrder < 2) assert.equal(active().restMove, null)
    const move = active().restMove
    if (move) {
      assert.equal(move.kind, 'POSTURE')
      const timer = active().timer
      if (!done) {
        await c.close()
        c = await open()
        assert.deepEqual(active().restMove, move)
        await c.dispatch({type:'setExtras',kind:'POSTURE',on:false})
        assert.equal(active().restMove, null)
        await c.dispatch({type:'setExtras',kind:'POSTURE',on:true})
      }
      const command = { type:'finishExtra',id:move.id,easy:false }
      assert.equal((await c.dispatch(command)).type,'Ok')
      assert.equal((await c.dispatch(command)).cause,'INVALID_INPUT')
      assert.equal(active().restMove, null)
      assert.deepEqual(active().timer, timer)
      done++
    }
    await c.dispatch({type:'skip'})
    assert.equal(active().restMove, null)
  }
  assert.ok(done >= 2 && done <= 6)
  const summary = (await c.dispatch({type:'finish'})).summary
  assert.equal(summary.extras.filter(x => x.kind === 'POSTURE').length, done)
  const back = [pick('LOWER_BACK','back_extension_45')]
  assert.equal((await c.dispatch(begin(back))).type,'Started')
  assert.equal(active().target.loadGrams, 0)
  assert.equal((await c.dispatch(entry(c))).cause, 'INVALID_LOAD')
  assert.equal((await c.dispatch({...entry(c),loadGrams:0})).type, 'Saved')
})

const finishBlock = id => ({type:'finishExtra',id,easy:false})
const press = [pick('CHEST','machine_chest_press')]
const painAt = (c,area='SHOULDER') => ({type:'reportPain',at:c.getState().active.position, area, noteFa:null})
async function warm(c) {
  while (c.getState().active.position?.isWarmup) {
    assert.equal((await c.dispatch(entry(c))).type,'Saved')
    await c.dispatch({type:'skip'})
  }
}
async function devices(t, name, count=2) {
  const {transport} = server()
  const clients = []
  for (let i=0;i<count;i++) {
    const port=await indexedDBPort(name+i)
    const c=await connect(port,transport,42+i)
    t.after(()=>c.close())
    clients.push(c)
  }
  await onboard(clients[0])
  return clients
}
async function takeover(a,b) {
  await sync(a); await sync(b)
  assert.equal((await b.dispatch({type:'takeOver'})).type,'Ok')
  await sync(b)
}

test('joined rejected finish cannot skip remote extras',async t=>{
  const [a,b]=await devices(t,'auto-skips')
  await a.dispatch(begin(press)); await warm(a)
  await takeover(a,b)
  const id=b.getState().active.extras.find(x=>x.kind==='BALANCE').id
  await b.dispatch(finishBlock(id)); await sync(b)
  await a.dispatch({type:'finish'}); await sync(a); await sync(b)
  assert.equal(b.getState().active.extras.find(x=>x.id===id).state,'DONE')
  assert.deepEqual(a.getState().active,b.getState().active)
  while(b.getState().active.position) {
    await b.dispatch(entry(b)); await b.dispatch({type:'skip'})
  }
  assert.ok(b.getState().active.extras.some(x=>x.kind==='STRETCH' && x.state==='OPEN'))
})

test('joined offline visits stay finished after replay',async t=>{
  const [a,b]=await devices(t,'two-finished')
  await onboard(b)
  for (const c of [a,b]) {
    await c.dispatch(begin(press)); await c.dispatch(entry(c)); await c.dispatch({type:'finish'})
  }
  await sync(b); await sync(a); await sync(b)
  for (const c of [a,b]) {
    assert.equal(c.getState().active?.id,undefined)
    assert.equal(c.getState().history.length,2)
  }
})

test('joined restore deleting parent cannot strand offline set',async t=>{
  const [a,b]=await devices(t,'remote-restore')
  await a.dispatch(begin(press)); await takeover(a,b)
  await a.dispatch(entry(a))
  await inspect(b,file('v6')); await restore(b); await sync(b)
  assert.equal((await sync(a)).type,'Ok')
  assert.equal(a.getState().sync.pending,0)
  await sync(b)
  assert.ok(b.getState().history.some(s=>s.records.some(r=>r.reps[0]===8)))
})

test('joined same-clock repeated pain defeats stale clearance',async t=>{
  const [a,b]=await devices(t,'pain-clear')
  await a.dispatch(begin(press)); await takeover(a,b)
  await a.dispatch(painAt(a)); await a.dispatch({type:'finish'})
  await a.dispatch({type:'answerStillInPain',exerciseId:'machine_chest_press',yes:false})
  await b.dispatch(painAt(b)); await sync(b)
  await sync(a); await sync(b)
  await b.dispatch({type:'finish'})
  assert.equal(b.getState().day.preview.painFollowUps.find(f=>f.exerciseId==='machine_chest_press')?.kind,
    'DISCUSS_REPEATED_PAIN_WITH_CLINICIAN')
})

test('joined home alone requires export',async t=>{
  const [c]=await devices(t,'home-guard',1)
  await c.dispatch(finishBlock(c.getState().home.moves[0].id))
  await inspect(c,file('v6'))
  assert.equal((await c.dispatch({type:'restore',confirmed:true})).cause,'EXPORT_OUTDATED')
  assert.equal(c.getState().restoreNeedsExport,true)
})

test('joined pain hides optional blocks and home',async t=>{
  const [c]=await devices(t,'pain-extras',1)
  await c.dispatch(begin(press))
  await c.dispatch(painAt(c))
  await c.dispatch({type:'skipSlot',at:c.getState().active.position})
  assert.deepEqual(c.getState().active.extras.filter(e=>e.state==='OPEN').map(e=>e.kind),[])
  assert.equal(c.getState().home,null)
  await c.dispatch({type:'finish'})
  assert.equal(c.getState().home,null)
})

test('joined blocks enforce working-set phases on direct commands',async t=>{
  const [c]=await devices(t,'phases',1)
  await c.dispatch(begin(press))
  const active=()=>c.getState().active
  const id=active().id+'-1'
  assert.equal((await c.dispatch(finishBlock(id))).cause,'INVALID_INPUT')
  await warm(c)
  const balance=active().extras.find(e=>e.kind==='BALANCE')
  await c.dispatch(entry(c))
  assert.equal((await c.dispatch(finishBlock(balance.id))).cause,'INVALID_INPUT')
  await c.dispatch({type:'skip'})
  await c.dispatch({type:'skipSlot',at:active().position})
  assert.equal((await c.dispatch(finishBlock(id))).type,'Ok')
})

test('joined disabled picks cannot return or replace',async t=>{
  const [c]=await devices(t,'no-lats',1)
  const picks=[pick('LATS','lat_pulldown')]
  await c.dispatch(planDay(picks))
  await c.dispatch({type:'setMuscleLevel',muscle:'LATS',level:0})
  assert.equal(c.getState().day.preview.slots.length,0)
  assert.equal((await c.dispatch(begin(picks))).type,'NoAllowedExercises')
  await c.dispatch({type:'resetMuscleLevels'})
  assert.equal(c.getState().day.preview.slots.length,0)
  await c.dispatch(begin(picks))
  await c.dispatch({type:'setMuscleLevel',muscle:'LATS',level:0})
  assert.deepEqual((await c.dispatch(substitutes)).exercises,[])
  assert.equal((await c.dispatch({type:'swap',at:entry(c).at,exerciseId:'one_arm_dumbbell_row'})).cause,'SUBSTITUTE_UNAVAILABLE')
})

test('joined next lift rechecks filters on read',async t=>{
  const [c]=await devices(t,'upcoming',1)
  await c.dispatch(begin([...press,pick('LATS','lat_pulldown')]))
  assert.equal(c.getState().active.next?.exercise.id,'lat_pulldown')
  await c.dispatch(limits(['OVERHEAD']))
  assert.equal(c.getState().active.next,null)
  assert.equal(c.getState().active.nextBlocked,true)
})

test('joined manual order promotes shoulder press past flies',async t=>{
  const [c]=await devices(t,'promote',1)
  await c.dispatch(planDay([pick('UPPER_CHEST','low_to_high_cable_fly'),pick('CHEST','high_to_low_cable_fly'),
    pick('FRONT_DELT','machine_shoulder_press')]))
  assert.equal(c.getState().day.preview.slots[0].exercise.id,'machine_shoulder_press')
})

test('joined explicit knee focus is short or unavailable, never another type',async t=>{
  const [c]=await devices(t,'short-knee',1)
  const cmd={...planDay(null,'SHORT'),focus:'KNEE_AND_BACK'}
  await c.dispatch(cmd)
  assert.equal(c.getState().day.focus,cmd.focus)
  assert.equal(c.getState().day.preview.slots.length,5)
  for (const muscle of ['QUADS','KNEE_QUADS','HAMSTRINGS','CALVES'])
    await c.dispatch({type:'setMuscleLevel',muscle,level:0})
  const option=c.getState().day.focusOptions.find(o=>o.focus===cmd.focus)
  assert.ok(!option.available && option.reason)
  assert.equal(c.getState().day.focus,cmd.focus)
  assert.equal((await c.dispatch({...begin(null),variant:'SHORT'})).type,'NoAllowedExercises')
})

test('joined expired posture offer accepts only the existing rest completion',async t=>{
  let clock=Date.parse(now())
  const c=await createCore({port:indexedDBPort('buffer'),transport:server().transport,autoSync:false,zone,now:()=>new Date(clock).toISOString()})
  t.after(()=>c.close()); await onboard(c); await c.dispatch(begin(null))
  const active=()=>c.getState().active
  while (!active().restMove && active().position) {
    assert.equal((await c.dispatch(entry(c))).type,'Saved')
    if(!active().restMove) await c.dispatch({type:'skip'})
  }
  const {restMove,timer}=active()
  assert.equal(restMove.confirmOnly,false)
  clock=Date.parse(timer.endsAt)-33000
  await c.dispatch({type:'refresh'})
  assert.deepEqual(active().restMove,{...restMove,confirmOnly:true})
  assert.equal((await c.dispatch(finishBlock(restMove.id))).type,'Ok')
})

test('joined queued offline start and finish replay in one write',async t=>{
  const api=server(), writes=[]
  const c=await connect(await indexedDBPort('visit-batch'),async req=>{
    if(req.transactions.length) writes.push(req.transactions.flatMap(tx=>tx.changes))
    return api.transport(req)
  })
  t.after(()=>c.close())
  await onboard(c); await sync(c)
  await c.dispatch(begin(press)); await c.dispatch(entry(c)); await c.dispatch({type:'finish'})
  await sync(c)
  assert.ok(writes.some(changes=>changes.some(x=>x.table==='Workout' && x.row.status==='ACTIVE') &&
    changes.some(x=>x.table==='Workout' && x.row.endedAt)))
})

test('joined queued restore preserves work it never saw',async t=>{
  const [a,b]=await devices(t,'queued-restore')
  await a.dispatch(begin(press)); await takeover(a,b)
  await inspect(b,file('v6')); await restore(b)
  assert.equal((await a.dispatch(entry(a))).type,'Saved')
  await sync(a); await sync(b); await sync(a)
  for (const c of [a,b]) {
    assert.equal(c.getState().sync.pending,0)
    assert.equal(c.getState().history.flatMap(h=>h.records).filter(r=>r.rating || r.reps.length).length,1)
  }
})

test('joined resumed pain and unknown area restrict home after midnight',async t=>{
  let day=0
  const c=await createCore({port:indexedDBPort('later-pain'),transport:server().transport,autoSync:false,zone,
    now:()=>new Date(Date.parse(now())+86400000*day).toISOString()})
  t.after(()=>c.close()); await onboard(c)
  await c.dispatch(begin(press))
  await c.dispatch(painAt(c)); await c.dispatch({type:'finish'})
  day++; await c.dispatch({type:'refresh'})
  assert.ok(c.getState().home.moves.every(m=>['quad_set','straight_leg_raise'].includes(m.moveId)))
  await c.dispatch(begin([pick('LATS','lat_pulldown')]))
  await c.dispatch(painAt(c,'OTHER')); await c.dispatch({type:'finish'})
  day++; await c.dispatch({type:'refresh'})
  assert.equal(c.getState().home,null)
})

test('joined skipped work gives no stretch even without pain',async t=>{
  const [c]=await devices(t,'no-work',1)
  await c.dispatch(begin(press)); await warm(c)
  const id=c.getState().active.id+'-1'
  await c.dispatch({type:'skipSlot',at:c.getState().active.position})
  assert.equal(c.getState().active.position,null)
  assert.equal((await c.dispatch(finishBlock(id))).cause,'INVALID_INPUT')
  assert.ok(!c.getState().active.extras.some(e=>e.kind==='STRETCH'))
})

test('review server export cannot authorize pending work or work received later',async t=>{
  const [a,b]=await devices(t,'export-revision')
  await a.dispatch(finishBlock(a.getState().home.moves[0].id))
  await sync(a);await sync(b)
  const exportedRevision=b.getState().restoreRevision
  await inspect(b,file('v6'))
  await a.dispatch(begin(press)); await warm(a); await a.dispatch(entry(a)); await a.dispatch({type:'finish'})
  await inspect(a,file('v6'))
  assert.equal((await restore(a)).cause,'EXPORT_OUTDATED')
  await sync(a); await sync(b)
  assert.equal(typeof exportedRevision,'string')
  assert.notEqual(b.getState().restoreRevision,exportedRevision)
  const before=b.getState()
  assert.equal((await b.dispatch({type:'restore',confirmed:true,exportedRevision})).cause,'EXPORT_OUTDATED')
  assert.deepEqual(b.getState(),before)
  assert.equal((await restore(b)).type,'Restored')
})

async function rewriteQueue(port, transform) {
  const {meta,outbox}=await port.load()
  await port.commit({changes:[],meta:{...meta,revision:meta.revision+1},replace:outbox.map(transform)})
}

test('review legacy finish without cursor deletion is repaired before first upload',async t=>{
  const port=await indexedDBPort('old-finish')
  const api=server(),writes=[]
  const c=await connect(port,async req=>{
    if(req.transactions.length) writes.push(req.transactions.flatMap(tx=>tx.changes))
    return api.transport(req)
  })
  t.after(()=>c.close())
  await onboard(c); await sync(c); writes.length=0
  await c.dispatch(begin(press)); await warm(c); await c.dispatch(entry(c)); await c.dispatch({type:'finish'})
  await rewriteQueue(port,e=>({...e,changes:e.changes.filter(c=>c.table!=='ActiveCursor'||c.row)}))
  assert.equal((await sync(c)).type,'Ok')
  assert.equal(writes.length,1)
  assert.ok(writes[0].some(c=>c.table==='ActiveCursor'&&!c.row))
  assert.equal(c.getState().sync.pending,0)
  assert.equal(c.getState().active,null)
  assert.ok(c.getState().history[0].records.length>=2)
})

test('review pull of closed legacy visit creates a separate cursor repair',async t=>{
  const {transport,log}=server()
  const c=await connect(await indexedDBPort('bad-server'),transport)
  t.after(()=>c.close())
  await onboard(c);await c.dispatch(begin(press));await sync(c)
  const w=log.find(c=>c.table==='Workout')
  log.push({...w,seq:log.length+1,deviceId:'legacy',row:{...w.row,status:'INCOMPLETE',endedAt:now()}})
  assert.equal((await sync(c)).type,'Ok')
  assert.equal(log.at(-1).table,'ActiveCursor')
  assert.equal(log.at(-1).row,null)
  assert.equal(c.getState().active,null)
})

const answerPain=(c,yes)=>c.dispatch({type:'answerStillInPain',exerciseId:'machine_chest_press',yes})
for(const yesFirst of [true,false]) test('review still pain defeats concurrent no, yes first '+yesFirst,async t=>{
  const [a,b]=await devices(t,'yes-pain'+yesFirst)
  await a.dispatch(begin(press)); await a.dispatch(painAt(a)); await a.dispatch({type:'finish'})
  await sync(a); await sync(b)
  await answerPain(a,false); await answerPain(b,true)
  for(const c of yesFirst?[b,a,b]:[a,b,a]) await sync(c)
  for(const c of [a,b]) assert.equal(c.getState().day.preview.painFollowUps[0]?.kind,'ASK_IF_STILL_IN_PAIN')
  await answerPain(a,false); await sync(a); await sync(b)
  assert.equal(b.getState().day.preview.painFollowUps.length,0)
})

test('review legacy offline RETURNING without report identity asks again',async t=>{
  const port=await indexedDBPort('legacy-pain')
  const c=await connect(port,server().transport)
  t.after(()=>c.close())
  await onboard(c);await sync(c)
  await c.dispatch(begin(press));await c.dispatch(painAt(c));await c.dispatch({type:'finish'})
  await answerPain(c,false)
  assert.equal(c.getState().day.preview.painFollowUps.length,0)
  await rewriteQueue(port,({painBasis,...entry})=>entry)
  await sync(c)
  assert.equal(c.getState().day.preview.painFollowUps[0]?.kind,'ASK_IF_STILL_IN_PAIN')
})

test('review stale queued cursor cannot block a later write to a closed visit',async t=>{
  const api=server(),port=await indexedDBPort('legacy-stale-pointer')
  let closed=false
  const c=await connect(port,req=>{
    const pointer=req.transactions.flatMap(tx=>tx.changes).findLast(c=>c.table==='ActiveCursor')
    if(closed && pointer?.row) return {status:400}
    return api.transport(req)
  })
  t.after(()=>c.close())
  await onboard(c);await c.dispatch(begin(press));await warm(c)
  await c.dispatch(entry(c));await sync(c)
  const stale=(await port.load()).rows.find(c=>c.table==='ActiveCursor')
  await c.dispatch({type:'finish'});await sync(c)
  closed=true
  const {meta}=await port.load()
  const append={id:crypto.randomUUID(),index:meta.revision+1,at:now(),changes:[stale]}
  await port.commit({changes:[],meta:{...meta,revision:meta.revision+1},append})
  assert.equal((await sync(c)).type,'Ok')
  assert.equal((await port.load()).outbox.length,0)
  assert.ok(c.getState().history[0].records.length>=2)
})

test('open legacy visit reads the current stretch dose and keeps its identity through completion', async t => {
  const name = 'stretch-sides'
  const port = await indexedDBPort(name)
  const {transport} = server()
  const c = await connect(port,transport)
  await onboard(c)
  const picks = [pick('UPPER_BACK','chest_supported_row')]
  assert.equal((await c.dispatch(begin(picks))).type,'Started')
  while (c.getState().active.position) {
    assert.equal((await c.dispatch(entry(c))).type,'Saved')
    await c.dispatch({type:'skip'})
  }
  await sync(c)
  const {rows,meta} = await port.load()
  const old = rows.find(r=>r.table==='ExtraRow' && JSON.parse(r.row.detail).moveId==='standing_hug_stretch')
  const minutes = c.getState().active.preview.durationMinutes
  const workout = rows.find(r=>r.table==='Workout')
  const plan = JSON.parse(workout.row.plan)
  plan.durationMinutes = minutes.split('..').map(n=>Number(n)+1).join('..')
  workout.row.plan = JSON.stringify(plan)
  const block = JSON.parse(old.row.detail)
  old.row.detail = JSON.stringify({...block,perSide:true})
  await port.commit({changes:[old,workout],meta:{...meta,revision:meta.revision+1}})
  await c.close()
  const reopened = await connect(await indexedDBPort(name),transport)
  t.after(()=>reopened.close())
  const stretch = () => reopened.getState().active.extras.find(e=>e.id===block.id)
  assert.equal(stretch().perSide,false)
  assert.equal(reopened.getState().active.preview.durationMinutes,minutes)
  assert.equal(reopened.getState().sync.pending,0)
  assert.equal((await reopened.dispatch(finishBlock(block.id))).type,'Ok')
  assert.equal(stretch().state,'DONE')
  assert.equal(stretch().perSide,false)
})

test('third review visit expires at twelve hours even on the other device',async t=>{
  let time=Date.parse(now())
  const api=server()
  const open=async i=>createCore({port:indexedDBPort('expiry-'+i),transport:api.transport,autoSync:false,
    deviceNumber:i,zone,now:()=>new Date(time).toISOString()})
  const a=await open(1), b=await open(2)
  t.after(()=>a.close()); t.after(()=>b.close())
  await onboard(a); await a.dispatch(begin(press))
  time+=11*3600000
  await warm(a)
  await a.dispatch(entry(a))
  const last=time
  await sync(a); await sync(b)
  const at=a.getState().active.position
  const set=a.getState().active.records.at(-1)
  time+=12*3600000-1
  await a.dispatch({type:'refresh'})
  assert.equal(a.getState().active.expired,false)
  time++
  for(const type of ['logSet','logWarmup','finishExtra','skipExtra','swap','skipSlot','skip','adjust','undo',
    'answerDrop','logClusterPart','finishCluster','reportPain'])
    assert.equal((await a.dispatch({type,at})).cause,'VISIT_EXPIRED',type)
  assert.equal(a.getState().active.expired,true)
  assert.equal((await a.dispatch({type:'editSet',setId:set.id,loadGrams:25000,reps:[7],rating:'OK'})).type,'Saved')
  await sync(a);await sync(b)
  time+=86400000
  assert.equal(b.getState().active.expired,true)
  const finished=await b.dispatch({type:'finish'})
  assert.equal(Date.parse(finished.summary.endedAt),last)
  await sync(b);await sync(a)
  assert.equal(a.getState().active,null)
  assert.equal(a.getState().history[0].records.at(-1).loadGrams,25000)
})

test('third review pictures follow the step and reach home history',async t=>{
  let day=0
  const c=await createCore({port:indexedDBPort('level-picture'),transport:server().transport,autoSync:false,zone,
    now:()=>new Date(Date.parse(now())+86400000*day).toISOString()})
  t.after(()=>c.close())
  await onboard(c)
  const checked=new Set()
  for(;day<21;day++) {
    await c.dispatch({type:'refresh'})
    for(const block of c.getState().home.moves) {
      const plank=['plank','side_plank'].includes(block.moveId)
      const picture=block.moveId+(plank && block.step>1?'_2':'')
      assert.equal(block.picture,picture)
      if(plank) checked.add(block.moveId+block.step)
      assert.equal((await c.dispatch({type:'finishExtra',id:block.id,easy:true})).type,'Ok')
      assert.ok(c.getState().homeHistory.some(h=>h.moves.some(m=>m.id===block.id&&m.picture===picture)))
    }
  }
  assert.equal(checked.size,6)
})

test('third review deleted set stays deleted across login reset',async t=>{
  const [a,b]=await devices(t,'deleted-reset')
  await a.dispatch(begin(press)); await warm(a);await a.dispatch(entry(a))
  const original=a.getState().active.records.at(-1)
  await takeover(a,b)
  assert.equal((await a.dispatch({type:'editSet',setId:original.id,loadGrams:25000,reps:[9],rating:'OK'})).type,'Saved')
  assert.equal((await b.dispatch({type:'undo',at:b.getState().active.undoPosition})).type,'Saved')
  await b.dispatch({...entry(b),loadGrams:30000});await sync(b)
  await a.dispatch({type:'loginSync'});await sync(b)
  for(const c of [a,b]) assert.deepEqual(c.getState().active.records.filter(r=>!r.position.isWarmup).map(r=>r.loadGrams),[30000])
})

test('third review corrections cannot move the end of an expired visit',async t=>{
  let time=Date.parse(now())
  const api=server()
  const open=i=>createCore({port:indexedDBPort('corrections-'+i),transport:api.transport,
    autoSync:false,deviceNumber:i,zone,now:()=>new Date(time).toISOString()})
  const a=await open(1), b=await open(2)
  t.after(()=>a.close()); t.after(()=>b.close())
  await onboard(a); await a.dispatch(begin(press))
  time+=11*3600000
  const replacement=(await a.dispatch(substitutes)).exercises[0].id
  assert.equal((await a.dispatch({type:'swap',at:a.getState().active.position,exerciseId:replacement})).type,'Saved')
  await sync(a); await sync(b)
  time+=11*3600000
  await b.dispatch({type:'refresh'})
  assert.equal(b.getState().active.expired,false)
  await warm(a)
  time+=3600000
  assert.equal((await a.dispatch(entry(a))).type,'Saved')
  const last=time, setId=a.getState().active.records.at(-1).id
  await sync(a)
  time+=13*3600000
  await sync(b)
  assert.equal(b.getState().active.expired,true)
  assert.equal((await b.dispatch({type:'editSet',setId,loadGrams:20000,reps:[8],rating:'OK'})).type,'Saved')
  assert.equal((await b.dispatch({type:'deleteSet',setId})).type,'Saved')
  await sync(b);await sync(a)
  assert.equal(Date.parse((await a.dispatch({type:'finish'})).summary.endedAt),last)
})

test('third review a legacy cursor without a parent cannot displace a real offline start',async t=>{
  const api=server(), port=await indexedDBPort('missing-cursor-parent')
  const c=await connect(port,api.transport)
  t.after(()=>c.close())
  await onboard(c);await sync(c)
  await c.dispatch(begin(press))
  const id=c.getState().active.id
  const cursor=(await port.load()).rows.find(c=>c.table==='ActiveCursor')
  api.log.push({...cursor,seq:api.log.length+1,deviceId:'legacy',
    row:{...cursor.row,sessionId:7,position:JSON.stringify({...JSON.parse(cursor.row.position),sessionId:7})}})
  assert.equal((await sync(c)).type,'Ok')
  assert.equal(c.getState().active?.id,id)
  assert.equal(c.getState().sync.pending,0)
  assert.equal(api.log.findLast(c=>c.table==='ActiveCursor').row.sessionId,id)
})

const clusterBackup=readFileSync('../../core/data/build/parity/testDebugUnitTest/cluster.bsbak')
async function importSnapshot(c,bytes) {
  assert.equal((await inspect(c,bytes)).type,'Valid')
  assert.equal((await restore(c)).type,'Restored')
  assert.equal((await sync(c)).type,'Ok')
}

for (const other of [true,false]) test('sign-ins preserve restored sets after '+(other?'another restore':'a manual deletion'), async t=>{
  const api=server()
  const open=async i=>{
    const c=await connect(await indexedDBPort('restored-'+other+i),api.transport,i)
    t.after(()=>c.close())
    return c
  }
  const sets=()=>[...new Map(api.log.filter(c=>c.table==='SetLog').map(c=>[c.key,c.row])).values()].filter(Boolean)
  const a=await open(1)
  await onboard(a);await sync(a)
  await importSnapshot(a,clusterBackup)
  const expected=sets()
  assert.equal(expected.length,36)
  if(other) await importSnapshot(a,file('v7'))
  else {
    assert.equal((await a.dispatch({type:'deleteSet',setId:expected.at(-1).id})).type,'Saved')
    await sync(a)
  }
  assert.equal(sets().length,other?0:35)
  await importSnapshot(a,clusterBackup)
  assert.deepEqual(sets(),expected)
  const size=api.log.length
  for(const c of [await open(2),a,await open(3),a]) {
    assert.equal((await c.dispatch({type:'loginSync'})).type,'Ok')
    assert.equal(sets().length,36)
    assert.deepEqual(sets(),expected)
    assert.equal(api.log.length,size)
  }
})

for(const editFirst of [false,true]) test('crossed undo and edit between pull and push, edit first '+editFirst,async t=>{
  const api=server()
  let interrupt=null
  const open=async i=>{
    const c=await connect(await indexedDBPort('cross-'+editFirst+i),async q=>{
      if(interrupt && q.transactions.length) {
        const other=interrupt
        interrupt=null
        assert.equal((await sync(other)).type,'Ok')
        return {status:200,data:{...(await api.transport({...q,transactions:[]})).data,rebase:true}}
      }
      return api.transport(q)
    },i)
    t.after(()=>c.close())
    return c
  }
  const a=await open(1), b=await open(2)
  await onboard(a);await a.dispatch(begin(press));await warm(a);await a.dispatch(entry(a))
  const setId=a.getState().active.records.at(-1).id
  await takeover(a,b)
  assert.equal((await a.dispatch({type:'editSet',setId,loadGrams:25000,reps:[7],rating:'OK'})).type,'Saved')
  assert.equal((await b.dispatch({type:'undo',at:b.getState().active.undoPosition})).type,'Saved')
  interrupt=editFirst?a:b
  assert.equal((await sync(editFirst?b:a)).type,'Ok')
  assert.equal(interrupt,null)
  for(const c of [a,b]) {
    assert.equal((await c.dispatch({type:'loginSync'})).type,'Ok')
    assert.equal(c.getState().sync.pending,0)
    assert.ok(!c.getState().active.records.some(r=>r.id===setId))
  }
  assert.equal(api.log.findLast(c=>c.table==='SetLog'&&c.key===String(setId)).row,null)
})

for(const closed of [true,false]) test('late pain correction in '+(closed?'closed':'expired')+' visit persists and blocks the lift',async t=>{
  let time=Date.parse(now())
  const api=server()
  const open=async i=>{
    const c=await createCore({port:indexedDBPort('late-pain-'+closed+i),transport:api.transport,autoSync:false,
      deviceNumber:i,zone,now:()=>new Date(time).toISOString()})
    t.after(()=>c.close())
    return c
  }
  const c=await open(1)
  await onboard(c);await c.dispatch(begin(press));await warm(c);await c.dispatch(entry(c))
  const set=c.getState().active.records.at(-1)
  if(closed) await c.dispatch({type:'finish'})
  time+=86400000
  await c.dispatch({type:'refresh'})
  const correct={type:'editSet',setId:set.id,rating:'PAIN',...(closed?{area:'SHOULDER',noteFa:null}:{})}
  for(let i=0;i<2;i++) assert.equal((await c.dispatch(correct)).type,'Saved')
  if(!closed) {
    assert.equal(c.getState().active.expired,true)
    assert.equal(Date.parse((await c.dispatch({type:'finish'})).summary.endedAt),Date.parse(set.loggedAt))
  }
  await sync(c)
  const peer=await open(2); await sync(peer)
  for(const d of [c,peer]) {
    const visit=d.getState().history[0]
    assert.equal(visit.painEvents.length,1)
    assert.equal(visit.painEvents[0].area,closed?'SHOULDER':'OTHER')
    assert.equal(visit.records.at(-1).loadGrams,set.loadGrams)
    assert.equal(visit.records.at(-1).correctedRating,'PAIN')
    assert.equal(visit.records.at(-1).rating,null)
    assert.equal(visit.records.at(-1).estimatedRir,null)
    assert.equal(Date.parse(visit.painEvents[0].createdAt),Date.parse(set.loggedAt))
    assert.ok(d.getState().day.preview.painFollowUps.some(p=>p.exerciseId===set.exerciseId))
    assert.equal((await d.dispatch(begin(press))).type,'NoAllowedExercises')
  }
})

test('higher balance steps keep the supported still and identify it as easier',async t=>{
  const c=await connect(await indexedDBPort('balance-pictures'),server().transport)
  t.after(()=>c.close())
  await onboard(c)
  const seen=new Set()
  for(let i=0;i<12;i++){
    assert.equal((await c.dispatch(begin(press))).type,'Started')
    await warm(c)
    const block=c.getState().active.extras.find(e=>e.kind==='BALANCE')
    assert.equal(block.picture,block.moveId)
    assert.equal(!!block.pictureEasier,block.step>1)
    seen.add(block.moveId+block.step)
    assert.equal((await c.dispatch({...finishBlock(block.id),easy:true})).type,'Ok')
    await c.dispatch({type:'finish'})
  }
  assert.equal(seen.size,12)
})

test('first working load and ramp use the profile, then the actual set and rating survive reload',async t=>{
  const api=server()
  const name='first-load'
  const open=()=>indexedDBPort(name).then(port=>connect(port,api.transport))
  let c=await open()
  t.after(()=>c.close())
  await onboard(c)
  await c.dispatch({type:'save',step:{...c.getState().onboarding.profile,bodyWeightGrams:80000}})
  assert.equal((await c.dispatch(begin(press))).type,'Started')
  const active=()=>c.getState().active
  assert.deepEqual(active().preview.warmup.ramp.map(t=>t.loadGrams),[5000,10000,15000])
  assert.equal(active().target.loadGrams,5000)
  assert.deepEqual(active().records,[])
  await warm(c)
  assert.equal(active().target.reason.code,'START_ESTIMATE')
  assert.equal(active().target.loadGrams,20000)
  assert.ok(active().records.every(r=>r.position.isWarmup))
  assert.equal((await c.dispatch({...entry(c),loadGrams:15000,rating:'EASY'})).type,'Saved')
  await c.close();c=await open()
  assert.equal(active().target.loadGrams,20000)
  await c.dispatch({type:'skip'})
  assert.equal((await c.dispatch({...entry(c),loadGrams:15000,rating:'HARD'})).type,'Saved')
  assert.equal(active().target.loadGrams,10000)
  assert.deepEqual(active().records.filter(r=>!r.position.isWarmup).map(r=>r.loadGrams),[15000,15000])
})

test('all lifts and moves expose their checked video metadata or a teaching search',async t=>{
  const c=await connect(await indexedDBPort('video-metadata'),server().transport)
  t.after(()=>c.close())
  const {catalog,moves}=c.getState()
  const raw=JSON.parse(readFileSync('../../core/data/src/main/assets/catalog.json'))
  for(const row of [...raw.exercises,...raw.moves]){
    const {youtube}=catalog[row.id]?.exercise ?? moves.find(m=>m.id===row.id)
    if(row.youtubeVideoId){
      assert.equal(youtube.type,'Verified')
      assert.equal(youtube.videoId,row.youtubeVideoId)
      assert.equal(youtube.seconds??null,row.youtubeSeconds??null)
    } else {
      assert.equal(youtube.type,'Search')
      assert.ok(new URL(youtube.url).searchParams.get('search_query').includes('proper form'))
    }
  }
})

test('first loads in the day preview, a swap and a minimum above the allowance', async t=>{
  const c=await connect(await indexedDBPort('preview-load'),server().transport)
  t.after(()=>c.close())
  await onboard(c)
  await c.dispatch(planDay(press))
  const day=c.getState().day
  const choice=day.muscles[0].suggestions.find(x=>x.exerciseId==='machine_chest_press')
  assert.equal(choice.lastLoadGrams,null)
  assert.equal(choice.startLoadGrams,15000)
  assert.equal(day.preview.warmup.ramp[0].loadGrams,5000)
  assert.equal((await c.dispatch(begin(press))).type,'Started')
  const active=()=>c.getState().active
  assert.equal(active().target.reason.code,'START_ESTIMATE')
  assert.equal((await c.dispatch({type:'swap',at:active().position,exerciseId:'dumbbell_bench_press'})).type,'Saved')
  await warm(c)
  assert.equal(active().target.loadGrams,5000)
  assert.equal(active().target.reason.code,'START_ESTIMATE')
  await c.dispatch({type:'finish'})
  const items=c.getState().equipment.map(g=>g.type==='chest_machine'?{...g,minGrams:25000}:g)
  assert.equal((await c.dispatch({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})).type,'Ok')
  assert.equal((await c.dispatch(begin(press))).type,'Started')
  assert.equal(active().target.loadGrams,null)
  assert.equal(active().target.reason.code,'START_TOO_HEAVY')
  await warm(c)
  assert.equal(active().target.loadGrams,null)
  assert.equal(active().target.reason.code,'START_TOO_HEAVY')
})

// Mutable time, but a real IndexedDB close/reopen and the normal transaction path.
async function loadVisit(t, name) {
  const {transport} = server()
  let time = Date.parse(now()), c
  async function reopen() {
    if (c) await c.close()
    c = await createCore({port:await indexedDBPort(name), transport, autoSync:false, deviceNumber:42, zone,
      now:()=>new Date(time).toISOString()})
  }
  await reopen()
  async function close() {
    if (c) await c.close()
    c = null
  }
  t.after(close)
  await onboard(c)
  const active = () => c.getState().active
  const send = cmd => c.dispatch(cmd)
  const saved = async cmd => assert.equal((await send(cmd)).type,'Saved',cmd.type)
  const days = n => { time += n * 86400000 }
  async function work(loadGrams, rating='OK', skip=true) {
    await saved({...entry(c),loadGrams,rating})
    if (skip) await send({type:'skip'})
  }
  async function start(picks=press) {
    assert.equal((await send(begin(picks))).type,'Started')
    while (active().position?.isWarmup) await work(active().target.loadGrams ?? 0)
  }
  async function finish() {
    assert.equal((await send({type:'finish'})).type,'Finished')
  }
  async function pain(area, elapsed) {
    const exerciseId = active().currentSlot.exercise.id
    await send(painAt(c,area))
    assert.equal(active().painEvents.at(-1).exerciseId,exerciseId)
    await finish()
    days(elapsed)
    await reopen()
    assert.equal((await send({type:'answerStillInPain',exerciseId,yes:false})).type,'Ok')
  }
  return {active,send,saved,days,work,start,finish,pain,reopen,close,get core(){return c}}
}

for (const [change, initial, expected, work] of [
  ['assist', null, [-120000,-120000,-115000], -95000],
  ['lighter', 85000, [5000,5000,5000], 10000],
  ['heavier', 80000, [5000,10000,15000], 25000],
  ['limit', 85000, [10000,10000,15000], 20000],
  ['health', 85000, [5000,10000,15000], 20000],
  ['equipment', 85000, [7000,7000,14000], 21000],
]) test('v5ramp: pending steps after '+change+' and reopen', async t=>{
  const v = await loadVisit(t,'ramp-'+change)
  const port = await indexedDBPort('ramp-'+change)
  t.after(()=>port.close())
  const profile = bodyWeightGrams => v.send({type:'save',step:{...v.core.getState().onboarding.profile,bodyWeightGrams}})
  assert.equal((await profile(initial)).type,'Ok')
  assert.equal((await v.send(begin(change==='assist' ? [pick('LATS','assisted_pull_up')] : press))).type,'Started')
  if (change==='limit') {
    await v.work(10000)
    assert.equal((await v.send(limits(['OVERHEAD']))).type,'Ok')
  } else if (change==='health') {
    assert.equal((await v.send({type:'updateHealth',answers:{...answers,relatedSurgery:'UNKNOWN'}})).type,'Ok')
    assert.equal(v.active().target,null)
    assert.equal((await v.send({...limits([]),fromSpecialist:true})).type,'Ok')
  } else if (change==='equipment') {
    const items = v.core.getState().equipment.map(g=>g.type==='chest_machine'?{...g,stepGrams:7000}:g)
    assert.equal((await v.send({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})).type,'Ok')
  } else assert.equal((await profile(change==='assist'?155000:change==='lighter'?40000:85000)).type,'Ok')
  await v.reopen()
  assert.deepEqual(v.active().preview.warmup.ramp.map(r=>r.loadGrams),expected)
  for (const grams of expected.slice(v.active().position.setIndex)) {
    assert.equal(v.active().target.loadGrams,grams)
    assert.ok(grams<=work)
    await v.work(grams)
    const id = v.active().records.at(-1).id
    assert.equal((await port.load()).rows.find(r=>r.table==='SetLog' && r.row.id===id).row.suggestedLoadGrams,grams)
  }
  assert.equal(v.active().position.isWarmup,false)
  assert.equal(v.active().target.loadGrams,work)
})

test('v5hold: a one-minute rewind before set one cannot lift the absence ceiling', async t=>{
  const v = await loadVisit(t,'hold-rewind')
  await v.start()
  for (let i=0;i<3;i++) await v.work(60000)
  await v.finish()
  v.days(14+30/86400)
  await v.start()
  assert.equal(v.active().target.loadGrams,50000)
  v.days(-60/86400)
  await v.reopen()
  assert.equal(v.active().target.loadGrams,50000)
  await v.work(60000)
  assert.equal(v.active().records.at(-1).loadGrams,60000)
  assert.ok(v.active().target.loadGrams<=50000)
})

test('v5hold: correcting closed history can lower but cannot exceed the first suggestion', async t=>{
  const v = await loadVisit(t,'hold-history')
  await v.start()
  await v.work(60000)
  const setId = v.active().records.at(-1).id
  await v.work(40000)
  await v.work(60000)
  await v.finish()
  v.days(30)
  await v.start()
  assert.equal(v.active().target.loadGrams,45000)
  for (const [loadGrams,expected] of [[95000,45000],[40000,30000]]) {
    await v.saved({type:'editSet',setId,loadGrams,reps:[8],rating:'OK'})
    await v.reopen()
    assert.equal(v.active().target.loadGrams,expected)
  }
})

for (const phase of ['warm-up','work']) test('first reduction mid-visit during '+phase,async t=>{
  const v = await loadVisit(t,'reduction-'+phase)
  await v.start()
  for (let i=0;i<3;i++) await v.work(60000)
  await v.finish()
  v.days(14-30/86400)
  assert.equal((await v.send(begin(press))).type,'Started')
  assert.equal(v.active().preview.loadCeilings,undefined)
  v.days(60/86400)
  if (phase==='work') while (v.active().position.isWarmup) await v.work(v.active().target.loadGrams)
  else await v.send({type:'refresh'})
  assert.equal(v.active().preview.loadCeilings?.machine_chest_press,54000)
  v.days(-60/86400)
  await v.reopen()
  while (v.active().position.isWarmup) await v.work(v.active().target.loadGrams)
  assert.equal(v.active().target.loadGrams,50000)
  await v.work(95000)
  assert.equal(v.active().records.at(-1).loadGrams,95000)
})

for (const change of ['equipment','history']) test('raw reductions survive reverting '+change,async t=>{
  const v = await loadVisit(t,'revert-'+change)
  await v.start()
  await v.work(60000)
  const setId = v.active().records.at(-1).id
  await v.work(40000)
  await v.work(60000)
  await v.finish()
  v.days(30)
  await v.start()
  assert.equal(v.active().target.loadGrams,45000)
  for (const revert of [false,true]) {
    if (change==='history') await v.saved({type:'editSet',setId,loadGrams:revert?60000:30000,reps:[8],rating:'OK'})
    else {
      const items=v.core.getState().equipment.map(g=>g.type==='chest_machine'?{...g,stepGrams:revert?5000:25000}:g)
      assert.equal((await v.send({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})).type,'Ok')
    }
    await v.reopen()
    assert.equal(v.active().preview.loadCeilings.machine_chest_press,change==='history'?24000:48000)
    assert.equal(v.active().target.loadGrams,change==='history'?20000:revert?45000:25000)
    const pending=v.core.getState().sync.pending
    await v.send({type:'refresh'})
    assert.equal(v.core.getState().sync.pending,pending)
  }
})

test('v5hold: start and swap write signed ceilings with the cursor before warm-up', async t=>{
  const v = await loadVisit(t,'hold-plan')
  const port = await indexedDBPort('hold-plan')
  t.after(()=>port.close())
  const assisted = pick('LATS','assisted_pull_up')
  const dumbbell = pick('CHEST','dumbbell_bench_press')
  for (const [lift,grams] of [[press[0],60000],[assisted,-20000],[dumbbell,20000]]) {
    await v.start([lift])
    await v.work(grams)
    await v.finish()
  }
  v.days(30)
  const stored = async () => {
    const changes = (await port.load()).outbox.at(-1).changes
    assert.equal(changes.find(c=>c.table==='ActiveCursor').row.sessionId,v.active().id)
    return JSON.parse(changes.find(c=>c.table==='Workout' && c.row.id===v.active().id).row.plan).loadCeilings
  }
  assert.equal((await v.send(begin([...press,assisted]))).type,'Started')
  const ceilings = {machine_chest_press:48000,assisted_pull_up:-40000}
  assert.deepEqual(await stored(),ceilings)
  await v.saved({type:'swap',at:v.active().position,exerciseId:'dumbbell_bench_press'})
  assert.deepEqual(await stored(),{...ceilings,dumbbell_bench_press:16000})
})

test('v5ramp: HARD at the first real stack plate stays there', async t=>{
  const v = await loadVisit(t,'minimum-stack')
  assert.equal((await v.send({type:'save',step:{...v.core.getState().onboarding.profile,bodyWeightGrams:20000}})).type,'Ok')
  await v.start()
  assert.equal(v.active().target.loadGrams,5000)
  await v.work(5000,'HARD')
  await v.reopen()
  assert.equal(v.active().target.loadGrams,5000)
})

test('v5cluster: a manual entry above the ceiling carries through the cluster only', async t=>{
  const v = await loadVisit(t,'manual-cluster')
  await sync(v.core)
  await importSnapshot(v.core,clusterBackup)
  const port = await indexedDBPort('manual-cluster')
  t.after(()=>port.close())
  const rows = (await port.load()).rows
  const workout = rows.find(c=>c.table==='Workout' && c.row.id===v.active().id).row
  workout.plan = JSON.stringify({...JSON.parse(workout.plan),deload:'TRAINING_WEEKS'})
  await importSnapshot(v.core,snapshot(rows,'2026-03-21T02:00:00Z'))
  v.days(1/24)
  await v.reopen()
  async function part(loadGrams) {
    const at = v.active().position
    await v.saved({type:at.clusterPart===2?'finishCluster':'logClusterPart',at,loadGrams,rating:'OK',reps:2})
    await v.send({type:'skip'})
    await v.reopen()
  }
  await part(30000)
  assert.equal(v.active().target.loadGrams,30000)
  await part(35000)
  for (let i=1;i<=2;i++) {
    assert.equal(v.active().target.reason.code,'CLUSTER_IN_PROGRESS')
    assert.equal(v.active().target.loadGrams,35000)
    await part(v.active().target.loadGrams)
  }
  assert.equal(v.active().records.at(-1).loadGrams,35000)
  assert.equal(v.active().preview.loadCeilings.leg_press,30000)
  assert.equal(v.active().target.loadGrams,30000)
})

test('clpain: a hard return from a painful cluster cannot jump to the heavier second seed', async t=>{
  const v = await loadVisit(t,'clpain')
  await sync(v.core)
  await importSnapshot(v.core,clusterBackup)
  v.days(40 / (24 * 60))
  await v.reopen()
  for (const grams of [30000,60000,60000,60000]) {
    const at = v.active().position
    await v.saved({type:at.clusterPart===2?'finishCluster':'logClusterPart',at,loadGrams:grams,rating:'OK',reps:2})
    await v.send({type:'skip'})
    await v.reopen()
  }
  await v.pain('KNEE',30)
  assert.equal((await v.send({type:'setAutomatic',on:true})).type,'Ok')
  await v.start([pick('KNEE_QUADS','leg_press')])
  assert.equal(v.active().target.reason.code,'FROM_CLUSTER')
  assert.equal(v.active().target.loadGrams,22500)
  await v.work(22500,'HARD')
  assert.equal(v.active().target.loadGrams,22500)
  await v.reopen()
  assert.equal(v.active().target.loadGrams,22500)
})

test('painDel: deleting the lower second set and reopening cannot undo its ceiling',async t=>{
  const v = await loadVisit(t,'painDel')
  await v.start()
  for (const grams of [60000,40000,60000]) await v.work(grams)
  await v.finish()
  v.days(2)
  await v.send(begin(press))
  await v.pain('CHEST',2)
  await v.start()
  assert.equal(v.active().target.loadGrams,50000)
  const port = await indexedDBPort('painDel')
  t.after(()=>port.close())
  const visit = v.active().id
  const stored = rows => JSON.parse(rows.find(r=>r.table==='Workout' && r.row?.id===visit).row.plan)
  await v.work(50000,'HARD',false)
  const tx = (await port.load()).outbox.at(-1).changes
  assert.equal(tx.find(c=>c.table==='SetLog').row.loadGrams,50000)
  assert.equal(stored(tx).loadCeilings.machine_chest_press,36000)
  await v.send({type:'skip'})
  assert.equal(v.active().target.loadGrams,35000)
  await v.work(35000,'HARD')
  assert.equal(v.active().target.loadGrams,35000)
  await v.saved({type:'deleteSet',setId:v.active().records.at(-1).id})
  await v.reopen()
  assert.equal(v.active().target.loadGrams,35000)
  await v.work(55000)
  assert.equal(v.active().records.at(-1).loadGrams,55000)
  await v.finish()
  assert.equal(stored((await port.load()).rows).loadCeilings,undefined)
  v.days(2)
  await v.start()
  assert.equal(v.active().target.loadGrams,50000)
})

test('seeded visits keep signed reductions through edits, deletion, undo, swaps and reopen',async t=>{
  let seed = 0xceded
  const random = n => {
    seed = (Math.imul(seed,1664525)+1013904223)>>>0
    return Math.floor(seed*n/4294967296)
  }
  const rating = () => ['OK','HARD','EASY'][random(3)]
  const visits = Number(process.env.VISIT_SEEDS ?? 24)
  assert.ok(Number.isSafeInteger(visits) && visits>=24)
  for (let i=0;i<visits;i++) {
    const cause = ['absence','pain','ordinary','deload'][i%4]
    const assisted = (i&4)!==0
    const v = await loadVisit(t,'ceiling-'+i)
    const picks = assisted ? [pick('LATS','assisted_pull_up')] : press
    const id = picks[0].exerciseIds[0]
    const before = assisted ? [-20000,-20000,-20000] : [60000,40000,70000]
    const target = () => v.active().target.loadGrams
    const rounds = cause==='deload' ? 18 : 1
    let prior
    for (let r=0;r<rounds;r++) {
      await v.start(picks)
      for (const grams of before) await v.work(grams)
      prior = v.active().records.find(r=>!r.position.isWarmup)
      await v.finish()
      v.days(r%3===2 ? 3 : 2)
    }
    if (cause==='deload') {
      await v.reopen()
      const offer = v.core.getState().day.preview.deloadOffer
      assert.ok(offer)
      assert.equal((await v.send({type:'answerDeload',offer,accept:true})).type,'Ok')
    } else if (cause==='pain') {
      await v.send(begin(picks))
      await v.pain(assisted?'SHOULDER':'CHEST',2)
    } else if (cause==='absence') v.days(12+random(55))
    await v.start(picks)
    const reduced = cause!=='ordinary'
    let ceiling = target()
    if (reduced) assert.ok(ceiling!==null && ceiling<before[0], 'missing reduction '+i)
    else assert.equal(ceiling,before[0])
    const check = () => {
      const load = target()
      if (reduced) {
        assert.ok(load!==null && load<=ceiling, 'visit '+i+' seed '+seed+' '+load+' > '+ceiling)
        ceiling = load
      } else {
        assert.equal(v.active().preview.loadCeilings,undefined)
        if (assisted) {
          const work = v.active().records.filter(r=>!r.position.isWarmup)
          const expected = work.map(r=>r.loadGrams - (r.rating==='HARD' ? 5000 : 0))
          assert.equal(load,Math.min(before[0],...expected))
        } else assert.equal(load,before[v.active().position.setIndex])
      }
    }
    // Reopen before logging, across an absence boundary or a small clock correction.
    const rewind = cause==='absence' ? 60 : 1/1440
    v.days(-rewind)
    await v.reopen()
    check()
    v.days(rewind)
    await v.reopen()
    check()
    if (reduced) {
      await v.saved({type:'editSet',setId:prior.id,loadGrams:assisted?-5000:95000,reps:[8],rating:'OK'})
      await v.reopen()
      check()
    }
    const amount = () => (assisted?-1:1)*(3+random(11))*5000
    const log = async () => {
      const grams = amount()
      await v.work(grams,rating(),false)
      ceiling = Math.min(ceiling,grams)
      check()
    }
    await log()
    await v.saved({type:'undo',at:v.active().undoPosition})
    check()
    await v.reopen()
    check()
    await log()
    await v.send({type:'skip'})
    const set = v.active().records.at(-1)
    for (const grams of [amount(),assisted?0:90000]) {
      await v.saved({type:'editSet',setId:set.id,loadGrams:grams,reps:[8],rating:rating()})
      ceiling = Math.min(ceiling,grams)
      check()
    }
    if (cause!=='deload') {
      await log()
      await v.send({type:'skip'})
    }
    await v.saved({type:'deleteSet',setId:v.active().records.at(-1).id})
    check()
    const other = assisted ? 'lat_pulldown' : 'dumbbell_bench_press'
    for (const exerciseId of [other,id]) {
      await v.saved({type:'swap',at:v.active().position,exerciseId})
      await v.reopen()
      if (exerciseId===id) check()
      else if (cause!=='deload') assert.equal(v.active().target.reason.code,'START_ESTIMATE')
    }
    await v.finish()
    await v.close()
  }
})

test('work rests follow ratings and edits replace only the running deadline from its original start', async t => {
  let ms = Date.parse(now())
  const c = await createCore({port:await indexedDBPort('rated-rest'), transport:server().transport,
    autoSync:false, now:()=>new Date(ms).toISOString(), zone})
  t.after(()=>c.close())
  await setup(c)
  const active = () => c.getState().active
  const timer = () => c.getState().timer
  const save = async command => assert.equal((await c.dispatch(command)).type, 'Saved')
  while (active().position.isWarmup) {
    await save(entry(c))
    assert.equal(timer().totalSeconds,60)
    await c.dispatch({type:'skip'})
  }
  for (const [rating,seconds] of [['EASY',60],['OK',90],['HARD',120]]) {
    await save({...entry(c),rating})
    assert.equal(timer().totalSeconds,seconds)
    if (rating !== 'HARD') await c.dispatch({type:'skip'})
  }
  const start = ms
  const edit = (rating,index=-1) => save({type:'editSet',setId:active().records.at(index).id,loadGrams:20000,reps:[8],rating})
  ms += 15000
  await edit('EASY',-2)
  assert.equal(timer().totalSeconds,120)
  await edit('OK')
  assert.equal(Date.parse(timer().endsAt),start+90000)
  await edit('EASY')
  assert.equal(Date.parse(timer().endsAt),start+60000)
  ms += 50000
  await edit('HARD')
  assert.notEqual(timer().type,'Running')
})

test('cable step changes preserve off-grid work and floor ramp, carry, pain and absence suggestions', async t => {
  const v = await loadVisit(t,'cable-grid')
  const selection = [pick('LATS','lat_pulldown')]
  await v.start(selection)
  await v.work(35000)
  const gear = () => v.core.getState().equipment.find(g=>g.type==='lat_pulldown_station')
  const update = stepGrams => v.send({type:'updateEquipment',item:{...gear(),stepGrams}})
  for (const invalid of [0,-1,0.5,120001]) assert.equal((await update(invalid)).cause,'INVALID_INPUT')
  assert.equal((await update(4000)).type,'Ok')
  await v.reopen()
  assert.equal(gear().stepGrams,4000)
  assert.equal(v.active().records.at(-1).loadGrams,35000)
  assert.equal(v.active().target.loadGrams,32000)
  for (const [fromGrams,up,expected] of [[35000,true,36000],[35000,false,32000],[32000,true,36000],[32000,false,28000]]) {
    assert.equal((await v.send({type:'loadStep',equipmentId:gear().id,fromGrams,up})).grams,expected)
  }
  await v.finish()
  v.days(16)
  await v.send(begin(selection))
  assert.deepEqual(v.active().preview.warmup.ramp.map(s=>s.loadGrams),[8000,16000,20000])
  while(v.active().position.isWarmup) await v.work(v.active().target.loadGrams)
  assert.equal(v.active().target.loadGrams,28000)
  await v.work(27000)
  assert.equal(v.active().target.loadGrams,24000)
  await v.pain('SHOULDER',3)
  await v.start(selection)
  assert.equal(v.active().target.loadGrams,24000)
  assert.equal((await update(3125)).type,'Ok')
  assert.equal(v.active().target.loadGrams,21875)
})

for (const [muscle,original,exerciseId] of [
  ['UPPER_CHEST','smith_incline_press','incline_dumbbell_press'],
  ['SIDE_DELT','machine_lateral_raise','dumbbell_lateral_raise'],
]) test('preferred swap during warm-up and work: '+original+' to '+exerciseId, async t=>{
  const {transport} = server()
  const c = await connect(await indexedDBPort('prefer-'+muscle),transport)
  t.after(()=>c.close())
  await onboard(c)
  const current = () => c.getState().active
  const offer = async () => assert.ok((await c.dispatch(substitutes)).exercises.some(e=>e.id===exerciseId))
  const picks = [pick(muscle,original)]
  assert.equal((await c.dispatch(begin(picks))).type,'Started')
  assert.ok(current().position.isWarmup)
  await offer()
  await warm(c)
  assert.equal(current().position.isWarmup,false)
  await offer()
  await c.dispatch({type:'finish'})
  await c.dispatch(begin(picks))
  const at = current().position
  assert.ok(at.isWarmup)
  assert.equal((await c.dispatch({type:'swap',at,exerciseId})).type,'Saved')
  assert.equal(current().preview.warmup.slot.exercise.id,exerciseId)
  assert.equal(current().canPrefer,true)
  assert.equal((await c.dispatch({type:'preferSwap',at,exerciseId})).cause,'INVALID_INPUT')
  assert.equal((await c.dispatch({type:'preferSwap',at:current().position,exerciseId})).type,'Ok')
  assert.equal(current().canPrefer,false)
  await c.dispatch({type:'finish'})
  await c.dispatch({type:'save',step:{type:'TrainingStyle',bodyweight:true,clusters:false}})
  await sync(c)
  const peer = await connect(await indexedDBPort('preferred-peer-'+muscle),transport,73)
  t.after(()=>peer.close())
  await sync(peer)
  const chosen = () => peer.getState().day.preview.slots.some(s=>s.exercise.id===exerciseId)
  assert.equal(peer.getState().preferredLifts[muscle],exerciseId)
  assert.ok(chosen())
  const gear = peer.getState().equipment.find(e=>e.type==='dumbbell')
  await peer.dispatch({type:'updateEquipment',item:{...gear,available:false}})
  assert.ok(!chosen())
  await peer.dispatch({type:'updateEquipment',item:gear})
  assert.ok(chosen())
  await peer.dispatch({type:'setMuscleLevel',muscle,level:0})
  assert.ok(!chosen())
  await peer.dispatch({type:'setMuscleLevel',muscle,level:1})
  await peer.dispatch(begin([pick(muscle,exerciseId)]))
  await warm(peer)
  for (let i=0; i<2; i++) {
    assert.equal((await peer.dispatch(entry(peer))).type,'Saved')
    await peer.dispatch({type:'skip'})
  }
  await peer.dispatch({type:'finish'})
  assert.equal(peer.getState().muscles.find(m=>m.muscle===muscle).ready,false)
  assert.ok(!chosen())
  await peer.dispatch({type:'clearPreference',part:muscle})
  await sync(peer)
  await sync(c)
  assert.deepEqual(c.getState().preferredLifts,{})
})

test('optional weekly free day follows local midnight, syncs and still permits training',async t=>{
  const {transport}=server()
  let instant='2026-03-22T20:29:59Z'
  const port=await indexedDBPort('free-day')
  const c=await createCore({port,transport,autoSync:false,now:()=>instant,zone,deviceNumber:42})
  t.after(()=>c.close())
  await onboard(c)
  const set=day=>c.dispatch({type:'setFreeDay',day})
  const profile=async()=> (await port.load()).rows.find(r=>r.table==='ProfileRow').row
  const original=await profile()
  assert.equal(c.getState().freeDay,null)
  assert.equal((await set('MOON')).cause,'INVALID_INPUT')
  assert.deepEqual(await profile(),original)
  assert.equal((await set('MONDAY')).type,'Ok')
  assert.equal(c.getState().day.isFreeDay,false)
  instant='2026-03-22T20:30:00Z'
  await c.dispatch({type:'refresh'})
  assert.equal(c.getState().day.isFreeDay,true)
  const updated=await profile()
  assert.deepEqual({...updated,trainingStyle:original.trainingStyle},original)
  assert.equal(JSON.parse(updated.trainingStyle).visitPreferences.freeDay,'MONDAY')
  await sync(c)
  const peer=await connect(await indexedDBPort('rest-peer'),transport,73)
  t.after(()=>peer.close())
  await sync(peer)
  assert.equal(peer.getState().freeDay,'MONDAY')
  assert.equal((await c.dispatch(begin(null))).type,'Started')
  await c.dispatch({type:'finish'})
  await set(null)
  assert.equal(c.getState().day.isFreeDay,false)
  await sync(c)
  await sync(peer)
  assert.equal(peer.getState().freeDay,null)
})

test('backup restores web preferences together without a schedule or new schema', async t=>{
  const port=await indexedDBPort('visit-backup')
  const c=await connect(port,server().transport)
  t.after(()=>c.close())
  await onboard(c)
  await c.dispatch(begin([pick('SIDE_DELT','machine_lateral_raise')]))
  const exerciseId='dumbbell_lateral_raise'
  const at=()=>c.getState().active.position
  assert.equal((await c.dispatch({type:'swap',at:at(),exerciseId})).type,'Saved')
  assert.equal((await c.dispatch({type:'preferSwap',at:at(),exerciseId})).type,'Ok')
  await c.dispatch({type:'finish'})
  await c.dispatch({type:'setFreeDay',day:'MONDAY'})
  await c.dispatch({type:'save',step:{type:'TrainingStyle',bodyweight:false,clusters:false}})
  const file=snapshot((await port.load()).rows,now())
  const fresh=await connect(await indexedDBPort('visit-restore'),server().transport)
  t.after(()=>fresh.close())
  await sync(fresh)
  assert.equal((await inspect(fresh,file)).type,'Valid')
  assert.equal((await restore(fresh)).type,'Restored')
  assert.equal(fresh.getState().freeDay,'MONDAY')
  assert.deepEqual(fresh.getState().preferredLifts,{SIDE_DELT:exerciseId})
  assert.equal(fresh.getState().onboarding.style.bodyweight,false)
  assert.ok(!('schedule' in fresh.getState().onboarding))
})

test('unrated web work is refused and the plan estimate follows a running edit', async t=>{
  const port=await indexedDBPort('no-effort')
  const c=await connect(port,server().transport)
  t.after(()=>c.close())
  await onboard(c)
  await c.dispatch(begin(press))
  await warm(c)
  const estimate=()=>c.getState().active.preview.durationMinutes.split('..').map(Number)
  const before=estimate()
  const saved=await port.load()
  const {rating,...missing}=entry(c)
  for (const command of [missing,{...missing,rating:null}]) {
    assert.equal((await c.dispatch(command)).cause,'INVALID_INPUT')
    assert.deepEqual(await port.load(),saved)
  }
  assert.equal((await c.dispatch({...missing,rating:'OK'})).type,'Saved')
  const record=c.getState().active.records.at(-1)
  assert.equal(record.rating,'OK')
  assert.deepEqual(estimate(),before)
  const edit=rating=>c.dispatch({type:'editSet',setId:record.id,loadGrams:20000,reps:[8],rating})
  await edit('EASY')
  const easy=estimate()
  assert.equal(c.getState().timer.totalSeconds,60)
  await edit('HARD')
  assert.deepEqual(estimate(),easy.map(n=>n+1))
  assert.equal(c.getState().timer.totalSeconds,120)
})

const latPicks = [pick('LATS','lat_pulldown')]
async function latStep(v, stepGrams) {
  const gear = v.core.getState().equipment.find(g=>g.type==='lat_pulldown_station')
  assert.equal((await v.send({type:'updateEquipment',item:{...gear,stepGrams}})).type,'Ok')
}
for (const [step,expected] of [[4000,24000],[3700,22200],[100,24500],[5000,20000]]) {
  test('review 1: pain plus sixty days on step '+step, async t=>{
    const v = await loadVisit(t,'joint-limit-'+step)
    await v.start(latPicks)
    for (let i=0;i<3;i++) await v.work(35000)
    await v.finish()
    v.days(2)
    await v.send(begin(latPicks))
    await v.pain('SHOULDER',60)
    await latStep(v,step)
    await v.send(planDay(latPicks))
    const ramp = v.core.getState().day.preview.warmup.ramp
    assert.ok(ramp.every(s=>s.loadGrams==null || s.loadGrams<expected))
    await v.start(latPicks)
    assert.equal(v.active().target.loadGrams,expected)
    assert.equal(v.active().preview.loadCeilings.lat_pulldown,24500)
    await v.reopen()
    assert.equal(v.active().target.loadGrams,expected)
  })
}

test('review 1: accepted deload cannot override a longer absence', async t=>{
  const v = await loadVisit(t,'deload-absence')
  for (let visit=0;visit<18;visit++) {
    await v.start(latPicks)
    while (v.active().position) await v.work(35000)
    await v.finish()
    v.days(visit%3===2 ? 3 : 2)
  }
  await v.reopen()
  const offer = v.core.getState().day.preview.deloadOffer
  assert.ok(offer)
  assert.equal((await v.send({type:'answerDeload',offer,accept:true})).type,'Ok')
  v.days(60)
  await latStep(v,4000)
  await v.start(latPicks)
  assert.equal(v.active().target.loadGrams,24000)
  assert.equal(v.active().preview.loadCeilings.lat_pulldown,24500)
})

for (const path of ['cards','list','swap','pain','keep']) test('review 2: recovering helper on '+path,async t=>{
  const v = await loadVisit(t,'recover-'+path)
  await v.start([pick('REAR_DELT','face_pull')])
  await v.work(10000)
  await v.work(10000)
  await v.finish()
  v.days(path==='keep'?2:1)
  if (path==='cards') for (const gear of v.core.getState().equipment.filter(g=>['dumbbell','t_bar_row_machine'].includes(g.type)))
    await v.send({type:'updateEquipment',item:{...gear,available:false}})
  const row = [pick('UPPER_BACK','seated_cable_row')]
  await v.send(planDay(row))
  const exerciseId = 'face_pull'
  if (path==='cards') {
    const group = v.core.getState().day.muscles.find(m=>m.muscle==='UPPER_BACK')
    assert.ok(!group.suggestions.some(s=>s.exerciseId===exerciseId))
    // The owner may explicitly pick yesterday's muscle with the existing warning.
    return v.start([pick('REAR_DELT',exerciseId)])
  }
  await v.send(begin(row))
  const at = ()=>v.active().position
  if (path==='keep') {
    await v.saved({type:'swap',at:at(),exerciseId})
    v.days(-1)
    await v.send({type:'refresh'})
    assert.equal(v.active().canPrefer,false)
    assert.notEqual((await v.send({type:'preferSwap',at:at(),exerciseId})).type,'Ok')
  } else if (path==='swap') {
    assert.notEqual((await v.send({type:'swap',at:at(),exerciseId})).type,'Saved')
  } else {
    const result = await v.send(path==='pain' ? painAt(v.core,'SHOULDER') : substitutes)
    assert.ok(!result.exercises.some(e=>e.id===exerciseId))
  }
})

for (const sets of [15,16]) test('review 3: swap charges the whole week including '+sets+' triceps sets',async t=>{
  const v = await loadVisit(t,'week-cap-'+sets)
  for (const n of [6,6,sets-12]) {
    await v.start([pick('TRICEPS','rope_triceps_pushdown','overhead_cable_triceps_extension')])
    for (let i=0;i<n;i++) await v.work(15000)
    await v.finish()
    v.days(n===6?2:1)
  }
  const exerciseId = 'machine_shoulder_press'
  const row = [pick('FRONT_DELT','cable_front_raise')]
  await v.send(planDay(row))
  const day = v.core.getState().day
  const cards = day.muscles.find(m=>m.muscle==='FRONT_DELT').suggestions
  assert.ok(!cards.some(s=>s.exerciseId===exerciseId))
  await v.send(begin(row))
  const options = (await v.send(substitutes)).exercises
  assert.equal(options.some(e=>e.id===exerciseId),sets===15)
  const result = await v.send({type:'swap',at:v.active().position,exerciseId})
  assert.equal(result.type==='Saved',sets===15)
  if (sets===15) assert.equal(v.active().currentSlot.plannedSets,2)
})

test('review 4: kept fly and disabled upper chest preserve the shown order and ramp',async t=>{
  const v = await loadVisit(t,'preview-kept')
  const exerciseId = 'pec_deck_fly'
  await v.send(begin(press))
  await v.saved({type:'swap',at:v.active().position,exerciseId})
  assert.equal((await v.send({type:'preferSwap',at:v.active().position,exerciseId})).type,'Ok')
  await warm(v.core)
  await v.work(15000)
  await v.work(15000)
  await v.finish()
  v.days(3)
  await v.send({type:'setMuscleLevel',muscle:'UPPER_CHEST',level:0})
  await v.send({...planDay(null),focus:'PUSH'})
  const day = v.core.getState().day
  const picks = day.muscles.filter(m=>m.picked.length).map(m=>pick(m.muscle,...m.picked))
  assert.equal((await v.send(begin(picks))).type,'Started')
  assert.deepEqual(v.active().preview.slots,day.preview.slots)
  assert.deepEqual(v.active().preview.warmup,day.preview.warmup)
  assert.equal(v.active().preview.durationMinutes,day.preview.durationMinutes)
})

test('review 4: automatic preview matches start across splits and changing histories',async t=>{
  const v = await loadVisit(t,'preview-history')
  const exerciseId = 'dumbbell_lateral_raise'
  await v.send(begin([pick('SIDE_DELT','machine_lateral_raise')]))
  await v.saved({type:'swap',at:v.active().position,exerciseId})
  assert.equal((await v.send({type:'preferSwap',at:v.active().position,exerciseId})).type,'Ok')
  await v.finish()
  for (let round=0;round<4;round++) {
    await v.send({type:'setMuscleLevel',muscle:'UPPER_CHEST',level:round%2?0:1})
    for (const focus of [null,'PUSH','PULL','KNEE_AND_BACK','SHOULDERS_ARMS','FULL_UPPER']) {
      v.days(1+round%3)
      await v.send({...planDay(null),focus})
      const {preview,muscles} = v.core.getState().day
      const picks = muscles.filter(m=>m.picked.length).map(m=>pick(m.muscle,...m.picked))
      assert.equal((await v.send(begin(picks))).type,'Started')
      const started = v.active().preview
      assert.deepEqual(started.slots,preview.slots)
      assert.deepEqual(started.warmup,preview.warmup)
      assert.equal(started.durationMinutes,preview.durationMinutes)
      await warm(v.core)
      for (let i=0;i<3 && v.active().position;i++) await v.work(v.active().target.loadGrams??5000)
      await v.finish()
    }
  }
})

for (const [load,step,expected] of [[35000,4000,32000],[5000,10000,null]]) {
  test('review 5: grid floor before progression '+step,async t=>{
    const v = await loadVisit(t,'floor-first-'+step)
    async function success(grams) {
      await v.start(latPicks)
      while (v.active().position) { await v.saved({...entry(v.core),loadGrams:grams,reps:15}); await v.send({type:'skip'}) }
      await v.finish()
      v.days(2)
    }
    await success(load)
    if (load!==5000) await success(load)
    await latStep(v,step)
    await v.start(latPicks)
    assert.equal(v.active().target.loadGrams,expected)
    if (expected===null) {
      assert.equal(v.active().target.reason.code,'START_TOO_HEAVY')
      return
    }
    while (v.active().position) { await v.saved({...entry(v.core),loadGrams:expected,reps:15}); await v.send({type:'skip'}) }
    await v.finish()
    v.days(2)
    await success(expected)
    await v.start(latPicks)
    assert.equal(v.active().target.loadGrams,36000)
  })
}

test('review 6: swapping the upcoming lift retains the preceding rest and undo',async t=>{
  const v = await loadVisit(t,'keep-running-rest')
  await v.start([pick('UPPER_CHEST','smith_incline_press'),pick('SIDE_DELT','machine_lateral_raise')])
  await v.work(15000)
  await v.work(15000)
  await v.work(15000,'HARD',false)
  const {timer,undoPosition,position} = v.active()
  assert.equal(timer.totalSeconds,120)
  await v.saved({type:'swap',at:position,exerciseId:'dumbbell_lateral_raise'})
  await v.reopen()
  assert.deepEqual(v.active().timer,timer)
  assert.deepEqual(v.active().undoPosition,undoPosition)
  await v.saved({type:'undo',at:undoPosition})
  assert.deepEqual(v.active().position,undoPosition)
  assert.equal(v.active().timer.type,'Idle')
  await v.work(15000)
  assert.equal(v.active().currentSlot.exercise.id,'dumbbell_lateral_raise')
})

test('review 7: unknown preference keys cannot erase valid siblings on a style save',async t=>{
  const port = await indexedDBPort('pref-unknown')
  const c = await connect(port,server().transport)
  t.after(()=>c.close())
  await onboard(c)
  const rows = (await port.load()).rows
  const row = rows.find(r=>r.table==='ProfileRow').row
  const preferredLifts = {SIDE_DELT:'dumbbell_lateral_raise'}
  for (const freeDay of ['MONDAY','FUNDAY']) {
    const visitPreferences = {freeDay,preferredLifts:{UNKNOWN:'unknown',...preferredLifts}}
    row.trainingStyle = JSON.stringify({...JSON.parse(row.trainingStyle),visitPreferences})
    const fresh = await connect(await indexedDBPort("fresh-"+freeDay),server().transport)
    t.after(()=>fresh.close())
    await sync(fresh)
    assert.equal((await inspect(fresh,snapshot(rows,now()))).type,'Valid')
    assert.equal((await restore(fresh)).type,'Restored')
    assert.equal((await fresh.dispatch({type:'save',step:{type:'TrainingStyle',bodyweight:false,clusters:false}})).type,'Ok')
    assert.equal(fresh.getState().freeDay,freeDay==='MONDAY'?freeDay:null)
    assert.deepEqual(fresh.getState().preferredLifts,preferredLifts)
  }
})

test('seeded web swaps recheck gear, health, recovery and both weekly budgets',async t=>{
  const v = await loadVisit(t,'seeded-swap')
  let seed = 110725
  const random = n => ((seed = (Math.imul(seed,1664525)+1013904223) >>> 0) % n)
  const sample = xs => xs[random(xs.length)]
  const state = () => v.core.getState()
  const original = state().equipment
  const stations = ['cable','lat_pulldown_station','chest_machine','smith',
    'seated_cable_row_station','lateral_raise_machine','dumbbell']
  const tags = [...new Set(Object.values(state().catalog).flatMap(c=>c.exercise.tags))]
  const history = []
  let day = 0, blocked = 0, refused = 0, accepted = 0
  for (let trial=0;trial<42;trial++) {
    const gap = sample([1,1,1,2,3,14])
    day += gap
    v.days(gap)
    const health = structuredClone(answers)
    if (random(3)===0) {
      const entries = sample([health.redFlags,health.conditions])
      entries[sample(Object.keys(entries))] = sample(['UNKNOWN','YES'])
    }
    const excluded = tags.filter(()=>random(8)===0)
    const items = original.map(g=>({...g,available:random(6)!==0,
      stepGrams:stations.includes(g.type)?sample([100,3700,4000,5000,10000]):g.stepGrams}))
    for (const command of [{type:'updateHealth',answers:health},limits(excluded),
      {type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}}])
      assert.equal((await v.send(command)).type,'Ok')
    const s = state()
    if (s.gate.type!=='Open') {
      blocked++
      assert.ok(!s.day)
      assert.notEqual((await v.send(begin(null))).type,'Started')
      continue
    }
    const muscles = new Map(s.muscles.map(m=>[m.muscle,m]))
    const allowed = e => !e.careful && !e.tags.some(tag=>tag==='FLOOR_CONTACT'||excluded.includes(tag)) &&
      e.requiredEquipmentTypes.every(type=>items.some(g=>g.type===type && g.available)) &&
      muscles.get(e.muscle).ready && muscles.get(e.muscle).level>0 && muscles.get(e.muscle).exerciseIds.includes(e.id)
    function fits(slots) {
      const count = Object.fromEntries(s.muscles.map(m=>[m.muscle,m.weekHalfSets]))
      let total = history.filter(d=>d>day-7).length
      for (const {exercise,plannedSets} of slots) {
        count[exercise.muscle] += 2*plannedSets
        for (const helper of exercise.helpers) count[helper] += plannedSets
        total += plannedSets
      }
      return total<=110 && Math.max(...Object.values(count))<=32
    }
    const slots = s.day.preview.slots
    for (const group of s.day.muscles) for (const card of group.suggestions)
      assert.ok(allowed(s.catalog[card.exerciseId].exercise),card.exerciseId)
    if (!slots.length) continue
    assert.equal((await v.send(begin(null))).type,'Started')
    const slotOrder = random(slots.length)
    for (let i=0;i<slotOrder;i++) await v.saved({type:'skipSlot',at:v.active().position})
    const options = (await v.send({...substitutes,slotOrder})).exercises
    for (const exercise of options) {
      assert.ok(allowed(exercise),exercise.id)
      assert.ok(fits(slots.map((slot,i)=>i===slotOrder?{exercise,plannedSets:2}:slot)),exercise.id)
    }
    const forbidden = Object.values(s.catalog).map(c=>c.exercise).filter(e=>!allowed(e))
    const attempt = options.length && random(3)!==0 ? sample(options) : sample(forbidden)
    const result = await v.send({type:'swap',at:v.active().position,exerciseId:attempt.id})
    assert.equal(result.type==='Saved',options.some(e=>e.id===attempt.id))
    if (result.type==='Saved') {
      accepted++
      const slot = v.active().currentSlot
      assert.equal(slot.exercise.id,attempt.id)
      assert.ok(allowed(slot.exercise) && slot.plannedSets>=2)
      assert.ok(fits(v.active().preview.slots))
    } else refused++
    for (let left=3+random(9);left>0 && v.active().position;left--) {
      const {position,target} = v.active()
      await v.work(target.loadGrams??5000,sample(['OK','EASY','HARD']))
      if (!position.isWarmup) history.push(day)
    }
    await v.finish()
  }
  assert.ok(blocked && accepted && refused)
})

test('a stale recovery offer is checked again on acceptance',async t=>{
  const v = await loadVisit(t,'stale-recovery')
  const exerciseId = 'face_pull'
  await v.start([pick('REAR_DELT',exerciseId)])
  await v.work(10000)
  await v.work(10000)
  await v.finish()
  v.days(2)
  const row = [pick('UPPER_BACK','seated_cable_row')]
  assert.equal((await v.send(begin(row))).type,'Started')
  assert.ok((await v.send(substitutes)).exercises.some(e=>e.id===exerciseId))
  // The clock is corrected while the swap sheet is open.
  const at = v.active().position
  v.days(-1)
  assert.notEqual((await v.send({type:'swap',at,exerciseId})).type,'Saved')
  assert.equal(v.active().currentSlot.exercise.id,'seated_cable_row')
})

test('a return below a positive stack minimum explains the blank working load',async t=>{
  const v = await loadVisit(t,'return-below-stack-min')
  await v.start(latPicks)
  await v.work(5000)
  await v.finish()
  v.days(60)
  const station = v.core.getState().equipment.find(g=>g.type==='lat_pulldown_station')
  assert.equal((await v.send({type:'updateEquipment',item:{...station,minGrams:5000}})).type,'Ok')
  await v.start(latPicks)
  assert.equal(v.active().target.loadGrams,null)
  assert.equal(v.active().target.reason.code,'START_TOO_HEAVY')
})

test('the web grid caps even an easy calibration when gear changes between sets',async t=>{
  const v = await loadVisit(t,'easy-visit-grid')
  await v.start(latPicks)
  assert.equal(v.active().target.reason.code,'START_ESTIMATE')
  await v.work(15000,'EASY')
  await latStep(v,4000)
  await v.reopen()
  assert.equal(v.active().target.loadGrams,12000)
  assert.equal(v.active().records.at(-1).loadGrams,15000)
})

for (const id of ['lat_pulldown','assisted_pull_up','pull_up']) {
  test('visit limit through grid and record changes: '+id, async t=>{
    const steps = [100,3700,4000,5000,10000]
    const trials = Number(process.env.RETURN_TRIALS ?? steps.length)
    assert.ok(Number.isInteger(trials) && trials>=steps.length)
    const assist = id==='assisted_pull_up', stack = id==='lat_pulldown'
    let seed = 130711
    const random = n => ((seed = (Math.imul(seed,1664525)+1013904223) >>> 0) % n)
    for (let i=0;i<trials;i++) {
      const v = await loadVisit(t,'raw-'+id+'-'+i)
      const s = v.core.getState()
      const station = s.equipment.find(g=>g.type===s.catalog[id].exercise.equipmentType)
      const grid = async stepGrams=>{
        const minGrams = assist ? -Math.floor(120000/stepGrams)*stepGrams : 0
        assert.equal((await v.send({type:'updateEquipment',item:{...station,stepGrams,minGrams}})).type,'Ok')
      }
      const step = steps[i%steps.length]
      const days = [14,28,60][random(3)]
      const percent = days===14?10:days===28?20:30
      const grams = step*(stack?1+random(2):assist?-1-random(4):3+random(3))
      let limit = stack ? grams*(100-percent)/100 : grams-step*percent/5
      if (id==='pull_up') limit = Math.max(0,limit)
      const picks = [pick('LATS',id)]
      await grid(step)
      await v.start(picks)
      while (v.active().position) await v.work(grams)
      await v.finish()
      v.days(days)
      assert.equal((await v.send(begin(picks))).type,'Started')
      const stored = () => v.active().preview.loadCeilings[id]
      assert.equal(stored(),limit)
      const check = () => {
        const {target} = v.active()
        assert.ok(stored()<=limit,id+' raised limit at '+i)
        limit = stored()
        assert.ok(target.loadGrams===null || target.loadGrams<=limit,id+' exceeded limit at '+i)
        if (stack) {
          const g = v.core.getState().equipment.find(g=>g.id===station.id)
          assert.equal(target.loadGrams,Math.floor(limit/g.stepGrams)*g.stepGrams||null)
          if (target.loadGrams===null) assert.equal(target.reason.code,'START_TOO_HEAVY')
        }
      }
      v.days(-1/1440)
      await v.reopen()
      while (v.active().position.isWarmup) await v.work(v.active().target.loadGrams??0)
      check()
      for (let index=1;index<3;index++) {
        const manual = assist?0:grams+step
        await v.work(manual,'OK',false)
        check()
        await v.saved({type:'undo',at:v.active().undoPosition})
        check()
        await v.work(manual,'OK')
        const set = v.active().records.at(-1)
        assert.equal(set.loadGrams,manual)
        await v.saved({type:'editSet',setId:set.id,loadGrams:grams,reps:[9],rating:'OK'})
        check()
        await grid(steps[(i+index)%steps.length])
        await v.reopen()
        check()
        for (const exerciseId of ['one_arm_dumbbell_row',id])
          await v.saved({type:'swap',at:v.active().position,exerciseId})
        check()
      }
      await v.close()
    }
  })
}

// Exercise the same commands as a phone, including the real four-visit offer.
async function acceptCycle(v, id, grams) {
  let prior
  for (let day = 0; day < 4; day++) {
    await v.start([pick('LATS',id),pick('SIDE_DELT','machine_lateral_raise'),pick('UPPER_CHEST','smith_incline_press')])
    while (v.active().position) {
      const loadGrams = v.active().currentSlot.exercise.id === id ? grams : 10000
      await v.saved({...entry(v.core),loadGrams,rating:'HARD',reps:day===3 ? 8 : 12})
      await v.send({type:'skip'})
    }
    if (day===2) prior = v.active().records.find(r=>!r.position.isWarmup && r.exerciseId===id).id
    await v.finish()
    v.days(2)
  }
  await v.reopen()
  const offer = v.core.getState().day.preview.deloadOffer
  assert.equal(offer.cause,'HARD_SETS_AND_REGRESSIONS')
  assert.equal((await v.send({type:'answerDeload',offer,accept:true})).type,'Ok')
  return prior
}

test('return uses the lightest actual work in the incomplete execution before the ramp', async t=>{
  const v = await loadVisit(t,'incomplete-cycle')
  const id = 'lat_pulldown'
  const setId = await acceptCycle(v,id,35000)
  await v.start([pick('LATS','one_arm_dumbbell_row')])
  await v.work(10000)
  await v.saved({type:'swap',at:v.active().position,exerciseId:id})
  assert.equal(v.active().position.setIndex,1)
  await v.work(5000,'HARD')
  await v.finish()
  v.days(2)
  await v.reopen()
  await sync(v.core)
  await v.saved({type:'editSet',setId,rating:'PAIN',area:'SHOULDER',noteFa:null})
  await v.reopen()
  assert.equal((await v.send({type:'answerStillInPain',exerciseId:id,yes:false})).type,'Ok')
  assert.equal((await v.send(begin(latPicks))).type,'Started')
  assert.ok(v.active().preview.warmup.ramp.every(r=>r.loadGrams===null))
  assert.equal(v.active().preview.loadCeilings[id],4500)
  await warm(v.core)
  assert.equal(v.active().target.loadGrams,null)
  await v.work(35000,'EASY')
  await v.reopen()
  assert.equal(v.active().target.loadGrams,null)
  await latStep(v,100)
  assert.equal(v.active().target.loadGrams,4500)
})

for (const scenario of ['unknown','below range','below range with cycle']) {
  test('blocked return through clock correction, swap, undo and edit: '+scenario, async t=>{
    const v = await loadVisit(t,'blocked-'+scenario)
    const id = scenario==='unknown' ? 'lat_pulldown' : 'pull_up'
    const picks = [pick('LATS',id)]
    if (scenario==='unknown') {
      await v.send(begin(picks))
      await v.pain('SHOULDER',2)
    } else {
      if (scenario.endsWith('cycle')) await acceptCycle(v,id,15000)
      await v.start(picks)
      while (v.active().position) await v.work(-5000,'HARD')
      await v.finish()
      v.days(60)
      await v.reopen()
    }
    assert.equal((await v.send(begin(picks))).type,'Started')
    assert.ok(v.active().preview.warmup.ramp.every(r=>r.loadGrams===null))
    await warm(v.core)
    const numeric = v.active().preview.loadCeilings?.[id]
    if (scenario.endsWith('cycle')) assert.ok(numeric!=null && numeric<15000)
    const blank = () => assert.equal(v.active().target.loadGrams,null)
    blank()
    v.days(scenario==='unknown' ? -1/1440 : -57)
    await v.reopen()
    blank()
    for (const exerciseId of ['one_arm_dumbbell_row',id]) {
      await v.saved({type:'swap',at:v.active().position,exerciseId})
      await v.reopen()
    }
    blank()
    await v.work(20000,'OK',false)
    const limit = Math.min(20000,numeric ?? Infinity)
    assert.equal(v.active().preview.loadCeilings[id],limit)
    assert.equal(v.active().target.loadGrams,limit)
    await v.saved({type:'undo',at:v.active().undoPosition})
    await v.reopen()
    blank()
    await v.work(10000)
    await v.saved({type:'editSet',setId:v.active().records.at(-1).id,loadGrams:35000,reps:[10],rating:'EASY'})
    await v.reopen()
    assert.equal(v.active().preview.loadCeilings[id],Math.min(limit,10000))
    assert.equal(v.active().target.loadGrams,Math.min(limit,10000))
  })
}

for (const grams of [-15000,-17500]) test('an off-grid HARD entry cannot save an assistance limit: '+grams,async t=>{
  const v = await loadVisit(t,'temporary-'+grams)
  const id = 'assisted_pull_up'
  await v.start([pick('LATS',id)])
  await v.work(grams,'HARD',false)
  if (grams===-15000) {
    const gear=v.core.getState().equipment.find(g=>g.type==='assisted_pullup_machine')
    assert.equal((await v.send({type:'updateEquipment',item:{...gear,stepGrams:10000}})).type,'Ok')
  }
  await v.reopen()
  assert.equal(v.active().target.loadGrams,-20000)
  assert.equal(v.active().preview.loadCeilings?.[id],undefined)
  await v.saved({type:'editSet',setId:v.active().records.at(-1).id,loadGrams:-10000,reps:[10],rating:'EASY'})
  await v.reopen()
  assert.equal(v.active().target.loadGrams,-10000)
  assert.equal(v.active().preview.loadCeilings?.[id],undefined)
})

test('correcting the only historical band set cannot unblock a visit before its first entry',async t=>{
  const v = await loadVisit(t,'corrected-band')
  const id = 'pull_up', picks = [pick('LATS',id)]
  await v.start(picks)
  await v.work(-5000)
  const setId = v.active().records.at(-1).id
  await v.finish()
  v.days(60)
  await v.reopen()
  await v.start(picks)
  assert.equal(v.active().target.loadGrams,null)
  await v.saved({type:'editSet',setId,loadGrams:30000,reps:[10],rating:'HARD'})
  await v.reopen()
  assert.equal(v.active().target.loadGrams,null)
  assert.equal(v.active().preview.loadCeilings[id],0)
  await v.work(10000,'EASY',false)
  assert.equal(v.active().target.loadGrams,0)
  await v.saved({type:'undo',at:v.active().undoPosition})
  await v.reopen()
  assert.equal(v.active().target.loadGrams,null)
})

test('upper chest defaults apply to automatic, focused, short and added visits without saving a choice',async t=>{
  const v = await loadVisit(t,'upper-default')
  const port = await indexedDBPort('upper-default')
  t.after(()=>port.close())
  const state = () => v.core.getState()
  const muscle = 'UPPER_CHEST', id = 'incline_dumbbell_press'
  const profile = async () => (await port.load()).rows.find(r=>r.table==='ProfileRow').row
  const before = await profile()
  for (const variant of ['FULL','SHORT']) for (const focus of [null,'PUSH','SHOULDERS_ARMS','FULL_UPPER']) {
    assert.equal((await v.send({...planDay(null,variant),focus})).type,'Ok')
    const {preview,muscles} = state().day
    assert.equal(preview.slots[0].exercise.id,id)
    assert.equal(muscles.find(m=>m.muscle===muscle).suggestions[0].exerciseId,id)
    const picks = muscles.filter(m=>m.picked.length).map(m=>pick(m.muscle,...m.picked))
    assert.equal((await v.send({...begin(picks),variant})).type,'Started')
    assert.deepEqual(v.active().preview.slots,preview.slots)
    assert.deepEqual(v.active().preview.warmup,preview.warmup)
    assert.equal(v.active().preview.durationMinutes,preview.durationMinutes)
    await v.finish()
    v.days(2)
  }
  const first = state().muscles.find(m=>m.muscle===muscle).exerciseIds[0]
  assert.equal(first,id)
  const added = [...latPicks,pick(muscle,first)]
  assert.equal((await v.send(planDay(added))).type,'Ok')
  const preview = state().day.preview
  assert.equal(preview.slots[0].exercise.id,id)
  assert.equal((await v.send(begin(added))).type,'Started')
  assert.deepEqual(v.active().preview.slots,preview.slots)
  assert.deepEqual(state().preferredLifts,{})
  assert.deepEqual(await profile(),before)
})

test('upper chest keeps a Smith swap through reload and clears back to dumbbells',async t=>{
  const v = await loadVisit(t,'upper-keep')
  const state = () => v.core.getState()
  const part = 'UPPER_CHEST', exerciseId = 'smith_incline_press'
  const order = () => state().muscles.find(m=>m.muscle===part).exerciseIds
  const expected = order().filter(id=>id!=='incline_dumbbell_press')
  assert.equal((await v.send(begin(null))).type,'Started')
  assert.equal(v.active().currentSlot.exercise.id,'incline_dumbbell_press')
  const swaps = (await v.send(substitutes)).exercises.map(e=>e.id)
  assert.deepEqual(swaps.sort(),expected.sort())
  assert.ok(swaps.includes(exerciseId) && swaps.includes('low_to_high_cable_fly'))
  assert.ok(!swaps.includes('incline_dumbbell_fly'))
  await v.saved({type:'swap',at:v.active().position,exerciseId})
  assert.equal((await v.send({type:'preferSwap',at:v.active().position,exerciseId})).type,'Ok')
  await v.finish()
  await v.reopen()
  assert.deepEqual(state().preferredLifts,{[part]:exerciseId})
  assert.equal(state().day.preview.slots[0].exercise.id,exerciseId)
  assert.equal(order()[0],exerciseId)
  assert.equal((await v.send({type:'clearPreference',part})).type,'Ok')
  await v.reopen()
  assert.deepEqual(state().preferredLifts,{})
  assert.equal(order()[0],'incline_dumbbell_press')
  assert.equal(state().day.preview.slots[0].exercise.id,'incline_dumbbell_press')
})

const shoulders = [
  ['FRONT_DELT','seated_dumbbell_shoulder_press','machine_shoulder_press'],
  ['SIDE_DELT','dumbbell_lateral_raise','machine_lateral_raise'],
]
test('shoulder tools in automatic, focused, short and added visits match the start',async t=>{
  const v = await loadVisit(t,'shoulder-default')
  const port = await indexedDBPort('shoulder-default')
  t.after(()=>port.close())
  const profile = async () => (await port.load()).rows.find(r=>r.table==='ProfileRow').row
  const before = await profile()
  const state = () => v.core.getState()
  const choices = part => state().muscles.find(m=>m.muscle===part).exerciseIds
  assert.deepEqual(choices('SIDE_DELT'),['dumbbell_lateral_raise','cable_lateral_raise','machine_lateral_raise'])
  assert.deepEqual(choices('FRONT_DELT').slice(0,3),
    ['seated_dumbbell_shoulder_press','cable_front_raise','dumbbell_front_raise'])
  const added = shoulders.map(([part])=>pick(part,choices(part)[0]))
  for (const variant of ['FULL','SHORT']) {
    const seen = new Set()
    for (const focus of [null,'PUSH','SHOULDERS_ARMS','FULL_UPPER','CUSTOM']) {
      const command = focus==='CUSTOM' ? planDay(added,variant) : {...planDay(null,variant),focus}
      assert.equal((await v.send(command)).type,'Ok')
      const {preview,muscles} = state().day
      for (const [part,id] of shoulders) {
        const slot = preview.slots.find(s=>s.exercise.muscle===part)
        if (focus==='CUSTOM' || (!focus && variant==='FULL')) assert.ok(slot)
        if (!slot) continue
        if (focus!=='CUSTOM') seen.add(part)
        assert.equal(slot.exercise.id,id)
        assert.equal(muscles.find(m=>m.muscle===part).suggestions[0].exerciseId,id)
      }
      const picks = muscles.filter(m=>m.picked.length).map(m=>pick(m.muscle,...m.picked))
      assert.equal((await v.send({...begin(picks),variant})).type,'Started')
      assert.deepEqual(v.active().preview.slots,preview.slots)
      assert.deepEqual(v.active().preview.warmup,preview.warmup)
      assert.equal(v.active().preview.durationMinutes,preview.durationMinutes)
      await v.finish()
      v.days(2)
    }
    assert.equal(seen.size,2)
  }
  assert.deepEqual(state().preferredLifts,{})
  assert.deepEqual(await profile(),before)
})

for (const [part,id,exerciseId] of shoulders) test('shoulder tools yield to a kept machine and return after clear: '+part,async t=>{
  const v = await loadVisit(t,'shoulder-keep-'+part)
  const state = () => v.core.getState()
  const options = () => state().muscles.find(m=>m.muscle===part).exerciseIds
  const chosen = () => state().day.preview.slots.find(s=>s.exercise.muscle===part).exercise.id
  const expected = options().filter(x=>x!==id)
  assert.equal((await v.send(begin([pick(part,id)]))).type,'Started')
  assert.ok(v.active().position.isWarmup)
  const offers = (await v.send(substitutes)).exercises.map(e=>e.id)
  assert.ok(offers.includes(exerciseId))
  assert.deepEqual(offers.sort(),expected.sort())
  await v.saved({type:'swap',at:v.active().position,exerciseId})
  assert.equal((await v.send({type:'preferSwap',at:v.active().position,exerciseId})).type,'Ok')
  await v.finish()
  await v.reopen()
  assert.deepEqual(state().preferredLifts,{[part]:exerciseId})
  assert.equal(chosen(),exerciseId)
  assert.equal(options()[0],exerciseId)
  const gear = state().equipment.find(g=>g.type===state().catalog[exerciseId].exercise.equipmentType)
  await v.send({type:'updateEquipment',item:{...gear,available:false}})
  assert.equal(chosen(),id)
  await v.send({type:'updateEquipment',item:gear})
  assert.equal(chosen(),exerciseId)
  assert.equal((await v.send({type:'clearPreference',part})).type,'Ok')
  await v.reopen()
  assert.deepEqual(state().preferredLifts,{})
  assert.equal(options()[0],id)
  assert.equal(chosen(),id)
})
