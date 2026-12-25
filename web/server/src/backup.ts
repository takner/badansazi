import { closeSync, existsSync, fsyncSync, mkdirSync, openSync, readdirSync, renameSync, rmSync } from 'node:fs'
import { join } from 'node:path'
import { DatabaseSync } from 'node:sqlite'
import { atomic, migrate, version, type DB } from './database.js'

const snapshot = /^\d{4}-\d{2}-\d{2}\.sqlite$/
const staging = '.pending'
function folder(dir: string) {
  const target = join(dir, 'backups')
  mkdirSync(target, { mode: 0o700, recursive: true })
  return target
}

function flush(path: string) {
  const fd = openSync(path, 'r')
  try { fsyncSync(fd) } finally { closeSync(fd) }
}

function prune(path: string, retain: number) {
  const files = readdirSync(path)
  const expired = files.filter(f => snapshot.test(f)).sort().reverse().slice(retain)
  for (const file of files) {
    if (file.startsWith(staging) || expired.includes(file)) rmSync(join(path, file))
  }
  flush(path)
}

function verify(db: DB) {
  if (![2, 3, 4, 5, version].includes(Number(db.prepare('PRAGMA user_version').get()!.user_version)) ||
      db.prepare('PRAGMA integrity_check').get()!.integrity_check !== 'ok' ||
      db.prepare('PRAGMA foreign_key_check').get()) throw Error('Invalid snapshot')
}

// Only write the destination. The source snapshot and all three inserts share a
// transaction, including when the source is in WAL mode.
function copy(db: DB, source: string) {
  db.prepare('ATTACH DATABASE ? AS source').run(source)
  try {
    atomic(db, () => {
      const sourceVersion = Number(db.prepare('PRAGMA source.user_version').get()!.user_version)
      db.exec(`DELETE FROM main.sessions; DELETE FROM main.cancelled_restore;
        DELETE FROM main.heads; DELETE FROM main.changes; DELETE FROM main.transactions;
        INSERT INTO main.transactions SELECT * FROM source.transactions;
        INSERT INTO main.changes SELECT seq,tx,"table",key,row,${sourceVersion >= 6 ? 'painSet' : 'NULL'} FROM source.changes;
        INSERT INTO main.heads SELECT * FROM source.heads;`)
      verify(db)
    })
  } finally {
    db.exec('DETACH DATABASE source')
  }
}

export function daily(dir: string, now: number) {
  const path = folder(dir)
  const final = join(path, new Date(now).toISOString().slice(0, 10) + '.sqlite')
  const temp = join(path, staging)
  prune(path, 14)
  if (existsSync(final)) return
  const dest = new DatabaseSync(temp, { timeout: 5000 })
  try {
    dest.exec('PRAGMA journal_mode=DELETE; PRAGMA synchronous=FULL; PRAGMA foreign_keys=ON')
    migrate(dest)
    copy(dest, join(dir, 'body.sqlite'))
  } finally {
    dest.close()
  }
  flush(temp)
  renameSync(temp, final)
  flush(path)
  prune(path, 14)
}

export function restore(db: DB, dir: string, file: string) {
  if (!snapshot.test(file)) throw Error('Invalid name')
  const source = join(folder(dir), file)
  const input = new DatabaseSync(source, { readOnly: true })
  try { verify(input) } finally { input.close() }
  copy(db, source)
}

// Called inside the authenticated erase transaction. Never acknowledge a
// deletion while any published or interrupted snapshot remains.
export function erase(db: DB, dir: string) {
  db.exec('DELETE FROM sessions; DELETE FROM cancelled_restore; DELETE FROM heads; DELETE FROM changes; DELETE FROM transactions')
  prune(folder(dir), 0)
}
