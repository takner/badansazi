import assert from 'node:assert/strict'
import { createHash, randomUUID } from 'node:crypto'
import { symlinkSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { spawnSync } from 'node:child_process'
import { test } from 'node:test'
import { setPassword } from '../dist/auth.js'
import { day, fixture, password, temp } from './helpers.mjs'

test('unconfigured, hidden-only CLI, minimum characters, fixation, hashed tokens, sliding expiry, logout and rotation', async t => {
  const { http, db, clock, dir, login } = await fixture(t, false)
  const attempt = (value, cookie) => http('/api/login', 'POST', { password: value }, cookie)
  assert.equal((await attempt(password)).data.error, 'not_set_up')
  assert.equal((await http('/api/signup', 'POST', {})).status, 401)
  const cli = spawnSync(process.execPath, ['dist/set-password.js'], {
    input: password + '\n' + password, env: { DATA_DIR: dir }
  })
  assert.equal(cli.status, 1)
  await assert.rejects(setPassword(db, '🔑'.repeat(11)))
  await setPassword(db, '🔑'.repeat(12))
  assert.equal((await attempt('🔑'.repeat(12))).status, 200)
  await setPassword(db, password)
  assert.equal((await attempt(randomUUID())).status, 401)
  const old = await login()
  const fresh = await attempt(password, old)
  assert.notEqual(old, fresh.cookie)
  assert.match(fresh.raw, /^__Host-body=[\w-]{43}; Path=\/; Secure; HttpOnly; SameSite=Strict; Max-Age=15552000$/)
  const digest = createHash('sha256').update(fresh.cookie.split('=')[1]).digest('hex')
  assert.equal(db.prepare('SELECT digest FROM sessions').get().digest, digest)
  const owner = db.prepare('SELECT * FROM owner').get()
  assert.equal(owner.hash.length, 128)
  assert.ok(!JSON.stringify(owner).includes(password))
  const me = cookie => http('/api/me', 'GET', undefined, cookie)
  assert.equal((await me(old)).status, 401)
  assert.equal((await me(fresh.cookie + '; ' + fresh.cookie)).status, 401)
  clock.at += 179 * day
  assert.equal((await me(fresh.cookie)).raw, fresh.raw)
  clock.at += 179 * day
  assert.equal((await me(fresh.cookie)).status, 200)
  clock.at += 180 * day
  assert.equal((await me(fresh.cookie)).status, 401)
  const a = await login(), b = await login()
  assert.match((await http('/api/logout', 'POST', {}, a)).raw, /Max-Age=0$/)
  assert.equal((await me(a)).status, 401)
  assert.equal((await me(b)).status, 200)
  const c = await login()
  await setPassword(db, randomUUID())
  for (const cookie of [b, c]) assert.equal((await me(cookie)).status, 401)
})

test('last proxy hop, local and global limits, expiry', async t => {
  const { http, clock, login } = await fixture(t)
  const tryLogin = (i, last) => http('/api/login', 'POST', { password: 'x' }, undefined,
    { 'x-forwarded-for': '192.0.2.' + i + ', ' + last })
  for (let i = 1; i <= 5; i++) assert.equal((await tryLogin(i, '2001:db8::1')).status, 401)
  assert.equal((await tryLogin(6, '2001:0db8::1')).status, 429)
  for (let i = 1; i <= 25; i++) assert.equal((await tryLogin(1, '192.0.2.' + i)).status, 401)
  assert.equal((await tryLogin(1, '192.0.2.50')).status, 429)
  clock.at += 900000
  await login()
})

test('origin on every write, login on every private endpoint, no API caching', async t => {
  const { http, login } = await fixture(t)
  const cookie = await login()
  for (const [method, path] of [
    ['POST','login'], ['POST','logout'], ['GET','me'], ['POST','sync'], ['POST','push/subscription'],
    ['DELETE','push/subscription'], ['PUT','timer'], ['DELETE','timer'], ['GET','export'], ['POST','erase']
  ]) {
    const url = '/api/' + path
    if (method !== 'GET') {
      for (const origin of [null, 'null', 'https://other.invalid']) {
        assert.equal((await http(url, method, {}, cookie, { origin })).status, 403)
      }
    }
    if (path !== 'login') {
      const res = await http(url, method)
      assert.equal(res.status, 401)
      assert.equal(res.headers.get('cache-control'), 'no-store')
    }
  }
  assert.equal((await http('/api/me', 'GET', undefined, cookie)).headers.get('cache-control'), 'no-store')
})

test('static routing, traversal, symlinks, health and security headers', async t => {
  const root = temp(t)
  writeFileSync(join(root, 'index.html'), '<html lang="fa" dir="rtl">')
  writeFileSync(join(root, 'sw.js'), '// test')
  const { http, dir } = await fixture(t, false, { root })
  symlinkSync(join(dir, 'vapid.json'), join(root, 'escape.json'))
  for (const path of ['/', '/history', '/sw.js', '/healthz', '/api/me']) {
    const { headers, status, data } = await http(path)
    assert.equal(status, path === '/api/me' ? 401 : 200)
    if (path === '/healthz') assert.deepEqual(data, { ok: true })
    const csp = headers.get('content-security-policy')
    assert.match(csp, /frame-ancestors 'none'/)
    assert.match(csp, /frame-src https:\/\/www.youtube-nocookie.com/)
    assert.match(csp, /script-src 'self' 'wasm-unsafe-eval';/)
    assert.doesNotMatch(csp.replace("'wasm-unsafe-eval'", ''), /unsafe|\*/)
    assert.equal(headers.get('permissions-policy'), 'camera=(), microphone=(), geolocation=()')
    assert.match(headers.get('strict-transport-security'), /max-age=/)
    assert.equal(headers.get('x-content-type-options'), 'nosniff')
    assert.match(headers.get('x-robots-tag'), /noindex/)
    assert.equal(headers.get('referrer-policy'), 'strict-origin-when-cross-origin')
  }
  for (const path of ['/escape.json', '/..%2fvapid.json', '/%5c..%5cbody.sqlite', '/.env', '/%ZZ', '/foo.map']) {
    assert.ok((await http(path)).status >= 400)
  }
})

test('interactive password command reads twice without echo', { skip: process.platform !== 'linux' }, async t => {
  const { hidden } = await import('./terminal.mjs')
  const { dir, login } = await fixture(t, false)
  await hidden('node dist/set-password.js', password, { ...process.env, DATA_DIR: dir })
  await login()
})
