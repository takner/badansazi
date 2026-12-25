import assert from 'node:assert/strict'
import { test } from 'node:test'
import { schema } from '../dist/database.js'
import { batch, fixture, set, tx } from './helpers.mjs'

test('two devices, active handoff, offline history, idempotent replay, receipt order, tombstones, export', async t => {
  const { http, login, sync, db } = await fixture(t)
  const a = await login(), b = await login()
  const active = { table: 'ActiveCursor', key: '1', row: { id: 1, sessionId: 1, awaitingPain: 0 } }
  const parent = { table: 'Workout', key: '1', row: { id: 1, startedAt: '2026-01-01T00:00:00Z',
    type: 'MUSCLE_DAY', variant: 'SHORT', status: 'ACTIVE', plan: '{}', plannedWorkSets: 3 } }
  const first = tx(parent, active, set(1))
  const reply = await sync(a, batch([first, first]))
  assert.equal(reply.status, 200)
  assert.deepEqual(reply.data.applied, [first.id])
  assert.equal(reply.data.cursor, 3)
  const initial = (await sync(b, batch([], 0, 'b'))).data
  assert.deepEqual(initial.changes, [
    { ...parent, seq: 1, deviceId: 'a' }, { ...active, seq: 2, deviceId: 'a' }, { ...set(1), seq: 3, deviceId: 'a' }
  ])
  const take = tx(active, set(2))
  const next = tx(set(1, '[2]'))
  next.at = 0
  const handoff = (await sync(b, batch([take, next], initial.cursor, 'b'))).data
  assert.deepEqual(handoff.applied, [take.id, next.id])
  assert.equal(handoff.changes[0].deviceId, 'b')
  const offline = tx(set(3))
  const history = (await sync(a, batch([first, offline], 3))).data
  assert.deepEqual(history.applied, [first.id, offline.id])
  assert.deepEqual(history.changes.map(c => c.seq), [4,5,6,7])
  assert.equal(db.prepare('SELECT deviceId FROM current_rows WHERE "table"=?').get('ActiveCursor').deviceId, 'b')
  assert.equal(db.prepare('SELECT reps FROM SetLog WHERE id=1').get().reps, '[2]')
  assert.equal(db.prepare('SELECT count(*) n FROM SetLog').get().n, 3)
  const del = { ...set(2), row: null }
  assert.deepEqual((await sync(b, batch([tx(del)], 7, 'b'))).data.changes, [{ ...del, seq: 8, deviceId: 'b' }])
  const res = await http('/api/export', 'GET', undefined, b)
  assert.match(res.headers.get('content-disposition'), /attachment/)
  assert.deepEqual(res.data, { schema: 7, rows: [parent, active, set(1, '[2]'), set(3)] })
  assert.equal((await sync(a, batch())).data.changes.length, 8)
  await http('/api/logout', 'POST', {}, a)
  const outbox = batch([tx(set(4))], 8)
  assert.equal((await sync(a, outbox)).status, 401)
  assert.equal((await sync(await login(), outbox)).data.cursor, 9)
})

test('every allowed Room table and column, including unscreened tables and compound keys', async t => {
  const { login, sync, db } = await fixture(t)
  const rows = [...schema.values()].map(({ table, columns, key }) => {
    const row = Object.fromEntries(columns.map(c => [c.name, c.integer ? 1 : 'v']))
    if (table === 'Workout') Object.assign(row, {status:'ACTIVE', endedAt:null})
    const parts = key.map(k => row[k])
    return { table, key: parts.length > 1 ? JSON.stringify(parts) : String(parts[0]), row }
  })
  assert.equal(rows.length, 25)
  const res = await sync(await login(), batch([tx(...rows)]))
  assert.equal(res.status, 200)
  for (const { table, row } of rows) assert.deepEqual({ ...db.prepare('SELECT * FROM "' + table + '"').get() }, row)
})

test('ordered cursor paging keeps whole transactions and new-device pull reaches the head', async t => {
  const { login, sync } = await fixture(t)
  const a = await login(), b = await login()
  const inserts = Array.from({ length: 255 }, (_, i) => tx(set(i)))
  inserts.push(tx(set(255), set(256)), tx(set(257)))
  const sent = (await sync(a, batch(inserts))).data
  assert.equal(sent.applied.length, 257)
  assert.equal(sent.more, true)
  const first = (await sync(b, batch([], 0, 'b'))).data
  assert.equal(first.cursor, 257)
  const last = (await sync(b, batch([], first.cursor, 'b'))).data
  assert.equal(last.more, false)
  assert.equal(last.cursor, 258)
  assert.equal(last.changes.length, 1)
  assert.deepEqual((await sync(b, batch([], 258, 'b'))).data.changes, [])
})

