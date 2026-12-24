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
  await onboard(tab)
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
  while (c.getState().active.position) await work(c)
  assert.equal((await c.dispatch({ type: 'finish' })).summary.status, 'COMPLETED')
  assert.equal(c.getState().history.length, 2)
  await c.dispatch({ type: 'setMuscleLevel', muscle: 'LATS', level: 1 })
  assert.equal((await c.dispatch({ type: 'sync' })).type, 'Ok')
  assert.equal(api.db.prepare('SELECT level FROM MusclePriority').get().level, 1)
  assert.equal(api.db.prepare('SELECT count(*) n FROM ActiveCursor').get().n, 0)
  assert.equal(api.db.prepare('SELECT count(*) n FROM SetLog').get().n,
    c.getState().history.flatMap(s => s.records).length)
})
