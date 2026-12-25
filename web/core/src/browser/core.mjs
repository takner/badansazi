import pictures from '../../../../core/data/src/main/assets/media/moves/manifest.json'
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
const variants = pictures.filter(p => p.minStep).sort((a,b) => b.minStep-a.minStep)
function picture(block) {
  const variant = variants.find(p => p.moveId === block.moveId && block.step >= p.minStep)
  const picture = variant?.file.replace(/\.webp$/, '') ?? block.moveId
  const pictureEasier = block.kind === 'BALANCE' && block.step > 1 && !variant
  return {...block,picture,pictureEasier}
}
const publicValue = value => JSON.parse(JSON.stringify(value), (key, v) =>
  v?.moveId && v.kind && v.step ? picture(v) :
  v?.code && Array.isArray(v.args) ? { ...v, careful: v.args.find(a => a.type === "Caution")?.careful ?? null } :
  key === 'missedWeek' || key === 'missedTrainingDate' || key === 'fullSetsByMuscle' ? undefined :
  key === 'type' && typeof v === 'string' && v.startsWith('tech.levian.body.model.') ? v.split('.').pop() : v)

// Owner history must be protected even on a device with no completed gym sessions.
const protectedTables = new Set(['Workout','ActiveCursor','SetLog','PainRow','ExercisePain','GoalRow',
  'MeasureRow','FoodSettings','FoodEdit','MealEntry','PauseRow','MoveRow'])
function needsExport(rows) {
  for (const {table,row} of rows.values())
    if (protectedTables.has(table) || (table === 'ExtraRow' && row.sessionId !== 0)) return true
  return false
}

const format = 1
// 2ae90e3 stamped ordinary actions with created (even edits got []).
// Restore was the only snapshot diff. A legacy rebase could add an empty
// created list to it, but never made a Workout deletion an ordinary action.
function legacyRestore(e) {
  return !e.format && (e.restore || e.group || !e.created ||
    e.changes.some(c => c.table === 'Workout' && (!c.row ||
      (!e.created.includes(identity(c)) && e.changes.some(x=>x.table==='ProfileRow')))))
}

const clearCursor = {table:'ActiveCursor',key:'1',row:null}
const live = row => row?.status === 'ACTIVE' && row.endedAt == null
const parentKey = sessionId => identity({table:'Workout',key:String(sessionId)})

