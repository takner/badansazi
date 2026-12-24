import assert from 'node:assert/strict'
import { createECDH, randomBytes } from 'node:crypto'
import { readFileSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { test } from 'node:test'
import { generateRequestDetails } from 'web-push'
import { fixture, origin, temp } from './helpers.mjs'

const sub = {
  endpoint: 'https://fcm.googleapis.com/fcm/send/synthetic:token',
  keys: { auth: randomBytes(16).toString('base64url'),
    p256dh: createECDH('prime256v1').generateKeys('base64url') }
}
const push = '/api/push/subscription'
const timer = '/api/timer'

test('only known HTTPS push paths with valid browser keys', async t => {
  const { http, login, db } = await fixture(t)
  const a = await login()
  for (const endpoint of [
    'http://fcm.googleapis.com/fcm/send/x', 'https://fcm.googleapis.com@localhost/fcm/send/x',
    'https://fcm.googleapis.com.bad.invalid/fcm/send/x', 'https://127.0.0.1/fcm/send/x',
    'https://fcm.googleapis.com:80/fcm/send/x', 'https://fcm.googleapis.com/fcm/send/../x',
    'https://fcm.googleapis.com/fcm/send/x?redirect=https://localhost', 'https://fcm.googleapis.com/private',
    'https://web.push.apple.com/%2e%2e', 'https://[::1]/x',
    'https://jmt17.google.com/wp/x', 'https://jmt18.google.com/fcm/send/x',
    'https://fcm.googleapis.com/wp/a/b', 'https://fcm.googleapis.com/wp/'
  ]) assert.equal((await http(push, 'POST', { ...sub, endpoint }, a)).status, 400)
  assert.equal((await http(push, 'POST', { ...sub, keys: { ...sub.keys, p256dh: 'x'.repeat(87) } }, a)).status, 400)
  assert.equal((await http(timer, 'PUT', { endsAt: Date.UTC(2030,0,1) }, a)).status, 409)
  for (const endpoint of ['https://fcm.googleapis.com/wp/a:bc', 'https://jmt17.google.com/fcm/send/a-b',
    'https://web.push.apple.com/abc', 'https://updates.push.services.mozilla.com/wpush/v2/test', sub.endpoint]) {
    assert.equal((await http(push, 'POST', { ...sub, endpoint }, a)).status, 200)
  }
  const fresh = await login()
  assert.equal((await http(push, 'POST', sub, fresh)).status, 200)
  assert.equal(db.prepare('SELECT count(*) n FROM subscriptions').get().n, 1)
  assert.equal((await http(timer, 'PUT', { endsAt: Date.UTC(2030,0,1) }, a)).status, 409)
})

test('VAPID persists privately, deadline survives restart, encrypted neutral push only once, timer changes and revocation', async t => {
  const dir = temp(t)
  const sent = []
  const path = join(dir, 'vapid.json')
  const send = async (subscription, payload) => {
    const req = generateRequestDetails(subscription, payload, {
      vapidDetails: { ...JSON.parse(readFileSync(path)), subject: origin }
    })
    sent.push({ payload, req })
  }
  const first = await fixture(t, true, { dir, send })
  const a = await first.login()
  assert.equal(statSync(path).mode & 0o777, 0o600)
  const keys = JSON.parse(readFileSync(path))
  const me = await first.http('/api/me', 'GET', undefined, a)
  assert.equal(me.data.vapidPublicKey, keys.publicKey)
  assert.ok(!JSON.stringify(me.data).includes(keys.privateKey))
  await first.http(push, 'POST', sub, a)
  const start = first.clock.at
  await first.http(timer, 'PUT', { endsAt: start + 1000 }, a)
  await first.http(timer, 'PUT', { endsAt: new Date(start + 2000).toISOString() }, a)
  await first.close()
  const { db, http, clock, tick } = await fixture(t, false, { dir, send })
  assert.deepEqual(JSON.parse(readFileSync(path)), keys)
  clock.at += 1000
  await tick()
  assert.equal(sent.length, 0)
  clock.at += 1000
  await tick()
  await tick()
  assert.equal(sent.length, 1)
  assert.deepEqual(JSON.parse(sent[0].payload), { title: 'زمان تمام شد' })
  assert.equal(sent[0].req.headers['Content-Encoding'], 'aes128gcm')
  assert.ok(!sent[0].req.body.includes(sent[0].payload))
  assert.equal((await http(timer, 'PUT', { endsAt: start }, a)).status, 400)
  for (const cancel of [timer, push, '/api/logout']) {
    await http(push, 'POST', sub, a)
    assert.equal((await http(timer, 'PUT', { endsAt: clock.at + 1000 }, a)).status, 200)
    await http(cancel, cancel === '/api/logout' ? 'POST' : 'DELETE', {}, a)
    clock.at += 2000
    await tick()
    assert.equal(sent.length, 1)
  }
  assert.equal(db.prepare('SELECT count(*) n FROM subscriptions').get().n, 0)
})
