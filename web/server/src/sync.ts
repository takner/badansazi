import { schema, type DB, type Table } from './database.js'
import { check, object, string, timestamp, type Fields } from './input.js'

const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i

function encode(table: Table, key: string, value: unknown) {
  if (value === null) return null
  const row = object(value)
  const names = new Set(table.columns.map(c => c.name))
  check(Object.keys(row).every(name => names.has(name)))
  for (const { name, integer, required } of table.columns) {
    const field = row[name]
    if (field == null) check(!required)
    else check(integer ? Number.isSafeInteger(field) : typeof field === 'string' && field.isWellFormed())
  }
  const parts = table.key.map(name => row[name])
  check(key === (parts.length === 1 ? String(parts[0]) : JSON.stringify(parts)))
  return JSON.stringify(row)
}

// The transaction UUID distinguishes equal log lengths across server restores.
export function restoreRevision(db: DB) {
  const head = db.prepare('SELECT seq,tx FROM changes ORDER BY seq DESC LIMIT 1').get()
  return head ? head.seq + ':' + head.tx : '0'
}

function page(db: DB, cursor: number, requester?: string) {
  const rows = db.prepare(`SELECT seq, c.tx, "table", key, row, painSet, deviceId FROM changes c
    JOIN transactions t ON c.tx=t.id WHERE seq>? ORDER BY seq`)
  const changes = []
  let bytes = 0
  let previous: unknown
  for (const { seq, tx, table, key, row, painSet, deviceId } of rows.iterate(cursor)) {
    // Stop only between transactions so a pull never exposes half an action.
    if (tx !== previous && (changes.length >= 256 || bytes >= 512 * 1024)) {
      return { cursor, more: true, changes }
    }
    const receipt = requester === deviceId && tx !== previous ? { receipt: tx } : {}
    changes.push({ seq, table, key, ...receipt, ...(painSet == null ? {} : {painSet}), row: row === null ? null : JSON.parse(String(row)), deviceId })
    bytes += Buffer.byteLength(String(row)) + Buffer.byteLength(String(key))
    previous = tx
    cursor = Number(seq)
  }
  // Identical restores have a receipt but no change sequence. The UUIDv8
  // prefix lets SQLite look up just the restore receipts via the primary key.
  const lastRestore = requester && db.prepare(
    "SELECT id FROM transactions WHERE id GLOB '0000????-????-8*' ORDER BY rowid DESC LIMIT 1"
  ).get()?.id
  return { cursor, more: false, changes, ...(requester ? {restoreRevision: restoreRevision(db)} : {}),
    ...(lastRestore ? {lastRestore} : {}) }
}

