export const format = 1
export class TooLarge extends Error {}
// Reserve the envelope, UUID, ISO time, maximum cursor and device ID.
// Only imports can span transactions. Parts are staged on the server.
export const budget = 4 * 1024 * 1024 - 2048
export function transactions(changes, split, at, index) {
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
  return entries
}

export async function post(body) {
  const response = await fetch('/api/sync', {
    method: 'POST', credentials: 'same-origin', mode: 'same-origin', redirect: 'error', cache: 'no-store',
    headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  })
  return { status: response.status, data: response.ok ? await response.json() : null,
    resetCursor: response.status === 409 && (await response.json()).error === 'reset_cursor' }
}

// Only the receipt can survive the confirmation. Neither the file nor its
// changes can be sent by a later sync. Probe the same ID after a lost answer.
export async function receipt(transport, {deviceId,cursor,receipt:restore}) {
  const reply = await transport({deviceId,cursor,schema:7,guarded:true,restore,transactions:[]})
  if (reply.status === 409) return false
  if (reply.status !== 200) throw Error('Receipt unavailable')
  return reply.data.applied.includes(restore.id)
}

export async function uploadRestore(transport, meta, changes, at, saveMeta) {
  const {deviceId,cursor} = meta
  const parts = transactions(changes,true,at,0)
  if (!parts.length) parts.push({id:crypto.randomUUID(),at,changes:[]})
  const restore = {id:parts[0].id,revision:meta.restoreRevision ?? String(cursor)}
  const total = parts.length
  for (let part=0; part<total; part++) {
    const final = part === total-1
    const upload = total > 1 ? {id:restore.id,part,total} : undefined
    const {id,changes} = parts[part]
    if (final) await saveMeta({receipt:restore})
    let reply
    try {
      reply = await transport({deviceId,cursor,schema:7,guarded:true,restore,upload,transactions:[{id,at,changes}]})
    } catch (error) {
      if (!final || !await receipt(transport,{...meta,receipt:restore})) throw error
      reply = {status:200,data:{applied:[id]}}
    }
    if (final) await saveMeta({receipt:null})
    if (reply.status === 409) return 'EXPORT_OUTDATED'
    if (reply.status === 413) return 'TOO_LARGE'
    if (reply.status !== 200 || !(final ? reply.data.applied.includes(id) : reply.data.staged))
      return 'NEEDS_CONNECTION'
  }
}
