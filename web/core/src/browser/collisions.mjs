import { identity } from './rows.mjs'

// Only locally inserted keys can collide. Edits and deletes of previously
// synced rows retain the ordinary last-write-wins semantics.
export function collisions(entries, incoming, last, latest) {
  const ids = new Map()
  const idFor = (table, id) => ids.get(identity({table, key:String(id)})) ?? id
  const workout = id => idFor('Workout', id)
  for (const entry of entries) for (const key of entry.created ?? []) {
    const [table, value] = JSON.parse(key)
    if (table === 'PainRow' && Number(value) < 0) continue
    if (incoming.has(key)) {
      if (!Number.isSafeInteger(++last)) throw new RangeError('ID overflow')
      ids.set(key, last)
    }
  }
  for (const [key,id] of ids) {
    const [table,value] = JSON.parse(key)
    if (table === 'SetLog') ids.set(identity({table:'PainRow',key:String(-value)}),-id)
  }
  function remap(change) {
    if (!ids.size) return change
    if (change.painSet) {
      const painSet = idFor('SetLog',change.painSet)
      return painSet === change.painSet ? change : {...change,painSet}
    }
    const {table, key, row} = change
    const id = ids.get(identity(change))
    const receipt = table === 'LogReceipt' ? JSON.parse(key) : null
    const extra = table === "ExtraRow" ? JSON.parse(key) : null
    const session = row?.sessionId ?? row?.afterSessionId ?? receipt?.[0] ?? extra?.[0] ??
      (table === 'DeloadResponse' ? Number(key) : null)
    const parent = workout(session)
    const rest = extra && /^rest-\d+-set-(\d+)-/.exec(extra[1])
    const setId = rest && idFor('SetLog', Number(rest[1]))
    if (!id && session === parent && (!rest || String(setId) === rest[1])) return change
    // Session IDs also occur inside serialized SetPosition values.
    function positions(text) {
      return text && JSON.stringify(JSON.parse(text, (k,v) => k === 'sessionId' ? workout(v) : v))
    }
    const next = row && {...row}
    let nextKey = key
    if (id) {
      nextKey = String(id)
      if (next) next.id = id
    }
    if (next) {
      if (next.sessionId != null) next.sessionId = parent
      if (next.afterSessionId != null) next.afterSessionId = parent
      for (const field of ['token','position','undoToken','plan','unfinishedCluster'])
        if (next[field]) next[field] = positions(next[field])
    }
    if (receipt) nextKey = JSON.stringify([parent,positions(receipt[1])])
    if (extra) {
      const slot = rest ? extra[1].replace(rest[0], 'rest-' + parent + '-set-' + setId + '-')
        : extra[1].replace(new RegExp('^(rest-)?' + session + '-'), (_,prefix) => (prefix ?? '') + parent + '-')
      nextKey = JSON.stringify([parent,slot])
      if (next) {
        next.slot = slot
        next.detail = JSON.stringify({...JSON.parse(next.detail),id:slot})
      }
    }
    if (table === 'DeloadResponse') nextKey = String(parent)
    if (nextKey !== key && !latest.has(identity(change)))
      latest.set(identity(change), {table,key,row:null})
    return {table,key:nextKey,row:next}
  }
  return {workout, remap, painId:key=>String(idFor('PainRow',key))}
}
