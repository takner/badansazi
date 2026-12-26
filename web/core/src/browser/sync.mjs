import { identity } from './rows.mjs'

export const format = 1
export class TooLarge extends Error {}
// Reserve the envelope, UUID, ISO time, maximum cursor and device ID.
// Only imports can span transactions. Parts are staged on the server.
const budget = 4 * 1024 * 1024 - 2048
function chunks(changes, split) {
  const encoder = new TextEncoder()
  const entries = [[]]
  let size = 0
  for (const change of changes) {
    // Reserve room for the insert mark added to the wire copy.
    const bytes = encoder.encode(JSON.stringify(change)).length + 1 +
      (change.table === 'SetLog' && change.row ? ',"insert":true'.length : 0)
    if (bytes > budget || (!split && size + bytes > budget)) throw new TooLarge()
    if (size + bytes > budget) {
      entries.push([])
      size = 0
    }
    entries.at(-1).push(change)
    size += bytes
  }
  return entries
}

export function transaction(changes, at, index) {
  const [rows] = chunks(changes, false)
  return { format, id: crypto.randomUUID(), index: index + 1, at, changes: rows }
}

export async function post(body) {
  const response = await fetch('/api/sync', {
    method: 'POST', credentials: 'same-origin', mode: 'same-origin', redirect: 'error', cache: 'no-store',
    headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  })
  const data = response.ok || response.status === 409 ? await response.json() : null
  return { status: response.status, data, resetCursor: response.status === 409 && data.error === 'reset_cursor' }
}

// Only the receipt can survive the confirmation. Neither the file nor its
// changes can be sent by a later sync. Probe the same ID after a lost answer.
export async function receipt(transport, {deviceId,cursor,receipt:restore}) {
  const reply = await transport({deviceId,cursor,schema:7,guarded:true,restore,transactions:[]})
  if (reply.status === 409 && reply.data?.error === 'restore_outdated') return false
  if (reply.status !== 200) throw Object.assign(Error('Receipt unavailable'), {status:reply.status})
  return reply.data.applied.includes(restore.id)
}

export async function uploadRestore(transport, meta, changes, at, saveMeta) {
  const {deviceId,cursor} = meta
  const parts = chunks(changes,true)
  // An import can have an empty diff. Reserve a UUIDv8 namespace for its
  // existing transaction receipt so peers can recognize it even in that case.
  const uuid = crypto.randomUUID()
  const restore = {id:'0000'+uuid.slice(4,14)+'8'+uuid.slice(15),revision:meta.restoreRevision ?? String(cursor)}
  const total = parts.length
  for (let part=0; part<total; part++) {
    const final = part === total-1
    const upload = total > 1 ? {id:restore.id,part,total} : undefined
    const id = part ? crypto.randomUUID() : restore.id
    const changes = parts[part]
    if (final) await saveMeta({receipt:restore})
    let reply
    try {
      reply = await transport({deviceId,cursor,schema:7,guarded:true,restore,upload,transactions:[{id,at,changes}]})
    } catch (error) {
      if (!final) throw error
      return await receipt(transport,{...meta,receipt:restore}) ? undefined : 'NEEDS_CONNECTION'
    }
    if (reply.status === 401) throw Object.assign(Error('Login expired'), {status:401})
    if (reply.status === 409) return 'EXPORT_OUTDATED'
    if (reply.status === 413) return 'TOO_LARGE'
    if (reply.status === 400) return 'NEEDS_CONNECTION'
    if (reply.status !== 200 || !(final ? reply.data.applied.includes(restore.id) : reply.data.staged))
      throw Error('Missing upload acknowledgement')
  }
}

// Ordinary actions form a single guarded batch. Buffer every response page
// before returning so the caller can publish the complete log atomically.
export async function exchangePages(transport, {deviceId, cursor, reset}, pending) {
  const sending = pending.map(({id,at,changes,created})=>({
    id,at,changes:changes.map(c=>c.table==='SetLog' && c.row && created?.includes(identity(c))
      ? {...c,insert:true} : c)
  }))
  const staged = sending.length > 1 && new TextEncoder().encode(JSON.stringify(sending)).length > budget
  const changes = [], applied = new Set()
  if (reset) cursor = 0
  let part = 0, page
  do {
    const transactions = page?.more ? [] : staged ? [sending[part]] : sending
    const upload = transactions.length && staged ? {id:sending[0].id,part,total:sending.length} : undefined
    const reply = await transport({deviceId,schema:7,cursor,guarded:true,upload,transactions})
    if (reply.status !== 200) return reply
    page = reply.data
    if (page.staged) {
      if (!upload || ++part >= sending.length) throw new Error('Invalid upload acknowledgement')
      continue
    }
    if (!Number.isSafeInteger(page.cursor) || page.cursor < cursor || ((page.more || page.rebase) && page.cursor === cursor))
      throw new Error('Invalid cursor')
    for (const id of page.applied) if (sending.some(t=>t.id === id)) applied.add(id)
    for (const change of page.changes) {
      if (!Number.isSafeInteger(change.seq) || change.seq <= cursor || change.seq > page.cursor)
        throw new Error('Invalid change sequence')
      if (change.deviceId === deviceId && change.receipt) applied.add(change.receipt)
      changes.push(change)
      cursor = change.seq
    }
    if (transactions.length && !page.rebase && sending.some(e => !applied.has(e.id))) return {status:400}
    cursor = page.cursor
  } while (page.staged || page.more)
  return {status:200,changes,applied,cursor,lastRestore:page.lastRestore,restoreRevision:page.restoreRevision ?? String(cursor)}
}
