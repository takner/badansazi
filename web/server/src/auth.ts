import { createHash, randomBytes, scrypt, timingSafeEqual } from 'node:crypto'
import { isIP, SocketAddress } from 'node:net'
import type { IncomingMessage } from 'node:http'
import { atomic, type DB } from './database.js'
import { check } from './input.js'

const lifetime = 180 * 86400
const name = '__Host-body'
const digest = (value: string) => createHash('sha256').update(value).digest('hex')
export const cookie = (token = '') =>
  `${name}=${token}; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age=${token ? lifetime : 0}`

export function validPassword(value: unknown): value is string {
  return typeof value === 'string' && value.isWellFormed() &&
    value.length <= 1024 && [...value].length >= 12
}

function derive(value: string, salt: string) {
  return new Promise<Buffer>((resolve, reject) => {
    scrypt(value, salt, 64, { N: 131072, r: 8, p: 1, maxmem: 160 * 1024 ** 2 },
      (err, key) => err ? reject(err) : resolve(key))
  })
}

export async function setPassword(db: DB, password: string) {
  check(validPassword(password))
  const salt = randomBytes(32).toString('hex')
  const hash = (await derive(password, salt)).toString('hex')
  atomic(db, () => {
    db.prepare('INSERT OR REPLACE INTO owner VALUES(1,?,?)').run(salt, hash)
    db.exec('DELETE FROM sessions; DELETE FROM attempts')
  })
}

function address(req: IncomingMessage) {
  // Traefik appends the immediate peer. Ignore the entire client-controlled prefix.
  const last = String(req.headers['x-forwarded-for'] ?? '').split(',').at(-1)?.trim()
  const ip = last && isIP(last) ? last : req.socket.remoteAddress ?? 'unknown'
  return digest(isIP(ip) ? new SocketAddress({ address: ip, family: isIP(ip) === 6 ? 'ipv6' : 'ipv4' }).address : ip)
}

function limit(db: DB, ip: string, now: number) {
  atomic(db, () => {
    db.prepare('DELETE FROM attempts WHERE at<=?').run(now - 15 * 60_000)
    const counts = db.prepare('SELECT count(*) AS total, sum(address=?) AS local FROM attempts').get(ip)!
    check(Number(counts.local) < 5 && Number(counts.total) < 30, 429, 'retry_later')
    db.prepare('INSERT INTO attempts VALUES(?,?)').run(ip, now)
  })
}

export function session(db: DB, req: IncomingMessage, now: number) {
  const values = req.headers.cookie?.split(';').map(c => c.trim()).filter(c => c.startsWith(name + '='))
  if (values?.length !== 1) return
  const token = values[0]!.slice(name.length + 1)
  if (!/^[\w-]{43}$/.test(token)) return
  const id = digest(token)
  if (db.prepare('SELECT 1 FROM sessions WHERE digest=? AND expires>?').get(id, now)) return { id, token }
}

export function revoke(db: DB, id: string) {
  db.prepare('DELETE FROM sessions WHERE digest=?').run(id)
}

export function renew(db: DB, id: string, now: number) {
  check(db.prepare('UPDATE sessions SET expires=? WHERE digest=? AND expires>?')
    .run(now + lifetime * 1000, id, now).changes, 401, 'unauthorized')
}

// Serialize expensive hashes to bound memory. Check the salt again under the write
// lock so a concurrent password reset cannot leave an old login or erase in flight.
let hashing = false
export async function authenticate(db: DB, req: IncomingMessage, password: unknown, now: () => number,
  erase?: () => void) {
  const owner = db.prepare('SELECT salt,hash FROM owner').get()
  check(owner, 503, 'not_set_up')
  check(!hashing, 429, 'retry_later')
  const ip = address(req)
  limit(db, ip, now())
  check(validPassword(password), 401, 'unauthorized')
  hashing = true
  try {
    const key = await derive(password, String(owner.salt))
    check(timingSafeEqual(key, Buffer.from(String(owner.hash), 'hex')), 401, 'unauthorized')
    return atomic(db, () => {
      check(db.prepare('SELECT 1 FROM owner WHERE salt=?').get(owner.salt!), 401, 'unauthorized')
      db.prepare('DELETE FROM attempts WHERE address=?').run(ip)
      const old = session(db, req, now())
      if (erase) {
        check(old, 401, 'unauthorized')
        erase()
        return cookie()
      }
      if (old) revoke(db, old.id)
      const token = randomBytes(32).toString('base64url')
      db.prepare('DELETE FROM sessions WHERE expires<=?').run(now())
      db.prepare('INSERT INTO sessions VALUES(?,?)').run(digest(token), now() + lifetime * 1000)
      return cookie(token)
    })
  } finally {
    hashing = false
  }
}
