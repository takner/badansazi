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

function page(db: DB, cursor: number) {
  const rows = db.prepare(`SELECT seq, c.tx, "table", key, row, deviceId FROM changes c
    JOIN transactions t ON c.tx=t.id WHERE seq>? ORDER BY seq`)
  const changes = []
  let bytes = 0
  let previous: unknown
  for (const { seq, tx, table, key, row, deviceId } of rows.iterate(cursor)) {
    // Stop only between transactions so a pull never exposes half an action.
    if (tx !== previous && (changes.length >= 256 || bytes >= 512 * 1024)) {
      return { cursor, more: true, changes }
    }
    changes.push({ seq, table, key, row: row === null ? null : JSON.parse(String(row)), deviceId })
    bytes += Buffer.byteLength(String(row)) + Buffer.byteLength(String(key))
    previous = tx
    cursor = Number(seq)
  }
  return { cursor, more: false, changes }
}

export function sync(db: DB, input: Fields) {
  check(Number.isSafeInteger(input.schema))
  check(input.schema === 6, 409, 'schema')
  const device = string(input.deviceId, 128)
  const { cursor, transactions } = input
  check(typeof cursor === 'number' && Number.isSafeInteger(cursor) && cursor >= 0)
  check(Array.isArray(transactions))

  const last = Number(db.prepare('SELECT coalesce(max(seq),0) AS last FROM changes').get()!.last)
  check(cursor <= last, 409, 'reset_cursor')
  // Compared under the same write lock as the inserts. The device must
  // reconcile any intervening takeover/finish before submitting its outbox.
  if (input.guarded && transactions.length && cursor !== last)
    return { applied: [], rebase: true, ...page(db, cursor) }
  const begin = db.prepare('INSERT INTO transactions VALUES(?,?,?) ON CONFLICT(id) DO NOTHING')
  const log = db.prepare('INSERT INTO changes(tx,"table",key,row) VALUES(?,?,?,?)')
  const upsert = db.prepare('INSERT OR REPLACE INTO heads VALUES(?,?,?)')
  const remove = db.prepare('DELETE FROM heads WHERE "table"=? AND key=?')
  const applied = new Set<string>()
  for (const transaction of transactions) {
    const { id, at, changes } = object(transaction)
    check(typeof id === 'string' && uuid.test(id))
    check(Array.isArray(changes) && changes.length > 0)
    const tx = id.toLowerCase()
    const fresh = begin.run(tx, device, new Date(timestamp(at)).toISOString()).changes
    applied.add(id)
    for (const change of changes) {
      const item = object(change)
      const name = string(item.table)
      const table = schema.get(name)
      check(table)
      const key = string(item.key, 2048)
      const row = encode(table, key, item.row)
      if (!fresh) continue
      const { lastInsertRowid } = log.run(tx, name, key, row)
      if (row === null) remove.run(name, key)
      else upsert.run(name, key, lastInsertRowid)
    }
  }
  return { applied: [...applied], ...page(db, cursor) }
}
