import { existsSync } from 'node:fs'
import { createServer, type IncomingMessage, type ServerResponse } from 'node:http'
import { join, resolve } from 'node:path'
import { DatabaseSync } from 'node:sqlite'
import { addAbortSignal } from 'node:stream'
import { promisify } from 'node:util'
import { authenticate, cookie, renew, revoke, session } from './auth.js'
import { daily, erase } from './backup.js'
import { atomic, openDatabase } from './database.js'
import { body, check, HttpError } from './input.js'
import { deliver, sender, setTimer, subscribe, vapid, type Sender } from './push.js'
import { serve } from './static.js'
import { restoreRevision, sync } from './sync.js'

const headers = {
  'Content-Security-Policy': [
    "default-src 'none'", "base-uri 'none'", "form-action 'self'", "frame-ancestors 'none'",
    "script-src 'self' 'wasm-unsafe-eval'", "style-src 'self'", "img-src 'self'", "font-src 'self'",
    "media-src 'self'", "connect-src 'self'", "worker-src 'self'", "manifest-src 'self'",
    'frame-src https://www.youtube-nocookie.com'
  ].join('; '),
  'Permissions-Policy': 'camera=(), microphone=(), geolocation=()',
  'Referrer-Policy': 'strict-origin-when-cross-origin',
  'Strict-Transport-Security': 'max-age=31536000',
  'X-Content-Type-Options': 'nosniff',
  'X-Robots-Tag': 'noindex, nofollow',
  'Cache-Control': 'no-store',
  'Content-Type': 'application/json; charset=utf-8'
}

function json(res: ServerResponse, value: unknown, status = 200) {
  res.statusCode = status
  res.end(JSON.stringify(value))
}

// A separate WAL reader pins one snapshot without buffering the whole export
// or sharing an open statement with concurrent writes on the server connection.
async function download(dir: string, res: ServerResponse) {
  const reader = new DatabaseSync(join(dir, 'body.sqlite'), { readOnly: true })
  function* chunks() {
    yield '{"schema":7,"rows":['
    let separator = ''
    for (const { table, key, row } of reader.prepare('SELECT "table",key,row FROM current_rows ORDER BY seq').iterate()) {
      yield separator + JSON.stringify({ table, key, row: JSON.parse(String(row)) })
      separator = ','
    }
    yield ']}'
  }
  try {
    reader.exec('BEGIN')
    res.setHeader('X-Restore-Revision', restoreRevision(reader))
    res.setHeader('Content-Disposition', 'attachment; filename="body.json"')
    // Node 26.13 can leave writableNeedDrain set after the socket buffer
    // empties. Bound memory with one outstanding write and await its callback.
    addAbortSignal(AbortSignal.timeout(120000), res)
    const write = promisify((chunk: string, done: (error?: Error | null) => void) => res.write(chunk, done))
    let buffer = ''
    for (const part of chunks()) {
      buffer += part
      if (buffer.length >= 32768) {
        await write(buffer)
        buffer = ''
      }
    }
    res.end(buffer)
  } finally { reader.close() }
}

interface Options {
  dir: string
  origin: string
  root?: string
  now?: () => number
  send?: Sender
}

export function createApp({ dir, origin, root, now = Date.now, send }: Options) {
  if (new URL(origin).origin !== origin || !origin.startsWith('https://')) throw Error('Invalid origin')
  const app = resolve(import.meta.dirname, '../../app/dist')
  const assets = root ?? (existsSync(join(app, 'index.html')) ? app : resolve(import.meta.dirname, '../placeholder'))
  const db = openDatabase(dir)
  const keys = vapid(dir)
  const notify = send ?? sender(keys, origin)
  async function route(req: IncomingMessage, res: ServerResponse) {
    const path = req.url!.split('?')[0]!
    const method = req.method
    const write = method !== 'GET' && method !== 'HEAD'
    if (write) check(req.headers.origin === origin, 403, 'origin')
    if (path === '/healthz' && !write) {
      db.prepare('SELECT 1 FROM owner').get()
      return json(res, { ok: true })
    }
    if (path !== '/api' && !path.startsWith('/api/')) {
      check(!write, 405, 'method')
      return serve(assets, path, res)
    }

    const action = method + ' ' + path
    if (action === 'POST /api/login') {
      const input = await body(req, 8192)
      res.setHeader('Set-Cookie', await authenticate(db, req, input.password, now))
      return json(res, { ok: true, vapidPublicKey: keys.publicKey })
    }
    const user = session(db, req, now())
    check(user, 401, 'unauthorized')
    const input = write ? await body(req, action === 'POST /api/sync' ? 4 * 2 ** 20 : 8192) : {}
    if (action === 'POST /api/erase') {
      res.setHeader('Set-Cookie', await authenticate(db, req, input.password, now, () => erase(db, dir)))
      db.exec('PRAGMA wal_checkpoint(TRUNCATE)')
      return json(res, { ok: true })
    }

    const { id, token } = user
    const result = atomic(db, () => {
      renew(db, id, now())
      switch (action) {
        case 'GET /api/me': return { ok: true, vapidPublicKey: keys.publicKey }
        case 'POST /api/logout': revoke(db, id); break
        case 'POST /api/sync': return sync(db, input, id)
        case 'POST /api/push/subscription': subscribe(db, id, input); break
        case 'DELETE /api/push/subscription':
          db.prepare('DELETE FROM subscriptions WHERE session=?').run(id)
          break
        case 'PUT /api/timer': setTimer(db, id, input, now()); break
        case 'DELETE /api/timer': db.prepare('DELETE FROM timer WHERE session=?').run(id); break
        case 'GET /api/export': break
        default: throw new HttpError(404, 'missing')
      }
      return { ok: true }
    })
    res.setHeader('Set-Cookie', cookie(action === 'POST /api/logout' ? '' : token))
    if (action === 'GET /api/export') return download(dir, res)
    json(res, result)
  }

  const server = createServer({ requestTimeout: 30000, headersTimeout: 10000 }, (req, res) => {
    for (const [name, value] of Object.entries(headers)) res.setHeader(name, value)
    route(req, res).catch(error => {
      if (res.headersSent) return res.destroy()
      if (!req.complete) res.setHeader('Connection', 'close')
      if (error instanceof HttpError) return json(res, { error: error.message }, error.status)
      // Errors from SQLite, HTTP and Web Push can contain private values.
      json(res, { error: 'unavailable' }, 503)
    })
  })
  server.maxConnections = 64
  const tick = () => deliver(db, now(), notify).catch(() => console.error('Timer unavailable'))
  const backup = () => {
    try { daily(dir, now()) } catch { console.error('Backup unavailable') }
  }
  backup()
  const backups = setInterval(backup, 60 * 60_000)
  const timers = setInterval(tick, 500)
  server.on('close', () => {
    clearInterval(backups)
    clearInterval(timers)
    db.close()
  })
  return { server, db, tick, backup }
}
