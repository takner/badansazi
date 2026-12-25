import { mkdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { DatabaseSync } from 'node:sqlite'

export type DB = DatabaseSync
export const dataDir = process.env.DATA_DIR ?? './data'
export interface Table {
  table: string
  key: string[]
  columns: { name: string, integer: boolean, required: boolean }[]
}
const tables: Table[] = JSON.parse(readFileSync(new URL('./schema.json', import.meta.url), 'utf8'))
export const schema = new Map(tables.map(t => [t.table, t]))

// Only identifiers from the pinned Room schema are interpolated.
const views = (priorities: boolean) => tables.filter(t => (['MusclePriority', 'ExtraRow'].includes(t.table)) === priorities).map(({ table, columns }) => {
  const fields = columns.map(({ name }) => `json_extract(row, '$.${name}') AS "${name}"`)
  return `CREATE VIEW "${table}" AS SELECT ${fields.join(', ')}
    FROM current_rows WHERE "table"='${table}';`
}).join('\n')

const migrations = [
  // 001. Keep a single copy of each change. Current keys point into the log.
  `CREATE TABLE transactions (
     id TEXT PRIMARY KEY, deviceId TEXT NOT NULL, at TEXT NOT NULL
   ) STRICT;
   CREATE TABLE changes (
     seq INTEGER PRIMARY KEY, tx TEXT NOT NULL REFERENCES transactions(id),
     "table" TEXT NOT NULL, key TEXT NOT NULL, row TEXT CHECK(json_valid(row) OR row IS NULL)
   ) STRICT;
   CREATE TABLE heads (
     "table" TEXT NOT NULL, key TEXT NOT NULL, seq INTEGER NOT NULL REFERENCES changes(seq),
     PRIMARY KEY("table", key)
   ) STRICT;
   CREATE VIEW current_rows AS SELECT c.*, t.deviceId FROM heads h
     JOIN changes c ON h.seq=c.seq JOIN transactions t ON c.tx=t.id;
   ${views(false)}`,
  // 002. Operational data is never copied into a daily snapshot.
  `CREATE TABLE owner (id INTEGER PRIMARY KEY CHECK(id=1), salt TEXT NOT NULL, hash TEXT NOT NULL) STRICT;
   CREATE TABLE sessions (digest TEXT PRIMARY KEY, expires INTEGER NOT NULL) STRICT;
   CREATE TABLE attempts (address TEXT NOT NULL, at INTEGER NOT NULL) STRICT;
   CREATE TABLE subscriptions (
     session TEXT PRIMARY KEY REFERENCES sessions(digest) ON DELETE CASCADE,
     endpoint TEXT NOT NULL UNIQUE, subscription TEXT NOT NULL
   ) STRICT;
   CREATE TABLE timer (
     id INTEGER PRIMARY KEY CHECK(id=1),
     session TEXT NOT NULL REFERENCES subscriptions(session) ON DELETE CASCADE,
     endsAt INTEGER NOT NULL
   ) STRICT;`,
  // 003. Incomplete imports belong to a login, never to a snapshot.
  `CREATE TABLE upload (
    session TEXT NOT NULL REFERENCES sessions(digest) ON DELETE CASCADE,
    device TEXT NOT NULL, id TEXT NOT NULL, part INTEGER NOT NULL, total INTEGER NOT NULL,
    payload TEXT NOT NULL, PRIMARY KEY (session, part)
  ) STRICT;`,
  // 004. No changes to existing log entries, heads or staged uploads.
  views(true),
  // 005. Negative restore receipts are operational, like incomplete uploads.
  `CREATE TABLE cancelled_restore (id TEXT PRIMARY KEY) STRICT;`,
  // 006. Link a precaution to its eventual history event without changing Room rows.
  `ALTER TABLE changes ADD COLUMN painSet INTEGER;
   DROP VIEW current_rows;
   CREATE VIEW current_rows AS SELECT c.seq,c.tx,c."table",c.key,c.row,t.deviceId FROM heads h
     JOIN changes c ON h.seq=c.seq JOIN transactions t ON c.tx=t.id;`
]

export function atomic<T>(db: DB, operation: () => T): T {
  db.exec('BEGIN IMMEDIATE')
  try {
    const result = operation()
    db.exec('COMMIT')
    return result
  } catch (error) {
    // SQLITE_FULL can already have rolled the transaction back.
    if (db.isTransaction) db.exec('ROLLBACK')
    throw error
  }
}

export const version = migrations.length
export function migrate(db: DB, target = version) {
  atomic(db, () => {
    const current = Number(db.prepare('PRAGMA user_version').get()!.user_version)
    if (current > target) throw Error('Unsupported database version')
    for (let i = current; i < target; i++) {
      db.exec(migrations[i]!)
      db.exec(`PRAGMA user_version=${i + 1}`)
    }
    // Also index existing v4 logs. No changes to their rows or order.
    if (target >= 4) db.exec(`CREATE INDEX IF NOT EXISTS set_history ON changes(key,seq) WHERE "table"='SetLog'`)
  })
}

export function openDatabase(dir: string) {
  mkdirSync(dir, { recursive: true, mode: 0o700 })
  const db = new DatabaseSync(join(dir, 'body.sqlite'), { timeout: 5000 })
  db.exec(`PRAGMA foreign_keys=ON; PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL;
    PRAGMA trusted_schema=OFF; PRAGMA secure_delete=ON; PRAGMA temp_store=MEMORY;`)
  migrate(db)
  return db
}