test('invalid requests never partially commit, reject newer schema, photos, unknown fields, pollution, huge and deep JSON', async t => {
  const { login, sync, db, http } = await fixture(t)
  const a = await login()
  const good = tx(set(1))
  for (const table of ['Photo', 'PhotoPart', 'PhotoThumb', 'ReminderSent', 'Unknown', 'constructor']) {
    const bad = { table, key: '1', row: null }
    assert.equal((await sync(a, batch([good, tx(set(2), bad)]))).status, 400)
  }
  for (const bad of [
    { ...good, id: 'bad' }, { ...good, at: 'never' }, tx({ ...set(2), key: '3' }),
    tx({ ...set(1), row: {} }), tx({ ...set(1), row: { ...set(1).row, photo: 'x' } }),
    tx({ ...set(1), row: { ...set(1).row, sessionId: 2 ** 53 } })
  ]) assert.equal((await sync(a, batch([good, bad]))).status, 400)
  const old = await sync(a, { ...batch([good]), schema: 6 })
  assert.equal(old.status, 409)
  assert.equal(old.data.error, 'schema')
  assert.equal((await sync(a, { ...batch([good]), schema: 8 })).status, 409)
  assert.equal((await sync(a, batch([], 10))).status, 409)
  assert.equal((await sync(a, batch([], -1))).status, 400)
  const exact = JSON.stringify(batch()).padEnd(4 * 2 ** 20)
  assert.equal((await sync(a, exact)).status, 200)
  const valid = JSON.stringify(batch([good])).slice(0, -1)
  for (const extra of ['"__proto__":{}', '"extra":{"constructor":{}}', '"prototype":{}',
    '"nested":' + '['.repeat(30000) + ']'.repeat(30000)]) {
    assert.equal((await sync(a, valid + ',' + extra + '}')).status, 400)
  }
  assert.equal((await sync(a, 'x'.repeat(4 * 2 ** 20 + 1))).status, 413)
  assert.equal((await http('/api/sync', 'POST', batch([good]), a, { 'content-type':'text/plain' })).status, 415)
  assert.equal(db.prepare('SELECT count(*) n FROM transactions').get().n, 0)
  assert.equal((await sync(a, batch([good]))).data.cursor, 1)
})

test('SQLITE_FULL rolls back the batch and a retry succeeds', async t => {
  const { db, login, sync } = await fixture(t)
  const a = await login()
  const count = db.prepare('PRAGMA page_count').get().page_count
  db.exec('PRAGMA max_page_count=' + (count + 5))
  const body = batch([tx(set(1), set(2, 'x'.repeat(300000)))])
  assert.equal((await sync(a, body)).status, 503)
  assert.equal(db.prepare('SELECT count(*) n FROM changes').get().n, 0)
  db.exec('PRAGMA max_page_count=100000')
  assert.equal((await sync(a, body)).data.cursor, 2)
})

test('an interrupted import stays invisible to sync and export until final commit',async t => {
  const {login,sync,http} = await fixture(t)
  const a = await login(), b = await login()
  const first = tx(set(1)), last = tx(set(2))
  const send = (transaction, part) => sync(a,{...batch([transaction]),guarded:true,
    upload:{id:first.id,part,total:2}})
  assert.equal((await send(first,0)).status,200)
  assert.equal((await sync(b,batch())).data.cursor,0)
  assert.deepEqual((await http('/api/export','GET',undefined,b)).data.rows,[])
  await send(first,0)
  assert.deepEqual((await send(last,1)).data.applied,[first.id,last.id])
  assert.equal((await sync(b,batch())).data.cursor,2)
})

test('every sync rejects a live cursor without an active visit', async t => {
  const {login,sync,db}=await fixture(t)
  const cursor={table:'ActiveCursor',key:'1',row:{id:1,sessionId:15,awaitingPain:0}}
  const client = await login()
  for (const guarded of [true,false]) {
    const result = await sync(client,{...batch([tx(cursor)]),guarded})
    assert.equal(result.status,400)
  }
  assert.equal(db.prepare('SELECT count(*) AS n FROM ActiveCursor').get().n,0)
})

test('review export revision identifies the synced snapshot including edits', async t => {
  const {http,login,sync}=await fixture(t)
  const client=await login()
  let prior
  for(const change of [set(1),set(1,'[5]'),{...set(1),row:null}]) {
    const reply=await sync(client,{...batch([tx(change)],prior?.cursor??0),guarded:true})
    const file=await http('/api/export','GET',undefined,client)
    assert.equal(typeof reply.data.restoreRevision,'string')
    assert.equal(file.headers.get('x-restore-revision'),reply.data.restoreRevision)
    assert.notEqual(prior?.restoreRevision,reply.data.restoreRevision)
    assert.deepEqual(file.data.rows,change.row?[change]:[])
    prior=reply.data
  }
})

