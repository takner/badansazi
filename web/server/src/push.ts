import { ECDH } from 'node:crypto'
import { chmodSync, existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { generateVAPIDKeys, sendNotification, type PushSubscription, type VapidKeys } from 'web-push'
import { atomic, type DB } from './database.js'
import { check, object, string, timestamp, type Fields } from './input.js'

export function vapid(dir: string): VapidKeys {
  const path = join(dir, 'vapid.json')
  if (!existsSync(path)) {
    writeFileSync(path + '.tmp', JSON.stringify(generateVAPIDKeys()), { mode: 0o600, flush: true })
    renameSync(path + '.tmp', path)
  }
  chmodSync(path, 0o600)
  return JSON.parse(readFileSync(path, 'utf8'))
}

// Exact HTTPS origins and push paths, no arbitrary subdomains, userinfo,
// query strings, escapes, ports or redirects. Recheck even persisted URLs.
const service = /^https:\/\/(?:fcm\.googleapis\.com\/(?:fcm\/send|wp)|jmt17\.google\.com\/fcm\/send|updates\.push\.services\.mozilla\.com\/wpush\/v[12]|web\.push\.apple\.com)\/[\w:=-]+$/
function subscription(input: Fields): PushSubscription {
  const endpoint = string(input.endpoint, 4096)
  check(service.test(endpoint))
  const keys = object(input.keys)
  const auth = string(keys.auth)
  const p256dh = string(keys.p256dh)
  check(/^[\w-]{22}$/.test(auth) && /^[\w-]{87}$/.test(p256dh))
  try { ECDH.convertKey(Buffer.from(p256dh, 'base64url'), 'prime256v1') }
  catch { check(false) }
  return { endpoint, keys: { auth, p256dh } }
}

export function subscribe(db: DB, id: string, input: Fields) {
  const sub = subscription(input)
  // A browser can retain its subscription after losing its login cookie.
  db.prepare('DELETE FROM subscriptions WHERE endpoint=? AND session<>?').run(sub.endpoint, id)
  db.prepare(`INSERT INTO subscriptions VALUES(?,?,?)
    ON CONFLICT(session) DO UPDATE SET endpoint=excluded.endpoint, subscription=excluded.subscription`)
    .run(id, sub.endpoint, JSON.stringify(sub))
}

export function setTimer(db: DB, id: string, input: Fields, now: number) {
  const end = timestamp(input.endsAt)
  check(end > now)
  check(db.prepare('SELECT 1 FROM subscriptions WHERE session=?').get(id), 409, 'subscribe_first')
  db.prepare('INSERT OR REPLACE INTO timer VALUES(1,?,?)').run(id, end)
}

export type Sender = (sub: PushSubscription, payload: string) => Promise<unknown>
export function sender(keys: VapidKeys, origin: string): Sender {
  return (sub, payload) => sendNotification(sub, payload, {
    vapidDetails: { ...keys, subject: origin }, TTL: 30, urgency: 'high', timeout: 10000
  })
}

export async function deliver(db: DB, now: number, send: Sender) {
  const due = db.prepare('SELECT 1 FROM timer WHERE endsAt<=?')
  if (!due.get(now)) return
  const pending = atomic(db, () => {
    const row = db.prepare(`SELECT endpoint,subscription,endsAt FROM timer
      JOIN subscriptions USING(session) JOIN sessions ON session=digest
      WHERE endsAt<=? AND expires>?`).get(now, now)
    db.prepare('DELETE FROM timer WHERE endsAt<=?').run(now)
    return row
  })
  if (!pending || now - Number(pending.endsAt) > 30000) return
  try {
    const sub = subscription(JSON.parse(String(pending.subscription)))
    await send(sub, JSON.stringify({ title: 'زمان تمام شد' }))
  } catch (err) {
    const status = (err as { statusCode?: number })?.statusCode
    if (status === 404 || status === 410) {
      db.prepare('DELETE FROM subscriptions WHERE endpoint=? AND subscription=?')
        .run(pending.endpoint!, pending.subscription!)
    }
  }
}