export function sync(db: DB, input: Fields, session: string) {
  check(Number.isSafeInteger(input.schema))
  check(input.schema === 7, 409, 'schema')
  const device = string(input.deviceId, 128)
  const { cursor, transactions } = input
  check(typeof cursor === 'number' && Number.isSafeInteger(cursor) && cursor >= 0)
  check(Array.isArray(transactions))

  const last = Number(db.prepare('SELECT coalesce(max(seq),0) AS last FROM changes').get()!.last)
  // sync runs inside BEGIN IMMEDIATE. Look up the durable receipt before
  // comparing heads: a retry may arrive well after another successful write.
  const restore = input.restore === undefined ? null : object(input.restore)
  if (restore) {
    const id = string(restore.id)
    check(uuid.test(id) && transactions.length <= 1 && input.guarded === true)
    const receipt = db.prepare('SELECT deviceId FROM transactions WHERE id=?').get(id.toLowerCase())
    if (receipt) {
      check(receipt.deviceId === device)
      return { applied: [id], cursor, changes: [], more: false }
    }
    check(string(restore.revision) === restoreRevision(db) && cursor === last, 409, 'restore_outdated')
    // The probe can overtake the final POST after a reload. Make a negative
    // answer final under the same lock, so reopening the old rows is safe.
    if (!transactions.length) {
      db.prepare('INSERT OR IGNORE INTO cancelled_restore VALUES(?)').run(id.toLowerCase())
      return { applied: [], cursor, changes: [], more: false }
    }
    check(!db.prepare('SELECT 1 FROM cancelled_restore WHERE id=?').get(id.toLowerCase()), 409, 'restore_outdated')
    check((input.upload ? object(input.upload) : object(transactions[0])).id === id)
  }
  check(cursor <= last, 409, 'reset_cursor')
  // Compared under the same write lock as the inserts. The device must
  // reconcile any intervening takeover/finish before submitting its outbox.
  if (input.guarded && transactions.length && cursor !== last)
    return { applied: [], rebase: true, ...page(db, cursor, input.guarded ? device : undefined) }
  const begin = db.prepare('INSERT INTO transactions VALUES(?,?,?) ON CONFLICT(id) DO NOTHING')
  const log = db.prepare('INSERT INTO changes(tx,"table",key,row,painSet) VALUES(?,?,?,?,?)')
  const upsert = db.prepare('INSERT OR REPLACE INTO heads VALUES(?,?,?)')
  const remove = db.prepare('DELETE FROM heads WHERE "table"=? AND key=?')
  const lastSet = db.prepare(`SELECT row IS NULL AS deleted FROM changes
    WHERE "table"='SetLog' AND key=? ORDER BY seq DESC LIMIT 1`)
  const applied = new Set<string>()
  function apply(transaction: unknown, validateOnly = false) {
    const { id, at, changes } = object(transaction)
    check(typeof id === 'string' && uuid.test(id))
    check(Array.isArray(changes) && (changes.length > 0 || !!restore))
    const tx = id.toLowerCase()
    const time = new Date(timestamp(at)).toISOString()
    const fresh = !validateOnly && begin.run(tx, device, time).changes
    applied.add(id)
    for (const change of changes) {
      const item = object(change)
      const name = string(item.table)
      const table = schema.get(name)
      check(table)
      const key = string(item.key, 2048)
      const row = encode(table, key, item.row)
      const { painSet } = item
      if (painSet !== undefined) check(name === 'ExercisePain' && row !== null &&
        typeof painSet === 'number' && Number.isSafeInteger(painSet) && painSet > 0)
      if (Object.hasOwn(item, 'insert')) check(item.insert === true && name === 'SetLog' && row !== null)
      if (!fresh) continue
      // The log is authoritative, including earlier changes in this batch.
      // A delayed edit is acknowledged without resurrecting an undone set.
      if (!restore && name === 'SetLog' && row !== null && item.insert !== true && lastSet.get(key)?.deleted) continue
      const { lastInsertRowid } = log.run(tx, name, key, row, painSet ?? null)
      if (row === null) remove.run(name, key)
      else upsert.run(name, key, lastInsertRowid)
    }
  }
  const invalid = db.prepare(`SELECT c.id FROM ActiveCursor c LEFT JOIN Workout w ON w.id=c.sessionId
    WHERE w.status IS NOT 'ACTIVE' OR w.endedAt IS NOT NULL`)
  const wasInvalid = transactions.length && invalid.get()
  if (input.upload) {
    const {id, part, total} = object(input.upload)
    check(typeof id === 'string' && uuid.test(id) && transactions.length === 1)
    check(typeof total === 'number' && Number.isSafeInteger(total) && total > 1)
    check(typeof part === 'number' && Number.isSafeInteger(part) && part >= 0 && part < total)
    if (part === 0) {
      check(object(transactions[0]).id === id)
      db.prepare('DELETE FROM upload WHERE session=?').run(session)
    }
    const count = db.prepare('SELECT count(*) n FROM upload WHERE session=? AND device=? AND id=? AND total=?')
      .get(session, device, id, total)!.n
    check(count === part)
    if (part < total - 1) {
      apply(transactions[0], true)
      db.prepare('INSERT INTO upload VALUES(?,?,?,?,?,?)')
        .run(session,device,id,part,total,JSON.stringify({ transaction: transactions[0], revision: restore?.revision }))
      return { staged: true, applied: [], cursor, changes: [], more: false }
    }
    // Stream parts back under the final request's write transaction.
    for (const row of db.prepare('SELECT payload FROM upload WHERE session=? ORDER BY part').iterate(session)) {
      const staged = JSON.parse(String(row.payload))
      check(staged.revision === restore?.revision)
      apply(staged.transaction ?? staged)
    }
    db.prepare('DELETE FROM upload WHERE session=?').run(session)
  }
  for (const transaction of transactions) apply(transaction)
  if (transactions.length) {
    const broken = invalid.all()
    check(!broken.length || !!wasInvalid)
    // Older writers could leave a dangling cursor. Log its removal so every
    // replica (including the author of this unrelated write) sees the repair.
    if (broken.length) {
      const id = crypto.randomUUID()
      apply({id, at: new Date().toISOString(), changes: broken.map(({id}) =>
        ({table: 'ActiveCursor', key: String(id), row: null}))})
      applied.delete(id)
    }
  }
  return { applied: [...applied], ...page(db, cursor, input.guarded ? device : undefined) }
}
