import assert from 'node:assert/strict'
import { spawn, spawnSync } from 'node:child_process'
import { once } from 'node:events'
import { readdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { DatabaseSync } from 'node:sqlite'
import { test } from 'node:test'
import { migrate, openDatabase } from '../dist/database.js'
import { restore } from '../dist/backup.js'
import { batch, client, day, fixture, password, set, temp, tx } from './helpers.mjs'

test('migrations from empty and 001 keep rows, reject newer DB and enforce foreign keys', t => {
  const dir = temp(t)
  let db = new DatabaseSync(join(dir, 'body.sqlite'))
  migrate(db, 1)
  db.exec(`INSERT INTO transactions VALUES('a','b','c');
    INSERT INTO changes VALUES(1,'a','ProfileRow','1','{"id":1}');
    INSERT INTO heads VALUES('ProfileRow','1',1)`)
  db.close()
  db = openDatabase(dir)
  assert.equal(db.prepare('PRAGMA user_version').get().user_version, 6)
  assert.equal(db.prepare('PRAGMA journal_mode').get().journal_mode, 'wal')
  assert.equal(db.prepare('PRAGMA foreign_keys').get().foreign_keys, 1)
  assert.throws(() => db.exec("INSERT INTO timer VALUES(1,'missing',0)"))
  migrate(db)
  assert.equal(db.prepare('SELECT id FROM ProfileRow').get().id, 1)
  db.exec('PRAGMA user_version=7')
  assert.throws(() => migrate(db))
  db.close()
})

test('SIGKILL between two inserts with real HTTP leaves the previous commit intact and outbox retry safe',
  { timeout: 15000 }, async t => {
    const dir = temp(t)
    const original = await fixture(t, true, { dir, now: Date.now })
    const a = await original.login()
    await original.sync(a, batch([tx(set(1))]))
    await original.close()
    const child = spawn(process.execPath, ['test/interrupted.mjs'], { env: { DATA_DIR: dir } })
    t.after(() => child.kill('SIGKILL'))
    const [port] = await once(child.stdout, 'data')
    const waiting = once(child.stdout, 'data')
    const body = batch([tx(set(2), set(3), set(4))], 1)
    const interrupted = client(Number(port))('/api/sync', 'POST', body, a).catch(() => 'disconnected')
    assert.equal(String((await waiting)[0]), 'writing\n')
    const exit = once(child, 'exit')
    child.kill('SIGKILL')
    assert.equal((await exit)[1], 'SIGKILL')
    assert.equal(await interrupted, 'disconnected')
    const { db, sync } = await fixture(t, false, { dir, now: Date.now })
    assert.equal(db.prepare('PRAGMA integrity_check').get().integrity_check, 'ok')
    assert.deepEqual((await sync(a, batch())).data.changes.map(c => c.key), ['1'])
    assert.equal((await sync(a, body)).data.cursor, 4)
    assert.equal((await sync(a, body)).data.cursor, 4)
  })

test('daily retention, interrupted staging cleanup, invalid restore, offline restore CLI and replay', async t => {
  const dir = temp(t)
  const { backup, clock, close, login, sync } = await fixture(t, true, { dir })
  const a = await login()
  const path = join(dir, 'backups')
  const first = tx(set(1))
  await sync(a, batch([first]))
  for (let i = 0; i < 16; i++) {
    clock.at += day
    backup()
    backup()
  }
  const files = readdirSync(path).sort()
  assert.equal(files.length, 14)
  assert.equal(files[0], '2026-01-04.sqlite')
  await sync(a, batch([tx(set(2))]))
  writeFileSync(join(path, '.pending'), 'interrupted')
  backup()
  assert.deepEqual(readdirSync(path).sort(), files)
  const copy = new DatabaseSync(join(path, files[0]), { readOnly: true })
  assert.equal(copy.prepare('SELECT count(*) n FROM SetLog').get().n, 1)
  for (const table of ['sessions', 'owner', 'subscriptions', 'timer', 'upload', 'cancelled_restore']) {
    assert.equal(copy.prepare('SELECT count(*) n FROM ' + table).get().n, 0)
  }
  copy.close()
  await close()
  const restore = file => spawnSync(process.execPath, ['dist/restore.js', file], { env: { DATA_DIR: dir } }).status
  writeFileSync(join(path, '2025-01-01.sqlite'), 'broken')
  assert.equal(restore('2025-01-01.sqlite'), 1)
  assert.equal(restore('../body.sqlite'), 1)
  const before = openDatabase(dir)
  assert.equal(before.prepare('SELECT count(*) n FROM SetLog').get().n, 2)
  before.close()
  assert.equal(restore(files[0]), 0)
  const restored = await fixture(t, false, { dir })
  assert.equal((await restored.sync(a, batch())).status, 401)
  const res = await restored.sync(await restored.login(), batch([first]))
  assert.equal(res.data.cursor, 1)
  assert.deepEqual(res.data.changes[0].row, set(1).row)
})

test('erase reauthenticates, removes all devices, history and backups, preserves owner', async t => {
  const { db, dir, http, login, sync, clock, backup } = await fixture(t)
  const a = await login(), b = await login()
  await sync(a, batch([tx(set(1))]))
  clock.at += day
  backup()
  const path = join(dir, 'backups')
  writeFileSync(join(path, '.pending'), 'incomplete')
  assert.equal((await http('/api/erase', 'POST', { password: 'incorrect' }, a)).status, 401)
  assert.equal((await sync(a, batch())).data.cursor, 1)
  assert.equal(readdirSync(path).length, 3)
  const erased = await http('/api/erase', 'POST', { password }, a)
  assert.match(erased.raw, /Max-Age=0/)
  assert.deepEqual(readdirSync(path), [])
  assert.equal((await sync(b, batch())).status, 401)
  for (const table of ['transactions', 'changes', 'heads', 'sessions', 'subscriptions', 'timer', 'upload', 'cancelled_restore']) {
    assert.equal(db.prepare('SELECT count(*) n FROM ' + table).get().n, 0)
  }
  assert.equal((await sync(await login(), batch())).data.cursor, 0)
})

test('schema 7 priority changes and tombstones survive snapshots and older logs still restore', async t => {
  const { db, backup, clock, dir, login, sync } = await fixture(t)
  const a = await login()
  const priority = { table: 'MusclePriority', key: 'LATS', row: { muscle: 'LATS', level: 1 } }
  await sync(a, batch([tx(priority)]))
  clock.at += day
  backup()
  await sync(a, batch([tx({ ...priority, row: null })]))
  assert.equal(db.prepare('SELECT count(*) n FROM MusclePriority').get().n, 0)
  restore(db, dir, '2026-01-02.sqlite')
  assert.equal(db.prepare('SELECT level FROM MusclePriority').get().level, 1)
  for (const version of [2, 3, 4, 5]) {
    const file = '2025-01-0' + version + '.sqlite'
    const snapshot = new DatabaseSync(join(dir, 'backups', file))
    migrate(snapshot, version)
    snapshot.exec(`INSERT INTO transactions VALUES('a','b','c');
      INSERT INTO changes VALUES(1,'a','ProfileRow','1','{"id":1}');
      INSERT INTO heads VALUES('ProfileRow','1',1)`)
    snapshot.close()
    restore(db, dir, file)
    assert.equal(db.prepare('SELECT id FROM ProfileRow').get().id, 1)
    assert.equal(db.prepare('SELECT count(*) n FROM MusclePriority').get().n, 0)
  }
})

test('a late pain stop retains its set identity across a snapshot and a peer pull', async t => {
  const { db, backup, clock, dir, login, sync } = await fixture(t)
  const a = await login()
  const stop = { table:'ExercisePain', key:'x', painSet:42,
    row:{ exerciseId:'x', status:'NEEDS_CHECK', lastEvent:'2026-01-01T00:00:00Z' } }
  for (const bad of [{ ...set(42), painSet:42 }, { ...stop, painSet:-1 }, { ...stop, painSet:'42' }])
    assert.equal((await sync(a, batch([tx(bad)]))).status, 400)
  assert.equal((await sync(a, batch([tx(stop)]))).data.cursor, 1)
  clock.at += day
  backup()
  restore(db, dir, '2026-01-02.sqlite')
  assert.deepEqual((await sync(await login(), batch([], 0, 'b'))).data.changes, [{ ...stop, seq:1, deviceId:'a' }])
})
