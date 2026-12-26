import pictures from '../../../../core/data/src/main/assets/media/moves/manifest.json'
import init from 'sql.js/dist/sql-wasm-browser.js'
import module from '../../build/compileSync/js/main/productionExecutable/kotlin/Badansazi-web-core.js'
import { indexedDBPort } from './persistence.mjs'
import { rowStore, diff, identity } from './rows.mjs'
import { collisions } from './collisions.mjs'
import { legacyGroups } from './legacy.mjs'
import { TooLarge, format, transaction, post, exchangePages, uploadRestore, receipt } from './sync.mjs'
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

const clearCursor = {table:'ActiveCursor',key:'1',row:null}
const live = row => row?.status === 'ACTIVE' && row.endedAt == null
const parentKey = sessionId => identity({table:'Workout',key:String(sessionId)})

// Cursor ownership chooses the plan. Both devices can lower a signed
// ceiling for that visit, including when more assistance is needed.
function mergeVisit(winner, other) {
  return live(other?.row) ? mergeFacts(winner, JSON.parse(other.row.plan)) : winner
}

function mergeFacts(winner, incoming) {
  if (!live(winner?.row)) return winner
  const plan = JSON.parse(winner.row.plan)
  let changed = false
  if (incoming.visitExpired && !plan.visitExpired) {
    plan.visitExpired = true
    changed = true
  }
  for (const [lift, grams] of Object.entries(incoming.loadCeilings ?? {})) {
    if (grams < (plan.loadCeilings?.[lift] ?? Infinity)) {
      plan.loadCeilings ??= {}
      plan.loadCeilings[lift] = grams
      changed = true
    }
  }
  return changed ? {...winner,row:{...winner.row,plan:JSON.stringify(plan)}} : winner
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
  // Tab-local only. Restored picks pass through the same filters as live edits.
  const draftKey = 'weekly-draft:' + meta.deviceId
  function clearDraft() {
    core.clearDraft()
    try { globalThis.sessionStorage?.removeItem(draftKey) } catch { /* Storage unavailable. */ }
  }
  try {
    const saved = !afterLogin && globalThis.sessionStorage?.getItem(draftKey)
    if (saved) core.restoreDraft(saved)
  } catch { /* Storage may be unavailable in a private tab. */ }
  const rows = rowStore(raw, core.tables)
  // A pre-upgrade snapshot can itself contain a dangling cursor. Never
  // render it, even offline or before SQLite checks foreign keys.
  const saved = loaded.rows.find(c => c.table === 'ActiveCursor')
  if (!meta.receipt && saved && !loaded.rows.some(c => c.table === 'Workout' && c.row.id === saved.row.sessionId && live(c.row))) {
    loaded.rows = loaded.rows.filter(c => c !== saved)
    const repair = transaction([clearCursor], now(), Math.max(meta.revision, loaded.outbox.at(-1)?.index ?? 0))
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
  let state, preview, resolvedRestore, syncing, closed = false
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
  const correcting = new Set()
  const remote = () => !!meta.owner && meta.owner !== meta.deviceId
  function publish(snapshot = state) {
    // The download is a server snapshot. A locally changed copy has no matching
    // export until all its transactions have been acknowledged.
    const restoreRevision = outbox.length || meta.reset ? 'pending:' + meta.revision
      : meta.restoreRevision ?? String(meta.cursor)
    state = { ...snapshot, restorePending: !!meta.receipt, restoreDropped: !!meta.restoreDropped, restoreRevision, restoreNeedsExport: needsExport(committed), importPreview: preview?.info ?? null, sync: {
      status, pending: outbox.length, ready: meta.ready, otherDeviceActive: remote(),
    } }
    try {
      const draft = core.saveDraft()
      if (draft) globalThis.sessionStorage?.setItem(draftKey, draft)
      else globalThis.sessionStorage?.removeItem(draftKey)
    } catch { /* Keep the in-memory draft. */ }
    scheduleExpiry(snapshot)
    for (const fn of listeners) {
      try { fn(state) } catch { /* A view exception cannot turn a committed write into a failed one. */ }
    }
  }
  if ((await refresh()).type !== 'Ok') throw Error('Cannot load visit')

  function serialize(action) {
    const next = queue.then(() => closed ? failed('UNAVAILABLE') : action())
    queue = next.catch(() => {})
    return next
  }

  // Use the order in the sync log, independent of device clocks. Inspect every
  // transition before a later row can mask it (automatic followed by weekly).
  function endsDraft({table,key,row,deviceId,seq}) {
    if (!row || deviceId === meta.deviceId || seq <= meta.cursor) return false
    if (table === 'ProfileRow') {
      try { return JSON.parse(row.trainingStyle)?.visitPreferences?.automatic === true }
      catch { return false } // Legacy styles have no program preference.
    }
    if (table !== 'Workout') return false
    const previous = committed.get(identity({table,key}))?.row
    return !previous || (!previous.endedAt && !!row.endedAt)
  }

  // Read one consistent snapshot after a sibling commit. Do not replay the
  // losing gesture against a different cursor or a changed questionnaire.
  async function catchUp() {
    if (!port.revision || await port.revision() === meta.revision) return false
    const fresh = await port.load()
    if (!fresh.meta) throw new Error('Storage unavailable')
    const next = new Map(fresh.rows.map(c => [identity(c), c]))
    const updates = diff(committed, next)
    raw.run('BEGIN')
    try {
      rows.apply(updates)
      raw.run('DELETE FROM dirty')
      raw.run('COMMIT')
    } catch (error) {
      raw.run('ROLLBACK')
      throw error
    }
    if (fresh.meta.lastRestore !== meta.lastRestore || updates.some(endsDraft)) clearDraft()
    committed.clear()
    for (const [key, value] of next) committed.set(key, value)
    meta = fresh.meta
    outbox = fresh.outbox
    preview = null
    core.resetId(rows.lastId(committed, meta.lastId))
    if (!syncing) status = outbox.length ? 'OFFLINE' : 'SYNCED'
    await refresh()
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

  // Overlay observations before rendering, including a reload under the
  // restore lock. Only the same live visit in the new log can inherit them.
  async function render(activeOnly, sync) {
    let before, workout
    const held = meta.observed
    if (held && rows.lookup('ActiveCursor','1').row?.sessionId === held.id) {
      before = rows.lookup('Workout',String(held.id))
      workout = mergeFacts(before,held)
      if (workout !== before) rows.apply([workout])
    }
    const snapshot = {...state,...publicValue(await core.state(activeOnly))}
    const active = snapshot.active
    const lowered = active?.loweredCeilings
    if (lowered) {
      delete active.loweredCeilings
      active.preview.loadCeilings = {...active.preview.loadCeilings,...lowered}
    }
    const expired = active?.expired && !active.preview.visitExpired
    let observed
    if (expired || lowered) {
      if (expired) active.preview.visitExpired = true
      observed = {id:active.id,visitExpired:active.expired,loadCeilings:active.preview.loadCeilings}
      before ??= rows.lookup('Workout',String(active.id))
      workout = mergeFacts(before,observed)
      if (workout !== before) rows.apply([workout])
    }
    if (sync && workout !== before) {
      const entry = transaction([workout],now(),Math.max(meta.revision,sync.pending.at(-1)?.index ?? 0))
      entry.observation = true
      entry.priorWorkout = before
      sync.pending.push(entry)
      sync.replace.push(entry)
    }
    return {snapshot,observed}
  }

  // SQLite is private to this queue. Pre-render inside the transaction, publish
  // only on IDB completion, and discard all changes on exception or abort.
  async function atomic(action, sync, activeOnly = false, command = null) {
    const last = core.lastId()
    raw.run('BEGIN')
    let saving = false
    try {
      const result = publicValue(await action())
      const observationOnly = !rows.dirty()
      // Render the very same stops that will survive this commit, including
      // a brand new local stop before it enters the queue.
      const stop = command?.precaution && result.type === 'Saved' ? command : null
      const stops = pendingStops(sync?.meta.painStops, sync?.pending)
      if (stop) stops[stop.setId] = stop.exerciseId
      core.setStops(stops)
      // A restore can replace the draft without changing a single SQL row.
      if (sync?.endDraft) clearDraft()
      const {snapshot,observed} = sync && !sync.endDraft && observationOnly && !meta.receipt &&
          JSON.stringify(stops) === JSON.stringify(pendingStops())
        ? {snapshot:state} : await render(activeOnly,sync)
      if (meta.receipt && !sync) {
        // Locked reads must never alter rows or enqueue a transaction.
        if (observed) {
          saving = true
          await saveMeta({observed})
        }
        raw.run('ROLLBACK')
        publish(snapshot)
        return result
      }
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
      // Even a second set with the same time and status needs its own identity.
      if (stop && !changes.some(c => c.table === 'ExercisePain' && c.key === stop.exerciseId))
        changes.push(rows.lookup('ExercisePain',stop.exerciseId))
      const cursor = changes.find(c => c.table === 'ActiveCursor')
      const next = { ...meta, revision: meta.revision + 1, lastId: rows.lastId(changes.filter(c => c.row), core.lastId()),
        owner: cursor ? (cursor.row ? meta.deviceId : null) : meta.owner, ...sync?.meta }
      // The set can disappear locally before its stop is acknowledged.
      // Drop only the link, never the exercise caution.
      if (next.painStops && (sync || command?.type === 'deleteSet' || command?.type === 'undo')) {
        next.painStops = {...next.painStops}
        for (const id in next.painStops) if (!rows.lookup('SetLog',id).row) delete next.painStops[id]
      }
      const entry = !sync && changes.length
        ? transaction(changes, now(), Math.max(meta.revision, outbox.at(-1)?.index ?? 0))
        : null
      if (entry) {
        if (changes.some(c => c.table === 'ScreeningRow') && !changes.some(c => c.table === 'AnswerRow'))
          entry.basis = answerBasis(changes)
        if (stop) {
          entry.stopAt = stop.loggedAt
          entry.changes = entry.changes.map(c => c.table === 'ExercisePain' && c.key === stop.exerciseId
            ? {...c,painSet:stop.setId} : c)
        }
        // Keep the precise question answered, even for reports with the same wall clock.
        entry.painBasis = changes.filter(c => c.table === 'ExercisePain').map(c =>
          [c.key, painEvents(c.key, committed)])
        if (observed && observationOnly) entry.observation = true
        const workout = changes.find(c => c.table === 'Workout')
        if (workout) entry.priorWorkout = committed.get(identity(workout))
        entry.created = changes.filter(c => c.row && ['Workout','SetLog','PainRow'].includes(c.table)
          && !committed.has(identity(c))).map(identity)
      }
      if (sync || entry) {
        saving = true
        await port.commit({ changes, meta: next, append: sync?.append ?? entry,
          remove: sync?.remove, replace: sync?.replace })
        meta = next
        outbox = sync ? sync.pending : [...outbox, entry]
      }
      raw.run('COMMIT')
      for (const change of changes) {
        if (change.row) committed.set(identity(change), change)
        else committed.delete(identity(change))
      }
      core.resetId(next.lastId)
      publish(snapshot)
      if (entry && autoSync) void synchronize()
      return result
    } catch (error) {
      raw.run('ROLLBACK')
      core.setStops(pendingStops())
      core.invalidate()
      core.resetId(last)
      if (saving) await catchUp().catch(() => {})
      if (error instanceof TooLarge) return failed('TOO_LARGE')
      return failed(saving ? 'SAVE_FAILED' : 'INVALID_INPUT')
    }
  }

  const continuation = new Set(['logWarmup','logSet','logClusterPart','finishCluster','undo','reportPain',
    'finishExtra','skipExtra','swap','skipSlot','adjust','skip','answerDrop','takeOver'])
  const expired = () => state.active && !state.active.preview.visitExpired &&
    (state.active.expired || Date.parse(now()) >= Date.parse(state.active.expiresAt))
  function refresh() { return atomic(() => ok) }
  const reads = new Set(['refresh','cancelImport','inspect','substitutes','loadStep','planDay','programDay'])
  const locked = c => meta.receipt && !reads.has(c.type)
  async function local(c) {
    if (locked(c)) return failed('NEEDS_CONNECTION')
    if (c.type === 'dismissRestoreNotice') {
      await saveMeta({restoreDropped:false})
      publish()
      return ok
    }
    if (c.type === 'cancelImport') { preview = null; publish(); return ok }
    if (c.type === 'refresh') {
      if (await catchUp()) return ok
      return refresh()
    }
    if (!meta.ready) return failed('INITIAL_SYNC_REQUIRED')
    if (c.type === 'inspect') {
      preview = null
      const staged = await inspect(c.file, c.password, stage, sql, rows.read)
      if (!staged.error) preview = staged
      publish()
      return staged.error ? failed(staged.error) : { type: 'Valid', info: staged.info }
    }
    if (expired() && (await refresh()).type !== 'Ok') return failed('SAVE_FAILED')
    if (state.active?.expired && continuation.has(c.type)) return failed('VISIT_EXPIRED')
    const target = committed.get(identity({table:'SetLog',key:String(c.setId)}))?.row
    if (c.type === 'editSet' && c.rating === 'PAIN') {
      if (!target) return failed('UNKNOWN_SET')
      const {exerciseId,loggedAt,sessionId} = target
      if (!painEvents(exerciseId,committed).includes(String(-target.id))) {
        const stop = {...c,precaution:true,foreign:remote(),exerciseId,loggedAt}
        const result = await atomic(() => core.dispatch(stop),null,false,stop)
        if (result.type !== 'Saved') return result
      }
      // A previously offline set can be renumbered during the mandatory pull.
      const correction = {type:'Online',visit:sessionId,setId:target.id,exerciseId,loggedAt}
      correcting.add(correction)
      return correction
    }
    const correction = c.type === 'editSet' || c.type === 'deleteSet'
    if ((remote() && ['takeOver','finish'].includes(c.type)) ||
        (correction && (remote() || target?.sessionId !== state.active?.id)))
      return {type:'Online',visit:correction ? target?.sessionId : state.active?.id}
    if (remote() && !['substitutes','loadStep','planDay','programDay'].includes(c.type)) return failed('OTHER_DEVICE_ACTIVE')
    if (c.type === 'takeOver') return ok
    const activeOnly = !!state.active && c.rating !== 'PAIN' && ['logWarmup', 'logSet', 'finishCluster', 'logClusterPart',
      'skip', 'adjust', 'editSet', 'undo', 'deleteSet', 'skipSlot', 'swap', 'answerDrop'].includes(c.type)
    return atomic(() => core.dispatch(c), null, activeOnly, c)
  }

  function pendingStops(stops = meta.painStops, queue = outbox) {
    const pending = {...stops}
    for (const entry of queue) for (const c of entry.changes) {
      if (c.painSet) pending[c.painSet] = c.key
      if (c.table === 'SetLog' && !c.row) delete pending[c.key]
    }
    return pending
  }

  // A queued stop, its accepted log entry and its eventual PainRow all
  // name the same negative event ID, including in an offline answer's basis.
  function painEvents(exercise, view, stops = meta.painStops, queue = outbox) {
    const events = new Set()
    for (const [id,key] of Object.entries(pendingStops(stops,queue))) if (key === exercise) events.add(String(-id))
    for (const c of view.values()) if (c.table === 'PainRow' && c.row?.exerciseId === exercise)
      events.add(c.key)
    return [...events].sort()
  }

  // Never hold the local action queue during fetch. Rebase the response on
  // the *current* pending queue, including edits made while it was in flight.
  async function reconcile(changes, applied, cursor, reset, restoreRevision, lastRestore) {
    const restored = lastRestore !== meta.lastRestore
    if (!restored && meta.ready && !reset && !changes.length && !applied.size && meta.cursor === cursor && meta.restoreRevision === restoreRevision && !outbox.length) return ok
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
    const painStops = reset ? {} : {...meta.painStops}
    for (const { table, key, row, deviceId, painSet } of changes) {
      if (painSet) painStops[painSet] = key
      if (table === 'SetLog' && !row) delete painStops[key]
      if (table === 'PainRow' && row?.id < 0) delete painStops[-row.id]
      if (table === 'ExercisePain' && !row)
        for (const id in painStops) if (painStops[id] === key) delete painStops[id]
      // A clearance predating an unseen affirmative answer loses, even if
      // both refer to exactly the same PainRow. A later informed no is valid.
      if (!painSet && deviceId !== meta.deviceId && table === 'ExercisePain' &&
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
    const dropped = legacyGroups(outbox, changes, meta.cursor, meta.deviceId)
    const remaining = outbox.filter(e => {
      if (!applied.has(e.id) && !dropped.has(e.group ?? e.id)) return true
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
    }
    for (const [id,c] of latest) view.set(id,c)
    const accepted = new Set()
    for (let entry of remaining) {
      const mapped = entry.changes.map(remap)
      const created = mapped.filter((_,i) => entry.created?.includes(identity(entry.changes[i]))).map(identity)
      const painBasis = entry.painBasis?.map(([key,events])=>[key,events.map(painId).sort()])
      const basis = new Map(painBasis ?? [])
      const duplicate = mapped.some(c => c.table === 'PainRow' && c.row?.id < 0 && view.get(identity(c))?.row)
      if (duplicate) { remove.push(entry.index); continue }
      const finish = mapped.find(c => c.table === 'Workout' && c.row?.endedAt)
      const rejectFinish = foreignCursor && finish && affected.has(finish.key)
      const keep = []
      for (let c of mapped) {
        const id = identity(c)
        const prior = view.get(id)
        if (c.table === 'Workout' && (entry.observation || entry.expiry)) {
          const current = latest.get(id) ?? entry.priorWorkout
          const merged = mergeVisit(current,c)
          if (merged !== current) keep.push(merged)
          continue
        }
        if (c.table === 'Workout') {
          if (foreignCursor && affected.has(c.key)) {
            const current = latest.get(id) ?? entry.priorWorkout ?? prior
            const merged = mergeVisit(current,c)
            if (merged !== current) keep.push(merged)
            else if (current) latest.set(id,current)
            continue
          }
          c = mergeVisit(c,prior)
        }
        if (c.table === 'PainRow' && c.row?.id < 0) {
          const set = view.get(identity({table:'SetLog',key:String(-c.row.id)}))?.row
          if (set) c = {...c,row:{...c.row,token:set.token}}
        }
        if (c.table === 'ScreeningRow' && entry.basis && entry.basis !== answerBasis(latest)) continue
        if (c.table === 'Workout' && created.includes(id) && !affected.has(c.key)) accepted.add(c.key)
        // The view holds the last pulled row plus preceding queued writes.
        // A present row supersedes every earlier tombstone for this key.
        if (c.table === 'SetLog' && c.row && !created.includes(id) &&
            !prior?.row && (reset || prior)) continue
        if (c.table === 'ActiveCursor' && c.row) {
          const parent = parentKey(c.row.sessionId)
          const workout = mapped.find(x=>identity(x)===parent) ?? view.get(parent)
          if (!live(workout?.row) && (serverSession != null || !live(committed.get(parent)?.row))) continue
        }
        if (foreignCursor) {
          if (c.table === 'LogReceipt' && affected.has(String(JSON.parse(c.key)[0]))) {
            if (!latest.has(id)) latest.set(id,prior ?? {...c,row:null})
            continue
          }
          if (c.table === 'ActiveCursor' &&
              (serverSession || !(c.row ? accepted.has(String(c.row.sessionId)) : finish && accepted.has(finish.key)))) continue
        }
        if (c.table === 'SetLog' && c.row) {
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
        if (c.table === 'ExercisePain' && c.row) {
          const events = painEvents(c.key,view,painStops,pending)
          if (c.painSet) {
            // A peer may already have stopped, answered or completed this
            // exact report. Only a distinct set can advance recurrence.
            if (events.includes(String(-c.painSet))) continue
            const base = latest.get(id)?.row
            if (base) c = {...c,row:{...base,...core.reportPain(base,entry.stopAt)}}
            keep.push(c)
            continue
          }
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
        entry = {...entry,format,changes:keep,created,painBasis}
        replace.push(entry)
      }
      pending.push(entry)
      for (const change of keep) {
        latest.set(identity(change),change)
        view.set(identity(change),change)
        if (change.table === 'ActiveCursor') owner = change.row ? meta.deviceId : null
      }
    }
    const batch = { endDraft: restored || changes.some(endsDraft), meta: { cursor, format, painStops, lastRestore, restoreRevision, restoreDropped, receipt: null, observed: null, ready: true, owner, serverSession, reset: false }, pending, remove, replace }
    const installed = await atomic(async () => {
      // Replay just the required parent, never its already-synced set history.
      // Give it a separate ID so retries of the original entries stay idempotent.
      if (pending.length) {
        const parents = new Map()
        for (const { changes } of pending) for (const { row } of changes) {
          const ref = row?.sessionId ?? row?.afterSessionId
          if (ref == null || ref <= 0) continue
          const id = parentKey(ref)
          const parent = committed.get(id)
          if (parent && latest.has(id) && !latest.get(id).row) parents.set(id, parent)
        }
        for (const [id, parent] of parents) {
          let change = parent
          if (parent.row.status === 'ACTIVE' && latest.get(identity(clearCursor))?.row?.sessionId !== parent.row.id)
            change = {...parent,row:{...parent.row,status:'INCOMPLETE',endedAt:now()}}
          latest.set(id, change)
          const entry = transaction([change], now(), pending[0].index - 2)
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
        batch.append = transaction(closing, now(), Math.max(meta.revision, pending.at(-1)?.index ?? 0))
        pending.push(batch.append)
      }
      // The ordinary queue is one guarded write, including any cursor repair.
      const get = id => (latest.get(id) ?? committed.get(id))?.row
      const cursorRow = get(identity(clearCursor))
      if (cursorRow && !live(get(parentKey(cursorRow.sessionId)))) {
        const repair = transaction([clearCursor],now(),Math.max(meta.revision,pending.at(-1)?.index ?? 0))
        pending.push(repair)
        replace.push(repair)
        latest.set(identity(clearCursor),clearCursor)
        batch.meta.owner = null
      }
      const updates = [...latest].filter(([id, change]) =>
        JSON.stringify(committed.get(id)?.row ?? null) !== JSON.stringify(change.row)).map(([, change]) => change)
      if (updates.length) rows.apply(updates)
      // Either the entries or the finish can arrive last. Derive the summary
      // from the complete visit in the same guarded write.
      const touched = new Set(pending.flatMap(e => e.changes.map(c =>
        c.table === 'Workout' ? c.row?.id : (c.row ?? committed.get(identity(c))?.row)?.sessionId)))
      for (const id of touched) {
        const parent = get(parentKey(id))
        if (!parent?.endedAt) continue
        core.reclose(id)
        const updated = rows.lookup('Workout',String(id))
        if (JSON.stringify(updated.row) !== JSON.stringify(parent)) {
          const entry = transaction([updated],now(),pending.at(-1).index)
          pending.push(entry)
          replace.push(entry)
        }
      }
      return ok
    }, batch)
    if (installed.type === 'Ok') for (const correction of correcting) {
      correction.visit = workout(correction.visit)
      correction.setId = -Number(painId(String(-correction.setId)))
    }
    return installed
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
      do {
        const start = meta
        const restoring = start.receipt
        if (restoring && resolvedRestore !== restoring.id) {
          const accepted = await receipt(transport, start)
          if (meta.receipt !== restoring) continue
          resolvedRestore = restoring.id
          if (accepted) { preview = null; await discardDraft() }
        }
        // A receipt resolves the request, never the local snapshot. Even a
        // rejection can mean the server was erased or rolled back.
        const startingCursor = start.cursor
        const reset = !!(start.reset || restoring)
        const page = await exchangePages(transport, {...start,reset}, pull ? [] : outbox)
        if (page.status !== 200) {
          if (page.resetCursor && !reset) {
            await discardDraft()
            await markReset()
            pull = true
            continue
          }
          if (page.status === 401 && !reset) await markReset()
          status = ({ 401: 'LOGIN_EXPIRED', 409: 'SCHEMA_CONFLICT', 413: 'TOO_LARGE' })[page.status] ?? 'ERROR'
          return failed('SYNC_FAILED')
        }
        const {changes,applied,cursor,restoreRevision} = page
        // Read the authoritative plan, receipts and extras if another device
        // took the cursor during offline work. No undo snapshots in the queue.
        if (!reset && startingCursor && outbox.length &&
            changes.some(c => c.table === 'ActiveCursor' && c.deviceId !== meta.deviceId)) {
          await markReset()
          pull = true
          continue
        }
        const result = await serialize(() => {
          if (meta.cursor !== startingCursor || meta.reset !== start.reset || meta.receipt !== restoring) return {type:'Retry'}
          return reconcile(changes, applied, cursor, reset, restoreRevision, page.lastRestore)
        })
        if (result.type === 'Retry') { pull = true; continue }
        if (result.type !== 'Ok') {
          status = result.cause === 'TOO_LARGE' ? 'TOO_LARGE' : 'ERROR'
          return result
        }
        if (expired() || (state.timer.type === 'Running' &&
            Date.parse(state.active?.restOfferUntil ?? state.timer.endsAt) <= Date.parse(now())))
          await serialize(() => local({type:'refresh'}))
        pull = false
      } while ((pull || outbox.length) && !closed)
      status = 'SYNCED'
      return ok
    } catch (error) {
      status = ({401:'LOGIN_EXPIRED',409:'SCHEMA_CONFLICT'})[error.status] ??
        (error instanceof TooLarge ? 'TOO_LARGE' : 'OFFLINE')
      return failed('SYNC_FAILED')
    } finally {
      if (status === 'LOGIN_EXPIRED') await discardDraft()
      publish()
    }
  }
  function discardDraft() {
    return serialize(() => {
      clearDraft()
      return refresh()
    })
  }
  async function saveMeta(update) {
    const next = { ...meta, ...update, revision: meta.revision + 1 }
    await port.commit({ changes: [], meta: next, append: null })
    meta = next
  }
  function markReset() { return serialize(() => saveMeta({reset:true})) }

  // Foreign and closed visits are edited against a fresh head. Simulate
  // in private SQLite, discard the simulation, then read the accepted log.
  async function online(c, request) {
    const late = correcting.has(request)
    let existingReport = false
    const unavailable = failed(late ? 'PAIN_UNCONFIRMED' : 'NEEDS_CONNECTION')
    if ((await synchronize()).type !== 'Ok') return unavailable
    const result = await serialize(async () => {
      if (outbox.length || meta.reset || meta.receipt || await catchUp()) return unavailable
      const {visit} = request
      if (late) {
        const set = committed.get(identity({table:'SetLog',key:String(request.setId)}))?.row
        if (set?.sessionId !== visit || set.exerciseId !== request.exerciseId || set.loggedAt !== request.loggedAt)
          return unavailable
        c = {...c,setId:set.id,foreign:remote(),precaution:false}
      }
      const take = c.type === 'takeOver'
      if (take || c.type === 'finish') {
        if (state.active?.id !== visit) return failed('OTHER_DEVICE_ACTIVE')
        if (take && state.active.expired) return failed('VISIT_EXPIRED')
      } else if (!visit || committed.get(identity({table:'SetLog',key:String(c.setId)}))?.row.sessionId !== visit)
        return failed('UNKNOWN_SET')
      let result, changes
      const last = core.lastId()
      raw.run('BEGIN')
      try {
        result = take ? ok : publicValue(await core.dispatch(c))
        changes = take ? [committed.get(identity(clearCursor))] : rows.delta(committed)
          .filter(c => c.table !== 'ActiveCursor' || !c.row)
      } catch { return failed('INVALID_INPUT') }
      finally { raw.run('ROLLBACK'); core.resetId(last); core.invalidate() }
      if (!changes.length) {
        // For a retry the mandatory pull is already the exact readback.
        existingReport = late && result.type === 'Saved'
        return result
      }
      const id = crypto.randomUUID()
      try {
        const response = await transport({schema:7,deviceId:meta.deviceId,cursor:meta.cursor,guarded:true,
          transactions:[{id,at:now(),changes}]})
        if (response.status === 401) {
          clearDraft()
          await refresh()
          status = 'LOGIN_EXPIRED'
          publish()
          await saveMeta({reset:true})
          return unavailable
        }
        return response.data?.applied?.includes(id) ? result : unavailable
      } catch { return unavailable }
    })
    if (late && result.type === 'Failed') return unavailable
    if (!existingReport && result.type !== 'Failed' && (await synchronize()).type !== 'Ok') return unavailable
    if (late) {
      // The guarded write may have been superseded before the confirming read.
      const saved = committed.get(identity({table:'PainRow',key:String(-request.setId)}))?.row
      if (saved?.sessionId !== request.visit || saved.exerciseId !== request.exerciseId ||
          saved.createdAt !== request.loggedAt) return unavailable
      if (saved.area !== (c.area ?? 'OTHER') || saved.noteFa !== (c.noteFa ?? null))
        return failed('PAIN_ALREADY_SAVED')
    }
    return result
  }

  async function restore(c) {
    const source = preview
    if (!source) return failed('PREVIEW_REQUIRED')
    if (!c.confirmed) return failed('CONFIRM_EXPORT_REQUIRED')
    const revision = state.restoreNeedsExport ? c.exportedRevision : state.restoreRevision
    if (outbox.length || meta.reset || syncing) {
      if ((await synchronize()).type !== 'Ok') return failed('NEEDS_CONNECTION')
    }
    try {
      const result = await serialize(async () => {
        if (meta.receipt) return failed('NEEDS_CONNECTION')
        if (await catchUp() || preview !== source || outbox.length || revision !== state.restoreRevision)
          return failed('EXPORT_OUTDATED')
        const cause = await uploadRestore(transport, meta, diff(committed, source.rows), now(), async update => {
          await saveMeta(update)
          publish()
        })
        if (meta.receipt) resolvedRestore = meta.receipt.id
        if (cause) return failed(cause)
        clearDraft()
        preview = null
        await refresh()
        return {type:'Restored',info:source.info}
      })
      if (meta.receipt && (await synchronize()).type !== 'Ok') return failed('NEEDS_CONNECTION')
      return result
    } catch (error) {
      if (error.status === 401) { status = 'LOGIN_EXPIRED'; await discardDraft() }
      else if (meta.receipt) status = 'OFFLINE'
      publish()
      return failed(error instanceof TooLarge ? 'TOO_LARGE' : 'NEEDS_CONNECTION')
    }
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
    discardDraft,
    getState: () => state,
    subscribe(fn) { listeners.add(fn); fn(state); return () => listeners.delete(fn) },
    dispatch(c) {
      if (c.type === 'loginSync') return loginSync()
      if (c.type !== 'sync' && locked(c)) return Promise.resolve(failed('NEEDS_CONNECTION'))
      if (c.type === 'restore') return restore(c)
      return c.type === 'sync' ? synchronize() : serialize(() => local(c))
        .then(async result => {
          if (result.type !== 'Online') return result
          let outcome
          try { outcome = await online(c,result) }
          catch (error) {
            if (!correcting.has(result)) throw error
            outcome = failed('PAIN_UNCONFIRMED')
          } finally { correcting.delete(result) }
          if (outcome.cause === 'PAIN_UNCONFIRMED') {
            const lift = committed.get(identity({table:'ExercisePain',key:result.exerciseId}))?.row
            outcome.stopped = ['NEEDS_CHECK','SUSPENDED'].includes(lift?.status)
          }
          return outcome
        })
    },
    close() { closed = true; clearTimeout(timer); listeners.clear(); return queue.then(() => { raw.close(); port.close?.() }) },
  }
}
