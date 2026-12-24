import init from 'sql.js/dist/sql-wasm-browser.js'
import module from '../../build/compileSync/js/main/productionExecutable/kotlin/Badansazi-web-core.js'
import { indexedDBPort } from './persistence.mjs'
import { rowStore, diff, identity } from './rows.mjs'
import { collisions } from './collisions.mjs'
import { inspect } from './backup.mjs'

export { indexedDBPort }
export const { loadEntry } = module.tech.levian.body.data
const { browserStore, stage } = module.tech.levian.body.data
const ok = { type: 'Ok' }
const failed = cause => ({ type: 'Failed', cause })
const publicValue = value => JSON.parse(JSON.stringify(value), (key, v) =>
  v?.code && Array.isArray(v.args) ? { ...v, careful: v.args.find(a => a.type === "Caution")?.careful ?? null } :
  key === 'missedWeek' || key === 'missedTrainingDate' || key === 'fullSetsByMuscle' ? undefined :
  key === 'type' && typeof v === 'string' && v.startsWith('tech.levian.body.model.') ? v.split('.').pop() : v)

class TooLarge extends Error {}
// Reserve the envelope, UUID, ISO time, maximum cursor and device ID.
// Only imports can span transactions. Persist all chunks in the same IDB commit.
const budget = 4 * 1024 * 1024 - 2048
function transactions(changes, split, at, index) {
  const encoder = new TextEncoder()
  const entries = []
  let size = 0
  for (const change of changes) {
    const bytes = encoder.encode(JSON.stringify(change)).length + 1
    if (bytes > budget || (!split && size + bytes > budget)) throw new TooLarge()
    if (!size || size + bytes > budget) {
      entries.push({ id: crypto.randomUUID(), index: ++index, at, changes: [] })
      size = 0
    }
    entries.at(-1).changes.push(change)
    size += bytes
  }
  if (entries.length > 1) for (const entry of entries) entry.group = entries[0].id
  return entries
}

async function post(body) {
  const response = await fetch('/api/sync', {
    method: 'POST', credentials: 'same-origin', mode: 'same-origin', redirect: 'error', cache: 'no-store',
    headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  })
  return { status: response.status, data: response.ok ? await response.json() : null,
    resetCursor: response.status === 409 && (await response.json()).error === 'reset_cursor' }
}

