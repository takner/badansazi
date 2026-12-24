import init from 'sql.js/dist/sql-asm-memory-growth.js'
import module from '../../build/compileSync/js/main/productionExecutable/kotlin/Badansazi-web-core.js'
import { indexedDBPort } from './persistence.mjs'
import { rowStore, diff, identity } from './rows.mjs'
import { inspect } from './backup.mjs'

export { indexedDBPort }
const { browserStore, stage } = module.tech.levian.body.data
const ok = { type: 'Ok' }
const failed = cause => ({ type: 'Failed', cause })
const publicValue = value => JSON.parse(JSON.stringify(value), (key, v) =>
  key === 'type' && typeof v === 'string' && v.startsWith('tech.levian.body.model.') ? v.split('.').pop() : v)

async function post(body) {
  const response = await fetch('/api/sync', {
    method: 'POST', credentials: 'same-origin', mode: 'same-origin', redirect: 'error', cache: 'no-store',
    headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  })
  return { status: response.status, data: response.ok ? await response.json() : null }
}

export async function createCore({
  port = indexedDBPort(), transport = post, autoSync = true,
  zone = Intl.DateTimeFormat().resolvedOptions().timeZone, now = () => new Date().toISOString(),
  deviceNumber, deviceId,
} = {}) {
  port = await port
  const sql = await init()
  const raw = new sql.Database()
  const loaded = await port.load()
  let meta = loaded.meta ?? {
    revision: 0, lastId: 0, cursor: 0, ready: false, owner: null, deviceId: deviceId ?? crypto.randomUUID(),
    deviceNumber: deviceNumber ?? crypto.getRandomValues(new Uint32Array(1))[0] % 1000,
  }
  if (!Number.isInteger(meta.deviceNumber) || meta.deviceNumber < 0 || meta.deviceNumber > 999)
    throw new RangeError('deviceNumber')
  const core = browserStore(sql, raw, meta.deviceNumber, zone, now)
  const rows = rowStore(raw, core.tables)
  raw.run('BEGIN')
  rows.apply(loaded.rows)
  raw.run('COMMIT')
  let committed = rows.read()
  let outbox = loaded.outbox
  core.resetId(rows.lastId(committed, meta.lastId))
  let state, preview, syncing, closed = false
  let timer
  function scheduleExpiry(snapshot) {
    clearTimeout(timer)
    if (snapshot.timer.type !== 'Running') return
    // Countdown and feedback belong to the shell. Refresh the repository's
    // finished/undo state when the persisted deadline passes.
    const remaining = Date.parse(snapshot.timer.endsAt) - Date.parse(now())
    if (remaining > 0) {
      timer = setTimeout(() => { if (!closed) void serialize(() => local({ type: 'refresh' })) },
        Math.min(remaining + 1, 2147483647))
      timer.unref?.()
    }
  }
  let status = meta.ready ? (outbox.length ? 'OFFLINE' : 'SYNCED') : 'NEVER_SYNCED'
  let queue = Promise.resolve()
  const listeners = new Set()
  const remote = () => !!meta.owner && meta.owner !== meta.deviceId
  function publish(snapshot = state) {
    state = { ...snapshot, importPreview: preview?.info ?? null, sync: {
      status, pending: outbox.length, ready: meta.ready, otherDeviceActive: remote(),
    } }
    scheduleExpiry(snapshot)
    for (const fn of listeners) {
      try { fn(state) } catch { /* A view exception cannot turn a committed write into a failed one. */ }
    }
  }
  publish(publicValue(await core.state()))

  function serialize(action) {
    const next = queue.then(() => closed ? failed('UNAVAILABLE') : action())
    queue = next.catch(() => {})
    return next
  }

  // SQLite is private to this queue. Pre-render inside the transaction, publish
  // only on IDB completion, and discard all changes on exception or abort.
  async function atomic(action, sync) {
    const last = core.lastId()
    raw.run('BEGIN')
    let saving = false
    try {
      const result = publicValue(await action())
      const snapshot = publicValue(await core.state())
      const after = rows.read()
      const changes = diff(committed, after)
      if (result.type === 'TakeOver') {
        const cursor = [...after.values()].find(c => c.table === 'ActiveCursor')
        if (!cursor) throw new Error('No cursor')
        changes.push(cursor)
        result.type = 'Ok'
      }
      const cursor = changes.find(c => c.table === 'ActiveCursor')
      const next = { ...meta, revision: meta.revision + 1, lastId: rows.lastId(after, core.lastId()),
        owner: cursor ? (cursor.row ? meta.deviceId : null) : meta.owner, ...sync?.meta }
      const append = sync?.append ?? (!sync && changes.length
        ? { index: next.revision, id: crypto.randomUUID(), at: now(), changes } : null)
      if (sync || append) {
        saving = true
        await port.commit({ changes, meta: next, append, remove: sync?.remove, replace: sync?.replace })
        meta = next
        outbox = sync ? sync.pending : [...outbox, append]
      }
      raw.run('COMMIT')
      committed = after
      core.resetId(next.lastId)
      if (result.type === 'Restored') preview = null
      publish(snapshot)
      if (append && autoSync) void synchronize()
      return result
    } catch {
      raw.run('ROLLBACK')
      core.resetId(last)
      return failed(saving ? 'SAVE_FAILED' : 'INVALID_INPUT')
    }
  }

  async function local(c) {
    if (c.type === 'cancelImport') { preview = null; publish(); return ok }
    if (c.type === 'refresh') {
      publish(publicValue(await core.state()))
      return ok
    }
    if (!meta.ready) return failed('INITIAL_SYNC_REQUIRED')
    if (c.type === 'inspect') {
      preview = null
      const staged = await inspect(c.file, c.password, stage, sql, rows.read)
      if (!staged.error) preview = staged
      publish()
      return staged.error ? failed(staged.error) : { type: 'Valid', info: staged.info }
    }
    if (remote() && !['takeOver','substitutes','loadStep','preview'].includes(c.type))
      return failed('OTHER_DEVICE_ACTIVE')
    if (c.type === 'restore') {
      if (!preview) return failed('PREVIEW_REQUIRED')
      if (!c.confirmed || ((state.history.length || state.active) && !c.exportDownloaded))
        return failed('CONFIRM_EXPORT_REQUIRED')
      return atomic(() => {
        rows.apply(diff(committed, preview.rows))
        return { type: 'Restored', info: preview.info }
      })
    }
    if (c.type === 'takeOver') return remote() ? atomic(() => ({ type: 'TakeOver' })) : ok
    return atomic(() => core.dispatch(c))
  }

  // Never hold the local action queue during fetch. Rebase the response on
  // the *current* pending queue, including edits made while it was in flight.
  async function reconcile(changes, applied, cursor) {
    const pending = [], remove = [], replace = []
    const latest = new Map()
    let owner = meta.owner
    let foreignCursor = false
    let serverSession = meta.serverSession ?? null
    const affected = new Set()
    for (const { table, key, row, deviceId } of changes) {
      latest.set(identity({ table, key }), { table, key, row })
      if (table === 'ActiveCursor') {
        if (serverSession != null) affected.add(String(serverSession))
        serverSession = row?.sessionId ?? null
        if (serverSession != null) affected.add(String(serverSession))
        owner = row ? deviceId : null
        foreignCursor = deviceId !== meta.deviceId
      }
    }
    // Concurrent offline starts have different workout IDs. Close our local
    // workout with the shared session controller before installing the winner.
    const localId = state.active?.id
    const displaced = foreignCursor && serverSession && localId && !affected.has(String(localId))
    for (let entry of outbox) {
      if (applied.has(entry.id)) { remove.push(entry.index); continue }
      if (foreignCursor) {
        // A stale offline cursor must not steal the session back. Unique
        // SetLog and PainRow keys remain in the original order as history.
        const keep = entry.changes.filter(c => {
          if (c.table === 'Workout') return !affected.has(c.key)
          if (c.table === 'ActiveCursor') return !serverSession && c.row && !affected.has(String(c.row.sessionId))
          return true
        })
        if (!keep.length) { remove.push(entry.index); continue }
        if (keep.length !== entry.changes.length) {
          entry = { ...entry, changes: keep }
          replace.push(entry)
        }
      }
      pending.push(entry)
      for (const change of entry.changes) {
        latest.set(identity(change), change)
        if (change.table === 'ActiveCursor') owner = change.row ? meta.deviceId : null
      }
    }
    const batch = { meta: { cursor, ready: true, owner, serverSession }, pending, remove, replace }
    return atomic(async () => {
      if (displaced) {
        await core.dispatch({ type: 'finish' })
        const closedWorkout = rows.read().get(identity({ table: 'Workout', key: String(localId) }))
        latest.set(identity(closedWorkout), closedWorkout)
        batch.append = { id: crypto.randomUUID(), at: now(), index: meta.revision + 1, changes: [closedWorkout] }
        pending.push(batch.append)
      }
      rows.apply(latest.values())
      return ok
    }, batch)
  }

  async function exchange() {
    status = 'SYNCING'
    publish()
    let pull = true
    try {
      do {
        const sending = pull ? [] : outbox.slice(0, 1).map(({ id, at, changes }) => ({ id, at, changes }))
        let cursor = meta.cursor, more
        const changes = [], applied = new Set()
        do {
          const response = await transport({ deviceId: meta.deviceId, schema: 6, cursor, transactions: more ? [] : sending })
          if (response.status !== 200) {
            status = response.status === 401 ? 'LOGIN_EXPIRED' : response.status === 409 ? 'SCHEMA_CONFLICT' : 'ERROR'
            return failed('SYNC_FAILED')
          }
          const page = response.data
          if (!Number.isSafeInteger(page.cursor) || page.cursor < cursor || (page.more && page.cursor === cursor))
            throw new Error('Invalid cursor')
          for (const id of page.applied) if (sending.some(t => t.id === id)) applied.add(id)
          for (const change of page.changes) {
            if (!Number.isSafeInteger(change.seq) || change.seq <= cursor || change.seq > page.cursor)
              throw new Error('Invalid change sequence')
            changes.push(change)
            cursor = change.seq
          }
          cursor = page.cursor
          more = page.more
        } while (more)
        if (sending.length && !applied.size) { status = 'ERROR'; return failed('SYNC_FAILED') }
        const result = await serialize(() => reconcile(changes, applied, cursor))
        if (result.type !== 'Ok') { status = 'ERROR'; return result }
        pull = false
      } while (outbox.length && !closed)
      status = 'SYNCED'
      return ok
    } catch {
      status = 'OFFLINE'
      return failed('SYNC_FAILED')
    } finally { publish() }
  }
  function synchronize() {
    if (!syncing) syncing = Promise.resolve().then(exchange).finally(() => { syncing = null })
    return syncing
  }
  if (autoSync) void synchronize()
  return {
    getState: () => state,
    subscribe(fn) { listeners.add(fn); fn(state); return () => listeners.delete(fn) },
    dispatch(c) { return c.type === 'sync' ? synchronize() : serialize(() => local(c)) },
    close() { closed = true; clearTimeout(timer); listeners.clear(); return queue.then(() => { raw.close(); port.close?.() }) },
  }
}