class TooLarge extends Error {}
// Reserve the envelope, UUID, ISO time, maximum cursor and device ID.
// Only imports can span transactions. Persist all chunks in the same IDB commit.
const budget = 4 * 1024 * 1024 - 2048
function transactions(changes, split, at, index) {
  const encoder = new TextEncoder()
  const entries = []
  let size = 0
  for (const change of changes) {
    // Reserve room for the insert mark added to the wire copy.
    const bytes = encoder.encode(JSON.stringify(change)).length + 1 +
      (change.table === 'SetLog' && change.row ? ',"insert":true'.length : 0)
    if (bytes > budget || (!split && size + bytes > budget)) throw new TooLarge()
    if (!size || size + bytes > budget) {
      entries.push({ format, id: crypto.randomUUID(), index: ++index, at, changes: [] })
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
  // A pre-upgrade snapshot can itself contain a dangling cursor. Never
  // render it, even offline or before SQLite checks foreign keys.
  const saved = loaded.rows.find(c => c.table === 'ActiveCursor')
  if (saved && !loaded.rows.some(c => c.table === 'Workout' && c.row.id === saved.row.sessionId && live(c.row))) {
    loaded.rows = loaded.rows.filter(c => c !== saved)
    const [repair] = transactions([clearCursor], false, now(), Math.max(meta.revision, loaded.outbox.at(-1)?.index ?? 0))
    meta = {...meta, revision:meta.revision+1, owner:null}
    await port.commit({changes:[clearCursor],meta,append:repair})
    loaded.outbox.push(repair)
  }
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
    if (snapshot.active?.expired) return
    const rest = snapshot.timer.type === 'Running' ? snapshot.active?.restOfferUntil ?? snapshot.timer.endsAt : null
    const deadline = rest ?? snapshot.active?.expiresAt
    if (!deadline) return
    // Countdown and feedback belong to the shell. Refresh the repository's
    // finished/undo state when the persisted deadline passes.
    const remaining = Date.parse(deadline) - Date.parse(now())
    if (remaining >= 0) {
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
    // The download is a server snapshot. A locally changed copy has no matching
    // export until all its transactions have been acknowledged.
    const restoreRevision = outbox.length || meta.reset ? 'pending:' + meta.revision
      : meta.restoreRevision ?? String(meta.cursor)
    state = { ...snapshot, restoreDropped: !!meta.restoreDropped, restoreRevision, restoreNeedsExport: needsExport(committed), importPreview: preview?.info ?? null, sync: {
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
  async function atomic(action, sync, activeOnly = false, command = null) {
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
      // A positive answer is an event even though NEEDS_CHECK is unchanged.
      // Reassert the existing row so other replicas can see it in the log.
      if (command?.type === 'answerStillInPain' && command.yes === true && result.type === 'Ok' &&
          !state.active?.painEvents.some(p => p.exerciseId === command.exerciseId)) {
        const pain = committed.get(identity({table:'ExercisePain',key:command.exerciseId}))
        if (pain?.row.status === 'NEEDS_CHECK') changes.push(pain)
      }
      // A second report may have the same timestamp and already be suspended.
      for (const {table,row} of changes) if (!sync && table === 'PainRow' && row &&
          !changes.some(c=>c.table==='ExercisePain' && c.key===row.exerciseId)) {
        const status = committed.get(identity({table:'ExercisePain',key:row.exerciseId}))
        if (status) changes.push(status)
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
        // Keep the precise question answered, even for reports with the same wall clock.
        entries[0].painBasis = changes.filter(c => c.table === 'ExercisePain').map(c =>
          [c.key, painEvents(c.key, committed)])
        entries[0].priorRows = changes.filter(c => ['ExtraRow','ExercisePain','LogReceipt'].includes(c.table))
          .map(c => committed.get(identity(c)) ?? {...c,row:null})
        const workout = changes.find(c => c.table === 'Workout')
        if (workout) entries[0].priorWorkout = committed.get(identity(workout))
        entries[0].created = changes.filter(c => c.row && ['Workout','SetLog','PainRow'].includes(c.table)
          && !committed.has(identity(c))).map(identity)
      }
      if (result.type === 'Restored') for (const entry of entries) {
        entry.restore = true
        entry.confirmedRevision = meta.restoreRevision
        // Another device can append work to one of these visits before we push.
        entry.priorRows = entry.changes.filter(c => c.table === 'Workout' && !c.row)
          .map(c => committed.get(identity(c)))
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

  const continuation = new Set(['logWarmup','logSet','logClusterPart','finishCluster','undo','reportPain',
    'finishExtra','skipExtra','swap','skipSlot','adjust','skip','answerDrop','takeOver'])
  const expired = () => state.active && Date.parse(now()) >= Date.parse(state.active.expiresAt)
  async function local(c) {
    if (c.type === 'dismissRestoreNotice') {
      const next = {...meta, restoreDropped:false, revision:meta.revision+1}
      await port.commit({changes:[],meta:next})
      meta = next
      publish()
      return ok
    }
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
    if (c.type === 'restore' && state.restoreNeedsExport &&
        (outbox.length || meta.reset || c.exportedRevision !== state.restoreRevision)) return failed('EXPORT_OUTDATED')
    if (expired() && !state.active.expired) publish(publicValue(await core.state(false)))
    if (state.active?.expired && continuation.has(c.type)) return failed('VISIT_EXPIRED')
    if (remote() && !(state.active?.expired && ['finish','editSet','deleteSet'].includes(c.type)) && !['takeOver','substitutes','loadStep','planDay'].includes(c.type))
      return failed('OTHER_DEVICE_ACTIVE')
    if (c.type === 'restore') {
      if (!preview) return failed('PREVIEW_REQUIRED')
      if (!c.confirmed)
        return failed('CONFIRM_EXPORT_REQUIRED')
      return atomic(() => {
        rows.apply(diff(committed, preview.rows))
        return { type: 'Restored', info: preview.info }
      })
    }
    if (c.type === 'takeOver') return remote() ? atomic(() => ({ type: 'TakeOver' })) : ok
    const activeOnly = !!state.active && c.rating !== 'PAIN' && ['logWarmup', 'logSet', 'finishCluster', 'logClusterPart',
      'skip', 'adjust', 'editSet', 'undo', 'deleteSet', 'skipSlot', 'swap', 'answerDrop'].includes(c.type)
    return atomic(() => core.dispatch(c), null, activeOnly, c)
  }

  function painEvents(exercise, view) {
    const events = []
    for (const c of view.values()) if (c.table === 'PainRow' && c.row?.exerciseId === exercise)
      events.push(c.key)
    return events.sort()
  }

  // Never hold the local action queue during fetch. Rebase the response on
  // the *current* pending queue, including edits made while it was in flight.
  async function reconcile(changes, applied, cursor, reset, restoreRevision) {
    if (meta.ready && !reset && !changes.length && !applied.size && meta.cursor === cursor && meta.restoreRevision === restoreRevision && !outbox.length) return ok
    const pending = [], remove = [], replace = []
    const latest = new Map()
    if (reset) {
      for (const [id, { table, key }] of committed) latest.set(id, { table, key, row: null })
    }
    let owner = reset ? null : meta.owner
    let foreignCursor = false
    let serverSession = reset ? null : meta.serverSession ?? null
    const blocked = new Set()
    const affected = new Set()
    const incoming = new Set()
    for (const { table, key, row, deviceId } of changes) {
      // A clearance predating an unseen affirmative answer loses, even if
      // both refer to exactly the same PainRow. A later informed no is valid.
      if (deviceId !== meta.deviceId && table === 'ExercisePain' &&
          ['NEEDS_CHECK','SUSPENDED'].includes(row?.status)) blocked.add(key)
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
    // A cursor is authoritative only with a live parent. If our own
    // finish is still queued, use the parent from before that finish.
    if (serverSession != null) {
      const id = parentKey(serverSession)
      const before = outbox.find(e => e.priorWorkout?.row?.id === serverSession)?.priorWorkout
      const parent = latest.get(id) ?? (reset ? null : before ?? committed.get(id))
      if (!live(parent?.row)) {
        serverSession = owner = null
        foreignCursor = false
      }
    }
    let restoreDropped = !!meta.restoreDropped
    const remaining = outbox.filter(e => {
      if (!applied.has(e.id) && !legacyRestore(e)) return true
      if (!applied.has(e.id)) restoreDropped = true
      remove.push(e.index)
      return false
    })
    const {workout, remap, painId} = collisions(remaining, incoming,
      rows.lastId(changes.filter(c => c.row), meta.lastId), latest)
    const localId = workout(state.active?.id)
    // Rebase owner events independently of cursor authority. Only the winning
    // cursor can change a live plan, its receipts, or its automatic finish skips.
    // Durable logs keep their own identity. Completion beats an open/skip snapshot.
    const displaced = foreignCursor && serverSession && localId && !affected.has(String(localId)) &&
      remaining.some(entry => entry.changes.some(c => c.table === 'Workout' && c.key === String(state.active?.id)))
    const view = new Map(committed)
    for (const entry of remaining.toReversed()) {
      for (const change of entry.changes) if (entry.created?.includes(identity(change))) view.delete(identity(change))
      for (const c of entry.priorRows ?? []) {
        if (!latest.has(identity(c))) view.set(identity(c), c)
      }
    }
    for (const [id,c] of latest) view.set(id,c)
    const unseenWork = new Set([...latest.values()].filter(c => c.row && incoming.has(identity(c)) &&
      ['SetLog','PainRow','ExtraRow'].includes(c.table)).map(c=>String(c.row.sessionId)))
    const accepted = new Set()
    for (let entry of remaining) {
      const mapped = entry.changes.map(remap)
      const created = mapped.filter((_,i) => entry.created?.includes(identity(entry.changes[i]))).map(identity)
      const painBasis = entry.painBasis?.map(([key,events])=>[key,events.map(painId).sort()])
      const basis = new Map(painBasis ?? [])
      const finish = mapped.find(c => c.table === 'Workout' && c.row?.endedAt)
      const rejectFinish = foreignCursor && finish && affected.has(finish.key)
      const keep = []
      // A full login pull can include the entire snapshot already confirmed
      // by the owner. Those rows are not intervening writes.
      const confirmed = entry.restore && entry.confirmedRevision === restoreRevision
      for (let c of mapped) {
        const id = identity(c)
        const prior = view.get(id)
        if (confirmed) {
          keep.push(c)
          continue
        }
        if (entry.restore) {
          // Confirmation covers only the restoring device's snapshot.
          if (incoming.has(id) && ['SetLog','PainRow','ExtraRow','ExercisePain'].includes(c.table)) continue
          if (c.table === 'Workout' && !c.row && prior?.row && unseenWork.has(c.key)) {
            c = prior.row.status === 'ACTIVE'
              ? {...prior,row:{...prior.row,status:'INCOMPLETE',endedAt:entry.at}} : prior
          }
        }
        if (c.table === 'ScreeningRow' && entry.basis && entry.basis !== answerBasis(latest)) continue
        if (c.table === 'Workout' && created.includes(id) && !affected.has(c.key)) accepted.add(c.key)
        // The view holds the last pulled row plus preceding queued writes.
        // A present row supersedes every earlier tombstone for this key.
        if (c.table === 'SetLog' && c.row && !entry.restore && !created.includes(id) &&
            !prior?.row && (reset || prior)) continue
        if (c.table === 'ActiveCursor' && c.row && !entry.restore) {
          const parent = parentKey(c.row.sessionId)
          const workout = mapped.find(x=>identity(x)===parent) ?? view.get(parent)
          if (!live(workout?.row) && (serverSession != null || !live(committed.get(parent)?.row))) continue
        }
        if (foreignCursor) {
          if (c.table === 'LogReceipt' && affected.has(String(JSON.parse(c.key)[0]))) {
            if (!latest.has(id)) latest.set(id,prior ?? {...c,row:null})
            continue
          }
          if (c.table === 'Workout' && affected.has(c.key)) {
            if (!latest.has(id) && (entry.priorWorkout || prior)) latest.set(id, entry.priorWorkout ?? prior)
            continue
          }
          if (c.table === 'ActiveCursor' &&
              (serverSession || !(c.row ? accepted.has(String(c.row.sessionId)) : finish && accepted.has(finish.key)))) continue
        }
        if (c.table === 'SetLog' && c.row && !entry.restore) {
          // Edits change values, never the assigned position. Concurrent
          // offline sets each need a distinct history-only revision.
          if (!created.includes(id) && prior?.row) {
            if (c.row.token !== prior.row.token) c = {...c,row:{...c.row,token:prior.row.token}}
          } else {
            const used = new Set()
            for (const other of view.values()) if (other.table === 'SetLog' &&
                other.row?.sessionId === c.row.sessionId && other.key !== c.key) used.add(other.row.token)
            if (used.has(c.row.token) || (foreignCursor && affected.has(String(c.row.sessionId)))) {
              const position = JSON.parse(c.row.token)
              position.revision = 2147483647
              while (used.has(JSON.stringify(position))) position.revision--
              c = {...c,row:{...c.row,token:JSON.stringify(position)}}
            }
          }
        }
        if (c.table === 'ExtraRow' && c.row?.sessionId) {
          const state = JSON.parse(c.row.detail).state
          const old = prior?.row && JSON.parse(prior.row.detail).state
          if ((rejectFinish && state === 'SKIPPED') || (old === 'DONE' && state !== 'DONE') ||
              (state === 'OPEN' && old === 'SKIPPED')) {
            latest.set(id,prior ?? {...c,row:null})
            continue
          }
        }
        if (c.table === 'ExercisePain' && c.row && !entry.restore) {
          const events = painEvents(c.key,view)
          const report = mapped.some(x=>x.table==='PainRow' && x.row?.exerciseId===c.key)
          const changed = basis.has(c.key) ? JSON.stringify(events)!==JSON.stringify(basis.get(c.key))
            : latest.has(id)
          const clearance = ['RETURNING','ACTIVE'].includes(c.row.status)
          const conflict = clearance ? blocked.has(c.key) : prior?.row?.status === 'SUSPENDED'
          if (!report && (changed || rejectFinish || conflict)) {
            latest.set(id,prior ?? {...c,row:null})
            continue
          }
          if (report && (changed && events.length || latest.get(id)?.row?.status==='SUSPENDED'))
            c = {...c,row:{...c.row,status:'SUSPENDED',lastEvent:[prior?.row?.lastEvent,c.row.lastEvent].filter(Boolean).sort().at(-1)}}
        }
        keep.push(c)
      }
      if (!keep.length) { remove.push(entry.index); continue }
      if (!entry.format || keep.length !== entry.changes.length || keep.some((c,i)=>c!==entry.changes[i])) {
        entry = {...entry,format,changes:keep,created,painBasis,priorRows:entry.priorRows?.map(remap)}
        replace.push(entry)
      }
      pending.push(entry)
      for (const change of keep) {
        latest.set(identity(change),change)
        view.set(identity(change),change)
        if (change.table === 'ActiveCursor') owner = change.row ? meta.deviceId : null
      }
    }
    const batch = { meta: { cursor, format, restoreRevision, restoreDropped, ready: true, owner, serverSession, reset: false }, pending, remove, replace }
    return atomic(async () => {
      // A restored snapshot may predate a synced workout with unsent sets.
      // Replay just the required parent, never its already-synced set history.
      // Give it a separate ID so retries of the original entries stay idempotent.
      if (pending.length) {
        const parents = new Map()
        for (const { changes } of pending) for (const { row } of changes) {
          const ref = row?.sessionId ?? row?.afterSessionId
          if (ref == null || ref <= 0) continue
          const id = identity({ table: 'Workout', key: String(ref) })
          const parent = committed.get(id)
          if (parent && latest.has(id) && !latest.get(id).row) parents.set(id, parent)
        }
        for (const [id, parent] of parents) {
          let change = parent
          if (parent.row.status === 'ACTIVE' && latest.get(identity({table:'ActiveCursor',key:'1'}))?.row?.sessionId !== parent.row.id)
            change = {...parent,row:{...parent.row,status:'INCOMPLETE',endedAt:now()}}
          latest.set(id, change)
          const [entry] = transactions([change], false, now(), pending[0].index - 2)
          pending.unshift(entry)
          replace.push(entry)
        }
      }
      if (displaced) {
        // Let Kotlin calculate the closed visit and its skips. Discard side
        // effects on the shared cursor and pain state before merging history.
        raw.run('SAVEPOINT displaced')
        await core.dispatch({ type: 'finish' })
        const closing = diff(committed, rows.read()).filter(c =>
          c.table === 'Workout' || c.table === 'ExtraRow').map(remap)
        raw.run('ROLLBACK TO displaced')
        raw.run('RELEASE displaced')
        for (const change of closing) latest.set(identity(change), change)
        batch.append = transactions(closing, false, now(), Math.max(meta.revision, pending.at(-1)?.index ?? 0))[0]
        pending.push(batch.append)
      }
      // Replay cursor ownership across each upload boundary. Older queues
      // sometimes retained an offline start but lost its finish tombstone.
      // Put it back inside the offending write, before the server validates it.
      let pointed = serverSession
      let repaired = false
      const parents = new Map(changes.filter(c => c.table === 'Workout').map(c => [c.key,c.row]))
      for (let i = 0; i < pending.length; i++) {
        const entry = pending[i]
        for (const c of entry.changes) {
          if (c.table === 'ActiveCursor') {
            pointed = c.row?.sessionId ?? null
            repaired = false
          }
          if (c.table === 'Workout') parents.set(c.key,c.row)
        }
        if (pointed == null || (entry.group && entry.group === pending[i+1]?.group)) continue
        const key = String(pointed)
        // A stale cursor-only update can precede the local tombstone.
        // Trust the confirmed server cursor until a queued workout changes it.
        const invalid = parents.has(key) ? !live(parents.get(key))
          : pointed !== serverSession && !live(committed.get(parentKey(pointed))?.row)
        if (invalid) {
          pending[i] = {...entry,changes:[...entry.changes,clearCursor]}
          if (entry === batch.append) batch.append = pending[i]
          else replace.push(pending[i])
          pointed = null
          repaired = true
        }
      }
      // A later queued start supersedes the earlier finish's tombstone.
      if (repaired) {
        latest.set(identity(clearCursor),clearCursor)
        batch.meta.owner = null
      }
      // A bad cursor may already be on the server, with no local finish
      // to amend. Journal a standalone repair even on a pull-only sync.
      const get = id => (latest.get(id) ?? committed.get(id))?.row
      const cursorRow = get(identity(clearCursor))
      if (cursorRow && !live(get(parentKey(cursorRow.sessionId)))) {
        const [repair] = transactions([clearCursor],false,now(),Math.max(meta.revision,pending.at(-1)?.index ?? 0))
        pending.push(repair)
        replace.push(repair)
        latest.set(identity(clearCursor),clearCursor)
        batch.meta.owner = null
      }
      const before = committed
      const updates = [...latest].filter(([id, change]) =>
        JSON.stringify(before.get(id)?.row ?? null) !== JSON.stringify(change.row)).map(([, change]) => change)
      if (updates.length) rows.apply(updates)
      return ok
    }, batch)
  }

  // Do not expose a cursor for an already finished offline visit, even
  // between two POSTs. Large batches use the same staged upload as restores.
  function nextWrite() {
    const first = outbox[0]
    if (!first) return []
    if (first.group) return outbox.filter(e => e.group === first.group)
    const start = first.changes.find(c => c.table === 'Workout' && c.row?.status === 'ACTIVE')
    if (start) {
      for (let i=1; i<outbox.length && !outbox[i].restore; i++) {
        if (outbox[i].changes.some(c => c.table === 'Workout' && c.key === start.key && c.row?.endedAt))
          return outbox.slice(0,i+1)
      }
    }
    return [first]
  }

  async function exchange() {
    status = 'SYNCING'
    publish()
    let pull = true
    try {
      await serialize(catchUp)
      // Older clients may already have pulled a tombstone and then
      // interrupted before upload. Rebuild from the entire log exactly once.
      if (!meta.reset && ((meta.ready && !meta.format) || outbox.some(e=>!e.format))) await markReset()
      exchangeLoop: do {
        const startingCursor = meta.cursor
        const sending = (pull ? [] : nextWrite()).map(({id,at,changes,created,restore})=>({
          id,at,changes:changes.map(c=>c.table==='SetLog' && c.row && (restore || created?.includes(identity(c)))
            ? {...c,insert:true} : c)
        }))
        const staged = sending.length > 1 && (outbox[0].group || new TextEncoder().encode(JSON.stringify(sending)).length > budget)
        let part = 0
        const reset = !!meta.reset
        let cursor = reset ? 0 : meta.cursor, more, restoreRevision, rebase = false
        const changes = [], applied = new Set()
        do {
          const chunk = more ? [] : staged ? sending.slice(part,part+1) : sending
          const upload = chunk.length && staged ? {id:sending[0].id,part,total:sending.length} : undefined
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
          restoreRevision = page.restoreRevision ?? String(page.cursor)
          cursor = page.cursor
          more = page.more
        } while (more || part < sending.length)
        if (sending.length && !rebase && sending.some(e => !applied.has(e.id))) { status = 'ERROR'; return failed('SYNC_FAILED') }
        const result = await serialize(() => {
          if (meta.cursor !== startingCursor || reset !== !!meta.reset) return {type:'Retry'}
          return reconcile(changes, applied, cursor, reset, restoreRevision)
        })
        if (result.type === 'Retry') { pull = true; continue }
        if (result.type !== 'Ok') {
          status = result.cause === 'TOO_LARGE' ? 'TOO_LARGE' : 'ERROR'
          return result
        }
        pull = false
      } while ((pull || outbox.length) && !closed)
      // The tab may have slept past a deadline while the server had no changes.
      if (expired() || (state.timer.type === 'Running' &&
          Date.parse(state.active?.restOfferUntil ?? state.timer.endsAt) <= Date.parse(now())))
        await serialize(() => local({type:'refresh'}))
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