export async function createCore({
  port = indexedDBPort(), transport = post, autoSync = true, afterLogin = false,
  zone = null, now = () => new Date().toISOString(),
  deviceNumber, deviceId,
} = {}) {
  port = await port
  const wasm = new URL('./sql-wasm-browser.wasm', import.meta.url)
  const sql = await init(wasm.protocol === 'file:'
    ? { wasmBinary: (await import('node:fs')).readFileSync(wasm) }
    : { locateFile: () => wasm.href })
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
  const committed = new Map(loaded.rows.map(change => [identity(change), change]))
  rows.track()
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
  publish(publicValue(await core.state(false)))

  function serialize(action) {
    const next = queue.then(() => closed ? failed('UNAVAILABLE') : action())
    queue = next.catch(() => {})
    return next
  }

  // Read one consistent snapshot after a sibling commit. Do not replay the
  // losing gesture against a different cursor or a changed questionnaire.
  async function catchUp() {
    if (!port.revision || await port.revision() === meta.revision) return false
    const fresh = await port.load()
    if (!fresh.meta) throw new Error('Storage unavailable')
    const next = new Map(fresh.rows.map(c => [identity(c), c]))
    raw.run('BEGIN')
    try {
      rows.apply(diff(committed, next))
      raw.run('DELETE FROM dirty')
      raw.run('COMMIT')
    } catch (error) {
      raw.run('ROLLBACK')
      throw error
    }
    committed.clear()
    for (const [key, value] of next) committed.set(key, value)
    meta = fresh.meta
    outbox = fresh.outbox
    preview = null
    core.resetId(rows.lastId(committed, meta.lastId))
    if (!syncing) status = outbox.length ? 'OFFLINE' : 'SYNCED'
    publish(publicValue(await core.state(false)))
    return true
  }
  port.watch?.(() => { void serialize(catchUp).catch(() => { status = 'ERROR'; publish() }) })

  function answerBasis(overlay) {
    const answers = new Map()
    for (const source of [committed, overlay]) for (const { table, key, row } of source.values()) {
      if (table !== 'AnswerRow') continue
      if (row) answers.set(key, row.answer)
      else answers.delete(key)
    }
    return JSON.stringify([...answers].sort())
  }

  // SQLite is private to this queue. Pre-render inside the transaction, publish
  // only on IDB completion, and discard all changes on exception or abort.
  async function atomic(action, sync, activeOnly = false) {
    const last = core.lastId()
    raw.run('BEGIN')
    let saving = false
    try {
      const result = publicValue(await action())
      const changes = rows.delta(committed)
      // Kotlin revokes prior approvals when answers change. Send that row
      // even when it did not differ from this device's unapproved baseline.
      if (!sync && changes.some(c => c.table === 'AnswerRow') && !changes.some(c => c.table === 'ScreeningRow')) {
        const screening = committed.get(identity({ table:'ScreeningRow', key:'1' }))
        if (screening) changes.push(screening)
      }
      const snapshot = sync && !changes.length ? state
        : { ...state, ...publicValue(await core.state(activeOnly)) }
      if (result.type === 'TakeOver') {
        const cursor = [...committed.values()].find(c => c.table === 'ActiveCursor')
        if (!cursor) throw new Error('No cursor')
        changes.push(cursor)
        result.type = 'Ok'
      }
      const cursor = changes.find(c => c.table === 'ActiveCursor')
      const next = { ...meta, revision: meta.revision + 1, lastId: rows.lastId(changes.filter(c => c.row), core.lastId()),
        owner: cursor ? (cursor.row ? meta.deviceId : null) : meta.owner, ...sync?.meta }
      const entries = !sync && changes.length
        ? transactions(changes, result.type === 'Restored', now(), Math.max(meta.revision, outbox.at(-1)?.index ?? 0))
        : []
      if (entries.length && result.type !== 'Restored') {
        if (changes.some(c => c.table === 'ScreeningRow') && !changes.some(c => c.table === 'AnswerRow'))
          entries[0].basis = answerBasis(changes)
        const workout = changes.find(c => c.table === 'Workout')
        if (workout) entries[0].priorWorkout = committed.get(identity(workout))
        entries[0].created = changes.filter(c => c.row && ['Workout','SetLog','PainRow'].includes(c.table)
          && !committed.has(identity(c))).map(identity)
      }
      if (sync || entries.length) {
        saving = true
        await port.commit({ changes, meta: next, append: sync?.append ?? entries[0] ?? null,
          remove: sync?.remove, replace: sync?.replace ?? entries.slice(1) })
        meta = next
        outbox = sync ? sync.pending : [...outbox, ...entries]
      }
      raw.run('COMMIT')
      for (const change of changes) {
        if (change.row) committed.set(identity(change), change)
        else committed.delete(identity(change))
      }
      core.resetId(next.lastId)
      if (result.type === 'Restored') preview = null
      publish(snapshot)
      if (entries.length && autoSync) void synchronize()
      return result
    } catch (error) {
      raw.run('ROLLBACK')
      core.invalidate()
      core.resetId(last)
      if (saving) await catchUp().catch(() => {})
      if (error instanceof TooLarge) return failed('TOO_LARGE')
      return failed(saving ? 'SAVE_FAILED' : 'INVALID_INPUT')
    }
  }

  async function local(c) {
    if (c.type === 'cancelImport') { preview = null; publish(); return ok }
    if (c.type === 'refresh') {
      if (await catchUp()) return ok
      publish(publicValue(await core.state(false)))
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
    if (remote() && !['takeOver','substitutes','loadStep','planDay'].includes(c.type))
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
    const activeOnly = !!state.active && ['logWarmup', 'logSet', 'finishCluster', 'logClusterPart',
      'skip', 'adjust', 'editSet', 'undo', 'deleteSet', 'skipSlot', 'swap', 'answerDrop'].includes(c.type)
    return atomic(() => core.dispatch(c), null, activeOnly)
  }

  // Never hold the local action queue during fetch. Rebase the response on
  // the *current* pending queue, including edits made while it was in flight.
  async function reconcile(changes, applied, cursor, reset) {
    if (meta.ready && !reset && !changes.length && !applied.size && meta.cursor === cursor) return ok
    const pending = [], remove = [], replace = []
    const latest = new Map()
    if (reset) {
      for (const [id, { table, key }] of committed) latest.set(id, { table, key, row: null })
    }
    let owner = reset ? null : meta.owner
    let foreignCursor = false
    let serverSession = reset ? null : meta.serverSession ?? null
    const affected = new Set()
    const incoming = new Set()
    for (const { table, key, row, deviceId } of changes) {
      if (deviceId !== meta.deviceId && row) incoming.add(identity({table,key}))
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
    const remaining = outbox.filter(e => !applied.has(e.id))
    const {workout, remap} = collisions(remaining, incoming,
      rows.lastId(changes.filter(c => c.row), meta.lastId), latest)
    const localId = workout(state.active?.id)
    const historyOnly = new Set()
    const displaced = foreignCursor && serverSession && localId && !affected.has(String(localId)) &&
      outbox.some(entry => entry.changes.some(c => c.table === 'Workout' && c.key === String(state.active?.id)))
    for (let entry of outbox) {
      if (applied.has(entry.id)) { remove.push(entry.index); continue }
      // A pending clearance or specialist confirmation was given for a
      // specific questionnaire. Never transfer it to a different one.
      if (entry.basis && entry.basis !== answerBasis(latest)) {
        entry = {...entry, changes:entry.changes.filter(c => c.table !== 'ScreeningRow')}
        if (!entry.changes.length) { remove.push(entry.index); continue }
        replace.push(entry)
      }
      const mapped = entry.changes.map(remap)
      const created = mapped.filter((_,i) => entry.created?.includes(identity(entry.changes[i]))).map(identity)
      if (foreignCursor) {
        // A stale offline cursor must not steal the session back. Unique
        // SetLog and PainRow keys remain in the original order as history.
        const keep = mapped.filter(c => {
          if (c.table === 'LogReceipt' && affected.has(String(JSON.parse(c.key)[0]))) {
            // A receipt is a lock on a live position, not exercise history.
            if (!latest.has(identity(c))) latest.set(identity(c), {...c,row:null})
            return false
          }
          if (c.table === 'Workout' && affected.has(c.key)) {
            if (!latest.has(identity(c)) && entry.priorWorkout) latest.set(identity(c), entry.priorWorkout)
            return false
          }
          if (c.table === 'ActiveCursor') return !serverSession && c.row && !affected.has(String(c.row.sessionId))
          return true
        }).map(c => {
          if (c.table !== 'SetLog' || !c.row || !affected.has(String(c.row.sessionId))) return c
          if (created.includes(identity(c))) historyOnly.add(c.key)
          if (!historyOnly.has(c.key)) return c
          // Reserve the last revision for historical tokens. Kotlin undo
          // deletes every DONE record with a matching live token.
          const token = JSON.stringify({...JSON.parse(c.row.token), revision: 2147483647})
          return {...c, row:{...c.row, token}}
        })
        if (!keep.length) { remove.push(entry.index); continue }
        entry = { ...entry, changes: keep, created }
        replace.push(entry)
      } else if (mapped.some((c,i) => c.key !== entry.changes[i].key || c.row !== entry.changes[i].row)) {
        entry = { ...entry, changes: mapped, created }
        replace.push(entry)
      }
      pending.push(entry)
      for (const change of entry.changes) {
        latest.set(identity(change), change)
        if (change.table === 'ActiveCursor') owner = change.row ? meta.deviceId : null
      }
    }
    const batch = { meta: { cursor, ready: true, owner, serverSession, reset: false }, pending, remove, replace }
    return atomic(async () => {
      // A restored snapshot may predate a synced workout with unsent sets.
      // Replay just the required parent, never its already-synced set history.
      // Give it a separate ID so retries of the original entries stay idempotent.
      if (reset && pending.length) {
        const parents = new Map()
        for (const { changes } of pending) for (const { row } of changes) {
          const ref = row?.sessionId ?? row?.afterSessionId
          if (ref == null) continue
          const id = identity({ table: 'Workout', key: String(ref) })
          const parent = committed.get(id)
          if (parent && !latest.get(id)?.row) parents.set(id, parent)
        }
        for (const [id, parent] of parents) {
          let change = parent
          if (parent.row.id === localId && serverSession && serverSession !== localId) {
            await core.dispatch({ type: 'finish' })
            change = rows.read().get(id)
          }
          latest.set(id, change)
          const [entry] = transactions([change], false, now(), pending[0].index - 2)
          pending.unshift(entry)
          replace.push(entry)
        }
      }
      if (displaced) {
        await core.dispatch({ type: 'finish' })
        const closedWorkout = remap(rows.read().get(identity({ table: 'Workout', key: String(state.active.id) })))
        latest.set(identity(closedWorkout), closedWorkout)
        batch.append = transactions([closedWorkout], false, now(), Math.max(meta.revision, outbox.at(-1)?.index ?? 0))[0]
        pending.push(batch.append)
      }
      const before = displaced ? rows.read() : committed
      const updates = [...latest].filter(([id, change]) =>
        JSON.stringify(before.get(id)?.row ?? null) !== JSON.stringify(change.row)).map(([, change]) => change)
      if (updates.length) rows.apply(updates)
      return ok
    }, batch)
  }

  async function exchange() {
    status = 'SYNCING'
    publish()
    let pull = true
    try {
      await serialize(catchUp)
      exchangeLoop: do {
        const startingCursor = meta.cursor
        const group = outbox[0]?.group
        const sending = pull ? [] : group ? outbox.filter(e => e.group === group) : outbox.slice(0,1)
        let part = 0
        const reset = !!meta.reset
        let cursor = reset ? 0 : meta.cursor, more, rebase = false
        const changes = [], applied = new Set()
        do {
          const chunk = more ? [] : sending.slice(part,part+1).map(({id,at,changes}) => ({id,at,changes}))
          const upload = chunk.length && sending.length > 1 ? {id:sending[0].id,part,total:sending.length} : undefined
          const response = await transport({deviceId:meta.deviceId,schema:7,cursor,guarded:true,upload,transactions:chunk})
          if (response.status !== 200) {
            if (response.status === 409 && response.resetCursor && !reset) {
              await markReset()
              pull = true
              continue exchangeLoop
            }
            if (response.status === 401 && !meta.reset) await markReset()
            status = ({ 401: 'LOGIN_EXPIRED', 409: 'SCHEMA_CONFLICT', 413: 'TOO_LARGE' })[response.status] ?? 'ERROR'
            return failed('SYNC_FAILED')
          }
          const page = response.data
          if (page.staged) {
            if (!upload || ++part >= sending.length) throw new Error('Invalid upload acknowledgement')
            more = false
            continue
          }
          part = sending.length
          if (page.rebase && page.cursor > cursor) rebase = true
          if (!Number.isSafeInteger(page.cursor) || page.cursor < cursor || (page.more && page.cursor === cursor))
            throw new Error('Invalid cursor')
          for (const id of page.applied) if (sending.some(t => t.id === id)) applied.add(id)
          for (const change of page.changes) {
            if (!Number.isSafeInteger(change.seq) || change.seq <= cursor || change.seq > page.cursor)
              throw new Error('Invalid change sequence')
            // A previous POST may have committed before its response was lost.
            if (change.deviceId === meta.deviceId && change.receipt) applied.add(change.receipt)
            changes.push(change)
            cursor = change.seq
          }
          cursor = page.cursor
          more = page.more
        } while (more || part < sending.length)
        if (sending.length && !rebase && sending.some(e => !applied.has(e.id))) { status = 'ERROR'; return failed('SYNC_FAILED') }
        const result = await serialize(() => {
          if (meta.cursor !== startingCursor || reset !== !!meta.reset) return {type:'Retry'}
          return reconcile(changes, applied, cursor, reset)
        })
        if (result.type === 'Retry') { pull = true; continue }
        if (result.type !== 'Ok') {
          status = result.cause === 'TOO_LARGE' ? 'TOO_LARGE' : 'ERROR'
          return result
        }
        pull = false
      } while ((pull || outbox.length) && !closed)
      status = 'SYNCED'
      return ok
    } catch (error) {
      status = error instanceof TooLarge ? 'TOO_LARGE' : 'OFFLINE'
      return failed('SYNC_FAILED')
    } finally { publish() }
  }
  function markReset() {
    return serialize(async () => {
      meta.reset = true
      const next = { ...meta, revision: meta.revision + 1 }
      await port.commit({ changes: [], meta: next, append: null })
      meta = next
    })
  }
  async function loginSync() {
    await syncing
    if (!meta.reset) await markReset()
    return synchronize()
  }
  function synchronize() {
    if (!syncing) syncing = Promise.resolve().then(exchange).finally(() => { syncing = null })
    return syncing
  }
  if (afterLogin) await markReset()
  if (autoSync) void synchronize()
  return {
    getState: () => state,
    subscribe(fn) { listeners.add(fn); fn(state); return () => listeners.delete(fn) },
    dispatch(c) {
      if (c.type === 'loginSync') return loginSync()
      return c.type === 'sync' ? synchronize() : serialize(() => local(c))
    },
    close() { closed = true; clearTimeout(timer); listeners.clear(); return queue.then(() => { raw.close(); port.close?.() }) },
  }
}
