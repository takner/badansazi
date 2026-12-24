import { strict as assert } from 'node:assert'
import { randomUUID } from 'node:crypto'
import { once } from 'node:events'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { setPassword } from '../dist/auth.js'
import { createApp } from '../dist/server.js'

export const origin = 'https://app.example.invalid'
export const day = 86400000
export const password = randomUUID()
export const tx = (...changes) => ({ id: randomUUID(), at: new Date().toISOString(), changes })
export const batch = (transactions = [], cursor = 0, deviceId = 'a') => ({ transactions, cursor, deviceId, schema: 6 })
export const set = (id, reps = '[]') => ({
  table: 'SetLog', key: String(id),
  row: { id, sessionId: 1, token: '{}', exerciseId: 'x', equipmentId: 'y',
    loadType: 'z', reps, status: 'DONE', loggedAt: '2026-01-01T00:00:00Z' }
})

export function temp(t) {
  const dir = mkdtempSync(join(tmpdir(), 'body-'))
  t.after(() => rmSync(dir, { recursive: true, force: true }))
  return dir
}

export function client(port) {
  return async (path, method = 'GET', value, cookie, extra = {}) => {
    const headers = { 'content-type': 'application/json', origin, ...extra }
    if (cookie) headers.cookie = cookie
    if (!headers.origin) delete headers.origin
    const res = await fetch('http://127.0.0.1:' + port + path, {
      method, headers, body: typeof value === 'string' ? value : JSON.stringify(value)
    })
    const raw = res.headers.get('set-cookie')
    const text = await res.text()
    return { status: res.status, raw, cookie: raw?.split(';')[0], headers: res.headers,
      data: res.headers.get('content-type')?.includes('application/json') ? JSON.parse(text) : text }
  }
}

export async function fixture(t, setup = true, options = {}) {
  const dir = options.dir ?? temp(t)
  const clock = { at: Date.UTC(2026, 0, 1) }
  const app = createApp({ dir, origin, now: () => clock.at, ...options })
  const { server, db } = app
  const close = async () => {
    if (!server.listening) return
    server.close()
    await once(server, 'close')
  }
  t.after(close)
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  const http = client(server.address().port)
  if (setup) await setPassword(db, password)
  const login = async () => {
    const res = await http('/api/login', 'POST', { password })
    assert.equal(res.status, 200)
    return res.cookie
  }
  const sync = (cookie, body) => http('/api/sync', 'POST', body, cookie)
  return { ...app, clock, close, dir, http, login, sync }
}