test('review an invalid legacy cursor heals on an unrelated write without losing sets',async t=>{
  const {login,sync,db}=await fixture(t)
  const client=await login()
  const cursor={table:'ActiveCursor',key:'1',row:{id:1,sessionId:1,awaitingPain:0}}
  const parent={table:'Workout',key:'1',row:{id:1,startedAt:'2026-01-01T00:00:00Z',
    type:'MUSCLE_DAY',variant:'SHORT',status:'ACTIVE',plan:'{}',plannedWorkSets:3}}
  assert.equal((await sync(client,batch([tx(parent,cursor)]))).status,200)
  db.exec(`UPDATE changes SET row=json_set(row,'$.status','INCOMPLETE') WHERE "table"='Workout'`)
  const reply=await sync(client,batch([tx(set(3))],2))
  assert.equal(reply.status,200)
  assert.equal(db.prepare('SELECT count(*) n FROM ActiveCursor').get().n,0)
  assert.equal(db.prepare('SELECT count(*) n FROM SetLog').get().n,1)
  assert.ok(reply.data.changes.some(c=>c.table==='ActiveCursor'&&!c.row))
})

test('the latest SetLog change wins over stale edits, only explicit inserts can undo a deletion', async t=>{
  const {login,sync,db}=await fixture(t)
  const cookie=await login()
  const erase={...set(1),row:null}
  const send=(...changes)=>sync(cookie,batch([tx(...changes)]))
  const row=()=>db.prepare('SELECT reps FROM SetLog WHERE id=1').get()?.reps
  assert.equal((await send(set(1),erase)).status,200)
  const late=tx(set(1,'[7]'))
  for(let i=0;i<2;i++) {
    assert.deepEqual((await sync(cookie,batch([late]))).data.applied,[late.id])
    assert.equal(row(),undefined)
  }
  assert.equal((await send({...set(1,'[8]'),insert:true},set(1,'[9]'))).status,200)
  assert.equal(row(),'[9]')
  assert.equal((await send(set(1),erase,set(1))).status,200)
  assert.equal(row(),undefined)
})

test('insert must be true on a non-null SetLog only, including staged uploads',async t=>{
  const {login,sync}=await fixture(t)
  const cookie=await login()
  for(const invalid of [false,1,'true',null,{},[]].map(insert=>({...set(2),insert})).concat([
    {...set(2),row:null,insert:true},
    {table:'ActiveCursor',key:'1',row:null,insert:true}
  ])) {
    const part=tx(invalid)
    assert.equal((await sync(cookie,batch([part]))).status,400)
    assert.equal((await sync(cookie,{...batch([part]),upload:{id:part.id,part:0,total:2}})).status,400)
  }
})

test('restore compares the full revision under lock and replays a receipt before comparing', async t => {
  const { sync, login, db } = await fixture(t)
  const cookie = await login()
  const post = q => sync(cookie, {guarded:true,...q})
  const part = tx(set(1)), last = tx(set(2))
  const restore = {id:part.id, revision:'0'}
  const upload = {id:part.id, part:0, total:2}
  assert.equal((await post({...batch([part]),restore,upload})).data.staged,true)
  const concurrent = await post(batch([tx(set(3))]))
  const stale = await post({...batch([last]),restore,upload:{...upload,part:1}})
  assert.equal(stale.status,409)
  assert.equal(stale.data.error,'restore_outdated')
  assert.equal(db.prepare('SELECT count(*) n FROM changes').get().n,1)
  const q = {...batch([part],1),restore:{...restore,revision:concurrent.data.restoreRevision}}
  assert.equal((await post({...q,restore:{...restore,revision:'1:'+crypto.randomUUID()}})).status,409)
  assert.deepEqual((await post(q)).data.applied,[part.id])
  await post(batch([tx(set(4))],2))
  for (const transactions of [[],[part]]) assert.deepEqual((await post({...q,transactions})).data.applied,[part.id])
  assert.equal(db.prepare('SELECT count(*) n FROM changes').get().n,3)
})

test('a negative receipt after reload prevents a delayed final upload from committing', async t => {
  const { sync, login, db } = await fixture(t)
  const cookie = await login()
  const post = q => sync(cookie, { guarded: true, ...q })
  const part = tx(set(1))
  const restore = { id: part.id, revision: '0' }
  assert.deepEqual((await post({ ...batch(), restore })).data.applied, [])
  const late = await post({ ...batch([part]), restore })
  assert.equal(late.status, 409)
  assert.equal(late.data.error, 'restore_outdated')
  assert.equal(db.prepare('SELECT count(*) n FROM changes').get().n, 0)
  const fresh = tx(set(2))
  assert.deepEqual((await post({ ...batch([fresh]), restore: { ...restore, id: fresh.id } })).data.applied, [fresh.id])
})
