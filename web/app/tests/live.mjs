// Run with Node's test runner after building the real frontend, server and JVM fixtures.
import { build } from '../../core/build/node_modules/esbuild/lib/main.js'
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { chromium, expect } from '@playwright/test'
import { execFileSync } from 'node:child_process'
import { randomUUID, createHash, X509Certificate } from 'node:crypto'
import { once } from 'node:events'
import { createServer } from 'node:https'
import { cpSync, mkdtempSync, readFileSync, rmSync, appendFileSync, readdirSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { createApp } from '../../server/dist/server.js'
import { setPassword } from '../../server/dist/auth.js'
import { daily, restore } from '../../server/dist/backup.js'
import { picturePath } from '../src/media.ts'
import s from '../src/generated/strings.ts'
import { w } from '../src/web.ts'

const parity = process.env.PARITY_DIR ?? '../../core/data/build/parity/testDebugUnitTest/'
const fixtureKey = 'synthetic-fixture'
const button = (p, name) => p.getByRole('button', { name, exact: true })
async function tap(p, name) {
  await button(p, name).tap()
  if (name === s.timer_skip || name === s.timer_undo_last) await p.locator('footer').getByRole('timer').waitFor({state:'hidden'})
}
const shot = async (p, name) => {
  if (!process.env.FINAL_SHOTS) return
  await p.evaluate(async () => {
    await document.fonts.ready
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  })
  await p.screenshot({ path: join(process.env.FINAL_SHOTS, name + '.png') })
}
const input = p => p.getByRole('textbox', { name: s.session_weight_header })
const viewport = { width: 360, height: 800 }
const options = { viewport, isMobile: true, hasTouch: true, deviceScaleFactor: 1, timezoneId: 'UTC' }
async function site(t,old) {
  let factory = old ? (await import(join(old,'server/dist/server.js'))).createApp : createApp
  const work = mkdtempSync(join(tmpdir(), 'training-live-'))
  const dir = join(work, 'data'), root = join(work, 'app')
  cpSync(old ? join(old,'app/dist') : 'dist', root, { recursive: true })
  const key = join(work, 'key.pem'), cert = join(work, 'cert.pem')
  execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
    '-subj', '/CN=localhost', '-addext', 'subjectAltName=IP:127.0.0.1,DNS:localhost',
    '-keyout', key, '-out', cert], { stdio: 'ignore' })
  const tls = { key: readFileSync(key), cert: readFileSync(cert) }
  const pin = createHash('sha256').update(new X509Certificate(tls.cert).publicKey.export({ type: 'spki', format: 'der' })).digest('base64')
  const launch = { channel: 'chrome', args: ['--ignore-certificate-errors-spki-list=' + pin] }
  let app, server, port = 0, origin
  const password = randomUUID()
  const errors = [], requests = [], logs = []
  for (const method of ['error', 'warn', 'log']) t.mock.method(console, method, (...args) => logs.push(args.join(' ')))
  async function start() {
    server = createServer(tls, (req, res) => app.server.emit('request', req, res))
    server.listen(port, '127.0.0.1')
    await once(server, 'listening')
    port = server.address().port
    origin = 'https://127.0.0.1:' + port
    app = factory({ origin, dir, root, send: async () => {} })
  }
  async function stop() {
    server.closeAllConnections()
    server.close()
    await once(server, 'close')
    app.server.emit('close')
  }
  await start()
  const profiles = new Set()
  t.after(async () => {
    // Chrome can still write to a persistent profile while the test directory is removed.
    for (const context of profiles) await context.close()
    if (server.listening) await stop()
    rmSync(work, { recursive: true, force: true })
    assert.deepEqual(errors, [])
  })
  await setPassword(app.db, password)
  // A persistent profile already launches its own browser.
  let browser
  t.after(() => browser?.close())
  async function device(profile, offline = false) {
    if (!profile) browser ??= await chromium.launch(launch)
    const context = profile
      ? await chromium.launchPersistentContext(join(work, profile), { ...launch, ...options, offline })
      : await browser.newContext(options)
    if (profile) {
      profiles.add(context)
      context.on('close', () => profiles.delete(context))
    } else t.after(async () => { if (context.pages().length) await context.close() })
    context.on('request', r => requests.push({ url: r.url(), body: r.postDataBuffer() }))
    const page = context.pages()[0] ?? await context.newPage()
    page.setDefaultTimeout(30000)
    page.on('pageerror', e => { errors.push(e.message); process.stderr.write(String(e.stack) + '\n') })
    page.on('console', m => { if (/Content Security Policy/i.test(m.text())) errors.push(m.text()) })
    return page
  }
  async function login(p, first = true) {
    if (first) await p.goto(origin)
    await p.getByLabel(w.password).fill(password)
    await tap(p, w.login)
    await p.locator('.shell').waitFor()
  }
  function rows() {
    return app.db.prepare('SELECT "table",key,row FROM current_rows').all()
      .map(({ table, key, row }) => ({ table, key, row: JSON.parse(row) }))
  }
  async function upgrade() {
    await stop()
    factory = createApp
    cpSync('dist',root,{recursive:true})
    await start()
  }
  return { upgrade, origin, password, dir, root, requests, logs, start, stop, device, login, rows, get db() { return app.db } }
}

async function local(p) {
  return p.evaluate(async () => {
    const db = await new Promise((ok, fail) => {
      const r = indexedDB.open('training')
      r.onsuccess = () => ok(r.result)
      r.onerror = fail
    })
    const result = {}
    for (const name of db.objectStoreNames) {
      result[name] = await new Promise((ok, fail) => {
        const r = db.transaction(name).objectStore(name).getAll()
        r.onsuccess = () => ok(r.result)
        r.onerror = fail
      })
    }
    db.close()
    return result
  })
}
function sorted(rows) {
  return rows.sort((a,b) => JSON.stringify([a.table,a.key]).localeCompare(JSON.stringify([b.table,b.key])))
}
async function synced(p, host) {
  await expect.poll(async () => (await local(p)).outbox?.length, { timeout: 30000 }).toBe(0)
  const data = await local(p)
  assert.deepEqual(sorted(data.rows), sorted(host.rows()))
  return data
}
async function onboard(p, answer = 'no', legacy) {
  await p.getByRole('checkbox').check()
  await tap(p, s.onb_disclaimer_accept)
  await tap(p, s.onb_next)
  if (answer !== 'no') {
    for (const id of ['EXERTIONAL_CHEST_PAIN', 'DIABETES'])
      await p.locator('#'+id).getByText(s['health_answer_' + answer], {exact:true}).click()
  }
  await button(p, s.health_mark_remaining_no).first().click()
  await tap(p, s.health_mark_remaining_no)
  for (const k of ['currentPain','relatedSurgery'])
    await p.locator('#' + k).getByText(s.health_answer_no, { exact: true }).click()
  await tap(p, s.onb_health_save_continue)
  if (answer !== 'no') return
  await tap(p, s.load_both_hands)
  await tap(p, s.equip_save_changes)
  if(legacy){
    await tap(p,legacy.onb_next)
    await tap(p,legacy.onb_finish)
    await button(p,legacy.home_start_preview).waitFor()
    return
  }
  await p.getByText(s.onb_style_title,{exact:true}).waitFor()
  await expect(p.getByText('روزها و ساعت معمول تمرین')).toHaveCount(0)
  await tap(p, w.saveToday)
  await p.locator('.start').waitFor()
  // These scenarios exercise the automatic split, now an explicit setting.
  await tap(p,s.home_nav_settings)
  await tap(p,'پیشنهاد خودکار')
  await tap(p,s.preview_back)
  await p.locator('.start').waitFor()
}
async function begin(p) {
  // The two-dumbbell lateral raise is the default for the side shoulder.
  // It checks per-hand storage with both-hands entry.
  await expect(p.locator('.pick[data-exercise="dumbbell_lateral_raise"]')).toHaveAttribute('aria-pressed','true')
  await shot(p, 'preview')
  await p.locator('.start').tap()
  await p.locator('.entry, .drill').waitFor()
}
async function step(p, value = '۲۰') {
  await p.locator('footer button').first().waitFor()
  if (await button(p, s.timer_skip).count()) await tap(p, s.timer_skip)
  if (value === null) {
    await expect(p.locator('.fixed')).toContainText('بدون وزنه')
    await expect(input(p)).toHaveCount(0)
  } else await input(p).fill(value)
  await tap(p, await button(p, s.session_warmup_done).count() ? s.session_warmup_done : s.rating_ok)
  await p.locator('footer').getByRole('timer').waitFor()
}
async function work(p, warmupLoad) {
  while (true) {
    await p.locator('footer button').first().waitFor()
    if (await button(p, s.timer_skip).count()) await tap(p, s.timer_skip)
    await p.locator('footer button').first().waitFor()
    if (await p.locator('.drill').count()) {
      // One tap skips every open move of this block, saved one at a time.
      const block = await p.locator('header').first().innerText()
      await tap(p,'امروز نه')
      await p.waitForFunction(old => !document.querySelector('.drill') ||
        document.querySelector('header').innerText !== old, block)
      continue
    }
    if (await button(p, s.rating_ok).count()) return
    await step(p, warmupLoad)
  }
}
async function finish(p) {
  await tap(p, s.session_finish_btn)
  await tap(p, s.finish_session_confirm)
  await p.getByText(s.summary_title, { exact: true }).waitFor()
}
async function replaceRetired(p,host,id,reason) {
  const catalog = JSON.parse(readFileSync('dist/catalog.json')).exercises
  const original = catalog.find(e => e.id === id)
  assert.ok(original.careful)
  await expect(p.locator('main h2')).toHaveText(original.nameFa)
  await expect(p.locator('main > aside')).toHaveText('دیگر پیشنهادش نمی‌کنیم چون ' + reason)
  await expect(input(p)).toHaveCount(0)
  const before = (await synced(p,host)).rows
  const workout = before.find(r => r.table === 'Workout' && !r.row.endedAt).row
  const saved = before.filter(r => r.table === 'SetLog')
  const name = await p.locator('.replacement h3').innerText()
  const next = catalog.find(e => e.nameFa === name)
  assert.ok(next && !next.careful && next.id !== id)
  await tap(p,'جایگزین کن')
  await expect(p.locator('main.entry')).toContainText(name)
  await expect(p.getByRole('dialog')).toHaveCount(0)
  await work(p)
  await step(p)
  await finish(p)
  const {rows} = await synced(p,host)
  assert.ok(rows.find(r => r.table === 'Workout' && r.row.id === workout.id).row.endedAt)
  assert.ok(!rows.some(r => r.table === 'ActiveCursor'))
  const logs = rows.filter(r => r.table === 'SetLog')
  for (const log of saved) assert.deepEqual(logs.find(r => r.key === log.key),log)
  const added = logs.filter(r => !saved.some(old => old.key === r.key))
  assert.ok(added.some(r => r.row.exerciseId === next.id && r.row.rating === 'OK'))
  assert.ok(!added.some(r => r.row.exerciseId === id && r.row.status === 'DONE'))
  await privacy(p,host)
}
for (const split of [true, false]) test(split
  ? 'HTTPS saved Android bench press is explained and replaced in one tap'
  : 'HTTPS muscle day through completion, offline shell and privacy', async t => {
  const host = await site(t), p = await host.device()
  await p.clock.setFixedTime(new Date('2026-12-20T12:00:00Z'))
  await host.login(p)
  await onboard(p)
  await shot(p, 'home')
  if (split) {
    // The Android fixture still starts on a barbell lift retired on the web.
    await synced(p,host)
    await harness(host,p)
    const result = await p.evaluate(async () => {
      const {createCore,indexedDBPort} = await import('/core.mjs')
      const c = await createCore({autoSync:false,port:indexedDBPort('training'),zone:'UTC',
        now:()=> '2026-12-20T12:00:00Z'})
      const result = await c.dispatch({type:'splitStart'})
      await c.close()
      return result.type
    })
    assert.equal(result,'Started')
    await p.goto(host.origin)
    await tap(p,s.resume)
    const bench = JSON.parse(readFileSync(parity + 'session.json')).SetLog[0].exerciseId
    assert.equal(bench,'barbell_bench_press')
    return replaceRetired(p,host,bench,'وزنه بالای سینه یا سر قرار می‌گیرد.')
  }
  await begin(p)
  await shot(p, 'warmup')
  await work(p)
  await input(p).fill('۲۱')
  await p.getByText(s.keypad_nearest_suggestion.split('%')[0], {exact:false}).click()
  await expect(input(p)).toHaveValue('۲۰')
  await expect(button(p,s.rating_ok)).toBeEnabled()
  for (const dark of [false, true]) for (const zoom of [100, 130]) {
    await p.emulateMedia({ colorScheme: dark ? 'dark' : 'light' })
    await p.evaluate(scale => { document.documentElement.style.fontSize = scale + '%' }, zoom)
    await shot(p, 'work-' + (dark ? 'dark-' : 'light-') + zoom)
    assert.equal(await p.evaluate(() => document.body.scrollWidth), 360)
    if (zoom === 100) {
      for (const item of [input(p), p.locator('.entry .name'), p.getByRole('textbox', {name:s.session_reps_header}),
        ...[s.rating_easy,s.rating_ok,s.rating_hard].map(name => button(p,name))])
        await expect(item).toBeInViewport({ ratio: 1 })
    }
  }
  await p.evaluate(() => { document.documentElement.style.fontSize = '' })
  await step(p)
  await shot(p,'timer')
  await tap(p, s.timer_undo_last)
  await step(p)
  await tap(p, s.timer_plus_30)
  await expect(button(p, s.timer_undo_last)).toHaveCount(0)
  await tap(p, s.timer_edit_last)
  await input(p.getByRole('dialog')).fill('۲۵')
  await tap(p, s.edit_set_save)
  await p.getByRole('dialog').waitFor({state:'hidden'})
  await tap(p, s.timer_skip)
  await tap(p, s.session_swap_btn)
  await button(p, s.sub_sheet_select).first().click()
  await p.getByRole('dialog').waitFor({state:'hidden'})
  await tap(p, s.pain_button)
  await tap(p, s.pain_sheet_submit)
  await tap(p, s.keypad_close)
  await tap(p, s.session_skip_slot_after_pain)
  await tap(p, s.session_skip_btn)
  await tap(p, s.skip_slot_confirm_yes)
  await p.getByRole('dialog').waitFor({state:'hidden'})
  let count = 0
  while (!await button(p,s.session_finish_and_summary).count()) {
    assert.ok(++count <= 40)
    await step(p)
  }
  await tap(p,s.session_finish_and_summary)
  await tap(p,s.finish_session_confirm)
  await p.getByText(s.summary_status_completed).waitFor()
  for (const value of [s.summary_pain_section_title,s.summary_set_chip_pain,s.summary_set_chip_skipped,
      s.summary_details_title,s.summary_work_reps_label,s.summary_warmup_sets_label]) {
    await expect(p.getByText(value, {exact:true}).first()).toBeVisible()
  }
  await shot(p,'summary')
  await p.getByText(s.summary_details_title).evaluate(el => el.scrollIntoView({ block: 'start' }))
  await shot(p,'summary-details')
  const { rows } = await synced(p,host)
  assert.equal(rows.find(r=>r.table==='Workout').row.type,'MUSCLE_DAY')
  // The first lift uses two dumbbells. The field takes both hands, the record keeps each hand.
  assert.ok(rows.some(r => r.table === 'SetLog' && r.row.loadGrams === 12500))
  assert.ok(rows.some(r => r.table === 'PainRow'))
  assert.ok(rows.some(r => r.table === 'SetLog' && r.row.status === 'SKIPPED_PAIN' && r.row.rating == null))
  assert.ok(rows.some(r => r.table === 'SetLog' && r.row.status === 'SKIPPED'))
  assert.ok(rows.some(r => r.table === 'SetLog' && r.row.loadType === 'PER_HAND' && r.row.loadGrams === 10000))
  await privacy(p,host)
})
async function privacy(p, host) {
  const tokens = (await p.context().cookies()).map(c => c.value)
  const forbidden = [host.password, fixtureKey, ...tokens, 'EXERTIONAL_CHEST_PAIN', 'BSBAK001','web-private-marker']
  const note = host.rows().find(r => r.table === 'MealEntry')?.row.note
  if (note) forbidden.push(note.slice(0,32))
  assert.deepEqual(host.logs,[])
  const paths = host.requests.map(r => r.url)
  assert.ok(paths.every(url => new URL(url).origin === host.origin && !new URL(url).search))
  const cached = await p.evaluate(async () => {
    await navigator.serviceWorker.ready
    const urls = []
    for (const key of await caches.keys()) {
      const store = await caches.open(key)
      for (const request of await store.keys()) {
        const response = await store.match(request)
        const bytes = await response.arrayBuffer()
        const digest = await crypto.subtle.digest('SHA-256', bytes)
        urls.push([new URL(request.url).pathname, Array.from(new Uint8Array(digest))])
      }
    }
    return urls
  })
  const cache = cached.map(([path,digest]) => {
    // Every cached byte must be identical to a public build artifact.
    assert.deepEqual(digest,[...createHash('sha256').update(readFileSync(join(host.root,path))).digest()])
    return path
  })
  assert.ok(cache.some(url => url.endsWith('.wasm')))
  assert.ok(cache.every(url => !url.startsWith('/api') && !url.includes('?')))
  for (const value of forbidden) assert.ok(!JSON.stringify([paths,cache,host.logs]).includes(value))
}

const allSets = host => host.rows().filter(r => r.table === 'SetLog')
async function setup(host, profile) {
  const p = await host.device(profile)
  await host.login(p)
  await onboard(p)
  await begin(p)
  await work(p)
  await synced(p, host)
  await p.evaluate(async () => { await navigator.serviceWorker.ready })
  return p
}
const online = async p => {
  await p.context().setOffline(false)
  await p.evaluate(() => window.dispatchEvent(new Event('online')))
}
test('offline mid-session, reload, browser restart, finish and deliver each set once', async t => {
  const host = await site(t)
  let p = await setup(host, 'profile')
  const before = allSets(host).length
  await p.context().setOffline(true)
  await step(p)
  await p.reload()
  await tap(p,s.resume)
  await step(p)
  await p.context().close()
  p = await host.device('profile', true)
  await p.goto(host.origin)
  await tap(p,s.resume)
  await step(p)
  await finish(p)
  assert.equal(allSets(host).length, before)
  await online(p)
  await synced(p,host)
  assert.equal(allSets(host).length, before + 3)
  assert.equal(host.db.prepare("SELECT count(*) n FROM changes WHERE \"table\"='SetLog'").get().n, before + 3)
})
test('expired login, server outage, restart, snapshot restore and local erase', async t => {
  const host = await site(t), p = await setup(host)
  host.db.exec('UPDATE sessions SET expires=1')
  await step(p)
  await p.getByText(w.expired, {exact:false}).click()
  await host.login(p,false)
  await synced(p,host)
  await tap(p,s.resume)
  const before = host.rows()
  const tomorrow = Date.now() + 86400000
  daily(host.dir, tomorrow)
  await host.stop()
  await step(p)
  await p.getByText(w.syncLabels.OFFLINE,{exact:true}).waitFor()
  await host.start()
  await synced(p,host)
  assert.ok(host.rows().length > before.length)
  await host.stop()
  const { openDatabase } = await import('../../server/dist/database.js')
  const db = openDatabase(host.dir)
  restore(db,host.dir,new Date(tomorrow).toISOString().slice(0,10)+'.sqlite')
  db.close()
  await host.start()
  await p.reload()
  await p.getByText(w.expired,{exact:false}).click()
  await host.login(p,false)
  await expect.poll(async () => (await local(p)).rows.length).toBe(before.length)
  assert.deepEqual(sorted((await synced(p,host)).rows),sorted(before))
  await tap(p,s.home_nav_settings)
  await tap(p,w.eraseLocal)
  await tap(p.getByRole('dialog'),w.eraseLocal)
  await button(p,w.login).waitFor()
  assert.ok(!(await p.evaluate(() => indexedDB.databases())).some(d => d.name === 'training'))
  assert.deepEqual(sorted(host.rows()),sorted(before))
})
test('takeover preserves the other device’s offline set without stealing back the cursor', async t => {
  const host = await site(t), a = await setup(host), b = await host.device()
  await a.context().setOffline(true)
  await step(a, '۲۵')
  await host.login(b)
  await tap(b, w.transfer)
  await tap(b,s.resume)
  await step(b, '۳۰')
  const {meta} = await synced(b,host)
  await online(a)
  await button(a,w.transfer).waitFor()
  await synced(a,host)
  assert.equal(host.db.prepare("SELECT deviceId FROM current_rows WHERE \"table\"='ActiveCursor'").get().deviceId,meta[0].deviceId)
  for (const grams of [12500,15000]) assert.equal(allSets(host).filter(x => x.row.loadGrams === grams).length,1)
  await b.reload()
  await expect.poll(async () => (await local(b)).rows.filter(r => r.table === 'SetLog').length).toBe(allSets(host).length)
  await synced(b,host)
})
test('refused IndexedDB and full transaction show an error and retain the position', async t => {
  const host = await site(t), refused = await host.device()
  await refused.addInitScript(() => { IDBFactory.prototype.open = () => { throw new DOMException('', 'SecurityError') } })
  await refused.goto(host.origin)
  await refused.getByLabel(w.password).fill(host.password)
  await tap(refused,w.login)
  await refused.getByText(w.storage).waitFor()
  const p = await setup(host)
  const before = await local(p)
  await p.evaluate(() => {
    const add = IDBObjectStore.prototype.add
    IDBObjectStore.prototype.add = function (...args) {
      if (this.name === 'outbox') {
        IDBObjectStore.prototype.add = add
        throw new DOMException('Full','QuotaExceededError')
      }
      return add.apply(this,args)
    }
  })
  await input(p).fill('۳۰')
  await tap(p,s.rating_ok)
  await expect(p.getByRole('alert')).toContainText(s.log_fail_save_failed)
  assert.deepEqual((await local(p)).rows,before.rows)
  assert.deepEqual((await local(p)).outbox,[])
  await step(p)
  await synced(p,host)
})
for (const answer of ['yes','unknown']) test('red flag on first visit remains blocked offline ' + answer, async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await onboard(p,answer)
  await p.getByText(s.gate_blocked_title).waitFor()
  await synced(p,host)
  await p.evaluate(async () => { await navigator.serviceWorker.ready })
  await p.context().setOffline(true)
  await p.reload()
  await p.getByText(s.gate_blocked_title).waitFor()
  await expect(p.locator('.start')).toHaveCount(0)
  await expect(p.getByText(s.notice_discuss_fasting)).toBeVisible()
  await shot(p,'blocked-' + answer)
})

async function importAndroid(p,name,interrupted = false) {
  // Resume tests and benchmarks run at the synthetic archive's creation time.
  await p.clock.setFixedTime(new Date('2026-03-21T02:00:00Z'))
  await tap(p,s.onb_restore_backup)
  await p.getByLabel(s.backup_pick_file_button).setInputFiles(parity + name + '.bsbak')
  await p.getByLabel(s.backup_restore_password_label).fill(fixtureKey)
  await tap(p,s.backup_inspect_button)
  await p.getByText('۱ ' + w.skipped).waitFor({timeout:30000})
  await shot(p,'import-' + name)
  const confirm = p.getByRole('checkbox')
  if (await confirm.count()) {
    await expect(button(p,s.backup_confirm_restore_button)).toBeDisabled()
    await Promise.all([p.waitForEvent('download'),tap(p,w.export)])
    await confirm.check()
  }
  await tap(p,s.backup_confirm_restore_button)
  if (!interrupted) await button(p,s.resume).waitFor({timeout:60000})
}
test('Android-import omits photos and preserves completed sets when replacing a retired squat', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await importAndroid(p,'cluster')
  const data = await synced(p,host)
  assert.equal(data.rows.filter(r => r.table === 'SetLog' && r.row.rating != null).length,21)
  const all = name => data.rows.filter(r => r.table === name)
  assert.equal(all('MealEntry').length,120)
  assert.equal(all('GoalRow').length,1)
  assert.equal(all('Workout').length,3)
  assert.equal(all('ReminderSent').length,0)
  assert.equal(all('ActiveCursor')[0].row.pendingReps,'[2,2]')
  for (const value of [JSON.stringify(data), ...host.requests.map(r => r.body?.toString() ?? ''),
    ...readdirSync(host.dir).filter(name => name.startsWith('body.sqlite')).map(name => readFileSync(join(host.dir,name)).toString('latin1'))]) {
    assert.ok(!/web-private-marker|"(?:Photo|PhotoPart|PhotoThumb)"|BSBAK001|synthetic-fixture|\/9j\/|\xff\xd8\xff/.test(value))
  }
  await privacy(p,host)
  // Current Android parity advances past retired lifts to a leg-press cluster.
  // Recreate the older squat cluster in the synthetic saved plan. Preserve
  // the actual cursor, pending repetitions and every imported set row.
  await harness(host,p)
  await p.evaluate(async () => {
    const {indexedDBPort} = await import('/core.mjs')
    const port = await indexedDBPort('training')
    const {rows,meta} = await port.load()
    const at = JSON.parse(rows.find(c => c.table === 'ActiveCursor').row.position)
    const workout = rows.find(c => c.table === 'Workout' && c.row.id === at.sessionId)
    const plan = JSON.parse(workout.row.plan)
    const slot = plan.slots.find(s => s.order === at.slotOrder)
    const squat = plan.slots.find(s => s.exercise.id === 'barbell_back_squat')
    if (slot.exercise.id === 'leg_press') {
      slot.exercise = squat.exercise
      slot.equipmentId = squat.equipmentId
      const changes = [{...workout,row:{...workout.row,plan:JSON.stringify(plan)}}]
      const index = meta.revision + 1
      // Like 2ae90e3, mark an edit with an empty creation list. An
      // unmarked legacy snapshot is treated as a dropped restore.
      await port.commit({changes,meta:{...meta,revision:index},
        append:{changes,index,created:[],id:crypto.randomUUID(),at:new Date().toISOString(),priorWorkout:workout}})
    }
    port.close()
  })
  await p.goto(host.origin)
  await tap(p,s.resume)
  await shot(p,'cluster')
  await replaceRetired(p,host,'barbell_back_squat','این حرکت به کمر فشار می‌آورد.')
})

async function chooseOnly(p, muscle, exercise) {
  const selected = p.locator('.pick[aria-pressed=true]')
  for (let left = await selected.count(); left > 0; left--) {
    await selected.first().tap()
    await expect(selected).toHaveCount(left - 1)
  }
  await button(p,'عضلهٔ دیگر').tap()
  await p.locator('[data-add-muscle="'+muscle+'"]').tap()
  await p.locator('[data-add="'+exercise+'"]').tap()
  await expect(selected).toHaveAttribute('data-exercise',exercise)
}

test('video is tap-only, with a real verified embed', async t => {
  const host = await site(t), p = await setup(host)
  await privacy(p,host)
  if (!process.env.LIVE_VIDEO) await p.route('https://www.youtube-nocookie.com/**', route => route.abort())
  const videoButton = p.locator('.entry .video')
  await expect(videoButton).toContainText(w.video)
  assert.equal(host.requests.filter(r => /youtube|ytimg|googlevideo/.test(r.url)).length,0)
  await videoButton.tap()
  await p.locator('iframe').waitFor()
  await expect.poll(() => host.requests.some(r => r.url.startsWith('https://www.youtube-nocookie.com/embed/'))).toBe(true)
  if (process.env.LIVE_VIDEO) {
    const frame = p.frameLocator('iframe')
    const video = frame.locator('video').first()
    await video.waitFor({state:'attached', timeout:20000}).catch(async error => {
      await shot(p,'video-unavailable')
      t.diagnostic((await frame.locator('body').innerText()).slice(0,160))
      throw error
    })
    await expect.poll(() => video.evaluate(v => v.currentTime > 1 && !v.paused),{timeout:20000}).toBe(true)
    await shot(p,'playing')
  }
})

test('media paths from the real core cover every exercise and extra in the production cache', async t => {
  await import('../../core/build/node_modules/fake-indexeddb/auto/index.mjs')
  const {createCore,indexedDBPort} = await import('../../core/index.mjs')
  const {onboard,now,zone} = await import('../../core/test/training.mjs')
  const c = await createCore({port:await indexedDBPort('pictures'),autoSync:false,now,zone,
    transport:async()=>({status:200,data:{applied:[],changes:[],cursor:0,more:false}})})
  t.after(() => c.close())
  await onboard(c)
  const state = c.getState()
  assert.ok(state.program)
  const {exercises,moves} = JSON.parse(readFileSync('dist/catalog.json'))
  const worker = readFileSync('dist/sw.js','utf8')
  const cached = JSON.parse(worker.match(/const files = (.*)/)[1])
  for (const {id} of [...exercises,...moves]) {
    for (const motion of [false,true]) {
      const src = picturePath(state,id,motion)
      assert.ok(src && cached.includes(src),id)
      assert.ok(readFileSync('dist' + src).length > 0)
    }
  }
  for (const {file} of JSON.parse(readFileSync('dist/media/moves/manifest.json'))) {
    const picture = file.replace(/\.webp$/, '')
    const path = picturePath(state,'plank',false,picture)
    assert.equal(path,'/media/moves/' + file)
    assert.ok(cached.includes(path),picture)
  }
  assert.equal(picturePath(state,'plank',false,'../other'),null)
  for (const {id} of exercises)
    assert.notEqual(picturePath(state,id,true),picturePath(state,id,false),id)
})

async function harness(host,p) {
  cpSync('../core/build/dist/sql-wasm-browser.wasm',join(host.root,'sql-wasm-browser.wasm'))
  // Only the temporary harness uses the test executable. It shares the
  // production adapter's persistence and transactional command path.
  await build({
    entryPoints:['../core/src/browser/core.mjs'],outfile:join(host.root,'core.mjs'),
    format:'esm',bundle:true,platform:'browser',target:'es2022',
    nodePaths:[resolve('../core/build/node_modules')],
    define:{'globalThis.process':'undefined',process:'undefined'},external:['node:fs','node:crypto'],
    plugins:[{name:'split-test',setup(builder) {
      builder.onResolve({filter:/productionExecutable.*Badansazi-web-core\.js$/},()=>({path:resolve('tests/split.cjs')}))
    }}],
  })
  appendFileSync(join(host.root,'harness.html'), '<!doctype html><title>Test</title>')
  await p.goto(host.origin + '/harness.html')
}
test('Room matrix for each answer, condition, red flag and movement limit in Chrome', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await harness(host,p)
  const cases = JSON.parse(readFileSync(parity+'health.json')).map(row =>
    Object.fromEntries(Object.entries(row).map(([k,v]) => [k,JSON.parse(v,(field,value) =>
      field === 'type' ? value.split('.').pop() : value)])))
  await p.evaluate(async () => {
    const { createCore, indexedDBPort } = await import('/core.mjs')
    const core = window.core = await createCore({ autoSync:false, port:indexedDBPort('matrix'),
      zone:'UTC', now:() => '2026-12-20T12:00:00Z' })
    await core.dispatch({type:'sync'})
    await core.dispatch({ type:'save', step:{type:'Gym',items:core.getState().equipment,dumbbellMode:'PER_HAND'} })
  })
  await p.context().setOffline(true)
  for (const {answers,tags,specialist,gate,plan,alternatives,notices} of cases) {
    const actual = await p.evaluate(async ({answers,tags,specialist}) => {
      const { dispatch, getState } = window.core
      await dispatch({type:'updateHealth', answers})
      await dispatch({type:'setMovementLimits',tags,fromSpecialist:specialist,noteFa:null})
      // The public web adapter omits Android schedule fields. Compare the
      // entire original preview, including those fields, in this test.
      const { serialized, android, web } = await dispatch({type:'splitPreview'})
      const plan = JSON.parse(serialized, (field,value) => field === 'type' ? value.split('.').pop() : value)
      const { gate, healthNotices:notices } = getState()
      const publicChoices = {}
      for (const slot of plan?.slots ?? []) {
        const result = await dispatch({type:'substitutes',sessionType:plan.type,slotOrder:slot.order,swaps:{}})
        if (result.exercises.some(e=>e.careful)) throw Error('Excluded web substitute')
        publicChoices[slot.order] = result.exercises.map(e => e.id)
      }
      if (gate.type === 'Blocked') {
        const start = await dispatch({type:'start',variant:'FULL',picks:null,confirmedSameDay:true})
        if (start.type !== 'GateClosed') throw Error('Offline gate')
      }
      return { room:{ gate,plan,alternatives:JSON.parse(android),notices }, publicChoices, expectedWeb:JSON.parse(web) }
    },{answers,tags,specialist})
    assert.deepEqual(actual.room,{gate,plan,alternatives,notices})
    assert.deepEqual(actual.publicChoices,actual.expectedWeb)
  }
  t.diagnostic(cases.length+' Android cases')
})

test('large Android import interrupted mid-upload changes nothing until it is confirmed again online',async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  let count = 0, interrupted
  const sizes = []
  await p.route('**/api/sync', async route => {
    const req = route.request()
    const {transactions} = req.postDataJSON()
    if (transactions.length) {
      sizes.push(req.postDataBuffer().length)
      if (++count === 2) {
        interrupted = transactions[0].id
        await p.context().setOffline(true)
        return route.abort('internetdisconnected')
      }
    }
    return route.continue()
  })
  const before = await local(p)
  await importAndroid(p,'history',true)
  await expect(p.getByText(w.connection)).toBeVisible({timeout:30000})
  assert.equal(count,2)
  const after = await local(p)
  assert.equal(after.outbox.length,0)
  assert.deepEqual(after.rows,before.rows)
  assert.equal(host.rows().length,0)
  await host.stop()
  await host.start()
  await online(p)
  await p.reload()
  await importAndroid(p,'history')
  const result = await synced(p,host)
  assert.equal(result.rows.filter(r => r.table === 'Workout').length,300)
  assert.equal(host.db.prepare('SELECT count(*) n FROM transactions WHERE id=?').get(interrupted).n,0)
  assert.ok(sizes.every(size => size <= 4 * 1024 * 1024))
  t.diagnostic(JSON.stringify({rows:result.rows.length,sizes}))
  await privacy(p,host)
})

test('erase on A invalidates B even when replacement data is beyond its cursor',async t => {
  const host = await site(t), a = await host.device(), b = await host.device()
  await host.login(a)
  await onboard(a)
  await tap(a, s.home_nav_health)
  await a.locator('textarea').fill('synthetic-old-limit')
  await tap(a,s.limits_save)
  await button(a,s.home_nav_settings).waitFor()
  await synced(a,host)
  await host.login(b)
  await button(b,s.home_nav_settings).waitFor()
  const prior = await synced(b,host)
  const old = prior.meta[0].cursor
  const sortedOld = prior.rows.map(r => JSON.stringify([r.table,r.key]))
  await b.context().setOffline(true)
  await tap(b,s.home_nav_equipment)
  await tap(b,s.load_per_hand)
  await tap(b,s.equip_save_changes)
  await button(b,s.home_nav_settings).waitFor()
  assert.ok((await local(b)).outbox.length)
  await tap(a,s.home_nav_settings)
  await tap(a,w.erase)
  await a.getByLabel(w.password).fill(host.password)
  await tap(a.getByRole('dialog'),w.erase)
  await button(a,w.login).waitFor()
  assert.equal(host.rows().length,0)
  assert.deepEqual(readdirSync(join(host.dir,'backups')),[])
  assert.deepEqual(await a.evaluate(() => indexedDB.databases()),[])
  await host.login(a,false)
  // Both clients see the same still-open synthetic visit.
  await b.clock.setFixedTime(new Date('2026-03-21T02:00:00Z'))
  await importAndroid(a,'cluster')
  assert.ok((await synced(a,host)).meta[0].cursor > old)
  const onServer = new Set(host.rows().map(r => JSON.stringify([r.table,r.key])))
  await online(b)
  await b.getByText(w.expired,{exact:false}).click()
  const offset = host.requests.length
  await host.login(b,false)
  await button(b,w.transfer).waitFor()
  const result = await synced(b,host)
  const first = host.requests.slice(offset).find(r => r.url.endsWith('/api/sync'))
  assert.equal(JSON.parse(first.body).cursor,0)
  assert.equal(result.rows.find(r => r.table === 'ProfileRow').row.dumbbellMode,'PER_HAND')
  assert.equal(result.rows.filter(r => r.table === 'MealEntry').length,120)
  const oldOnly = sortedOld.filter(k => !onServer.has(k))
  assert.ok(oldOnly.length > 0)
  assert.ok(!result.rows.some(r => oldOnly.includes(JSON.stringify([r.table,r.key]))))
})
test('update waits until the live session is finished',async t => {
  const host = await site(t), p = await setup(host)
  await step(p)
  const saved = (await synced(p,host)).rows
  appendFileSync(join(host.root,'sw.js'),'\n// new release\n')
  await p.evaluate(async () => { await (await navigator.serviceWorker.ready).update() })
  await p.waitForFunction(async () => !!(await navigator.serviceWorker.ready).waiting)
  await expect(p.getByText(w.apply,{exact:false})).toHaveCount(0)
  assert.deepEqual(sorted((await local(p)).rows),sorted(saved))
  await finish(p)
  await synced(p,host)
  await p.getByText(w.apply,{exact:false}).click()
  await p.locator('.start').waitFor()
  await synced(p,host)
  assert.equal(host.db.prepare("SELECT count(*) n FROM Workout WHERE endedAt IS NOT NULL").get().n,1)
})

// Build the deprecated variant only in an isolated test directory. The production
// build always imports the WebAssembly version.
async function asm(root) {
  const { build } = await import('../../core/build/node_modules/esbuild/lib/main.js')
  const vite = await import('vite')
  const outfile = join(root,'..','baseline.mjs')
  await build({
    entryPoints:['../core/src/browser/core.mjs'], nodePaths:[resolve('../core/build/node_modules')],
    bundle:true,format:'esm',platform:'browser',target:'es2022',minify:true,outfile,
    define:{ 'globalThis.process':'undefined', process:'undefined' },external:['node:fs','node:crypto'],
    alias:{'sql.js/dist/sql-wasm-browser.js':'sql.js/dist/sql-asm-memory-growth.js'},
  })
  await vite.build({ logLevel:'error', build:{ outDir:root,emptyOutDir:true },
    resolve:{alias:{'../../../core/index.mjs':outfile,'../../core/index.mjs':outfile}} })
  execFileSync(process.execPath,['scripts/precache.mjs',root])
}
if (process.env.BENCH) for (const variant of ['wasm','asm']) test('benchmark ' + variant, async t => {
  const host = await site(t)
  if (variant === 'asm') await asm(host.root)
  const p = await host.device()
  await host.login(p)
  await importAndroid(p,'history')
  await synced(p,host)
  await p.evaluate(async () => { await navigator.serviceWorker.ready })
  const cdp = await p.context().newCDPSession(p)
  await p.context().setOffline(true)
  for (const rate of [4,6]) {
    await cdp.send('Emulation.setCPUThrottlingRate',{rate})
    await p.reload({timeout:60000})
    await button(p,s.resume).waitFor({timeout:60000})
    const load = Math.round(await p.evaluate(() => performance.now()))
    await tap(p,s.resume)
    const samples = []
    for (let i=0;i<5;i++) {
      // The Android archive includes lifts excluded by the web policy.
      // Advance past only those blocked slots before measuring an actual
      // set. Keep the full history, sample count and latency limit.
      await p.locator('main.entry, main > aside').first().waitFor()
      while (!await p.locator('main.entry').count()) {
        await tap(p,s.session_skip_btn)
        await tap(p,s.skip_slot_confirm_yes)
        await p.getByRole('dialog').waitFor({state:'hidden'})
      }
      await input(p).fill('۳۰')
      await expect(button(p,s.rating_ok)).toBeEnabled()
      const elapsed = await button(p,s.rating_ok).evaluate(btn => new Promise(resolve => {
        const stop = setTimeout(() => resolve(Infinity), 8000)
        const watch = new MutationObserver(() => {
          if (document.querySelector('[role=timer]')) {
            clearTimeout(stop)
            watch.disconnect()
            resolve(performance.now() - start)
          }
        })
        watch.observe(document.body,{childList:true,subtree:true})
        const start = performance.now()
        btn.click()
      }))
      assert.ok(Number.isFinite(elapsed))
      samples.push(Math.round(elapsed))
      await tap(p,s.timer_skip)
    }
    t.diagnostic(JSON.stringify({variant,rate,load,samples}))
    if (variant === 'wasm' && rate === 4) assert.ok(Math.max(...samples) < 200)
  }
})

test('finish between a stale pull and push cannot reopen the session', async t => {
  const host = await site(t), a = await setup(host), b = await host.device()
  await host.login(b)
  await button(b,w.transfer).waitFor()
  let release, paused
  const held = new Promise(resolve => { release = resolve })
  const ready = new Promise(resolve => { paused = resolve })
  await a.route('**/api/sync', async route => {
    if (route.request().postDataJSON().transactions.length) {
      paused()
      await held
    }
    await route.continue()
  })
  await step(a)
  await ready
  try {
    await tap(b,w.transfer)
    await tap(b,s.resume)
    await finish(b)
    await synced(b,host)
  } finally { release() }
  await synced(a,host)
  assert.equal(host.rows().filter(c=>c.table==='ActiveCursor').length,0)
  assert.ok(host.rows().find(c=>c.table==='Workout').row.endedAt)
  assert.equal(allSets(host).filter(c=>c.row.rating==='OK').length,1)
})

test('an open questionnaire cannot silently undo a synced red flag', async t => {
  const host = await site(t), a = await host.device(), b = await host.device()
  await host.login(a)
  await onboard(a)
  await synced(a,host)
  await host.login(b)
  for (const p of [a,b]) {
    await tap(p,s.home_nav_health)
    await tap(p,s.health_tab_questionnaire)
  }
  const yes = p => button(p.locator('#EXERTIONAL_CHEST_PAIN'),s.health_answer_yes)
  await yes(b).tap()
  await tap(b,s.onb_health_save_continue)
  await synced(b,host)
  await online(a)
  await expect.poll(async () => (await local(a)).rows.find(c => c.key==='EXERTIONAL_CHEST_PAIN').row.answer).toBe('YES')
  await expect(yes(a)).toHaveAttribute('aria-pressed','true')
  await tap(a,s.onb_health_save_continue)
  await a.getByText(s.gate_blocked_title).waitFor()
  await synced(a,host)
})

test('a preview picker is invalidated when another device changes movement limits', async t => {
  const host = await site(t), a = await host.device(), b = await host.device()
  await host.login(a)
  await onboard(a)
  await synced(a,host)
  await host.login(b)
  await a.locator('.group .row button').first().tap()
  await a.getByRole('dialog').waitFor()
  await tap(b,s.home_nav_health)
  for (const item of await b.locator('button.limit').all()) await item.tap()
  await tap(b,s.limits_save)
  await synced(b,host)
  await online(a)
  await expect.poll(async () => (await local(a)).rows.some(c=>c.table==='LimitRow')).toBe(true)
  await expect(a.getByRole('dialog')).toHaveCount(0)
})

test('logout closes sibling views and login recovers the shared unsent set', async t => {
  const host = await site(t), a = await setup(host)
  const b = await a.context().newPage()
  await b.goto(host.origin)
  await tap(b,s.resume)
  await b.route('**/api/sync',r=>r.abort())
  await step(b)
  await b.getByText(w.syncLabels.OFFLINE,{exact:true}).waitFor()
  await tap(a,w.backToday)
  await tap(a,s.home_nav_settings)
  await tap(a,w.logout)
  await tap(a.getByRole('dialog'),w.logout)
  await button(a,w.login).waitFor()
  await expect(button(b,w.login)).toBeVisible()
  await host.login(a,false)
  await synced(a,host)
  assert.equal(allSets(host).filter(c=>c.row.rating==='OK').length,1)
})

test('touch navigation, system back, rotation, short keyboard viewport and a suspended rest at 412', async t => {
  const host = await site(t), p = await host.device()
  const portrait = {width:412,height:915}
  await p.setViewportSize(portrait)
  const cdp = await p.context().newCDPSession(p)
  await host.login(p)
  await button(p,s.onb_restore_backup).waitFor()
  await p.evaluate(async () => { await navigator.serviceWorker.ready })
  const {data} = await cdp.send('Page.getAppManifest')
  const manifest = JSON.parse(data)
  assert.deepEqual([manifest.lang,manifest.dir,manifest.display,manifest.start_url],['fa','rtl','standalone','/'])
  assert.deepEqual(manifest.icons.map(i=>i.sizes),['192x192','512x512'])
  await p.getByRole('checkbox').check()
  await button(p,s.onb_disclaimer_accept).tap()
  await button(p,s.onb_next).waitFor()
  async function back(name) {
    await p.goBack()
    await expect(button(p,name)).toBeVisible()
  }
  await back(s.onb_disclaimer_accept)
  await onboard(p)
  await synced(p,host)
  await button(p,s.home_nav_settings).tap()
  await expect(button(p,'ویرایش برنامهٔ هفتگی')).toHaveCount(0)
  for (const name of [s.onb_profile_title,s.onb_style_title,s.settings_item_equipment_title,
    s.settings_item_health_title,s.settings_item_backup_title]) {
    await button(p,name).tap()
    await back(w.logout)
  }
  for (const name of [w.logout,w.erase,w.eraseLocal]) {
    await button(p,name).tap()
    await p.getByRole('dialog').waitFor()
    await back(w.sync)
    await expect(p.getByRole('dialog')).toHaveCount(0)
  }
  await back('عضلهٔ دیگر')
  await button(p,w.catalog).tap()
  await p.locator('main button').first().tap()
  await back(s.preview_back)
  await back('عضلهٔ دیگر')
  await button(p,'عضلهٔ دیگر').tap()
  await p.locator('dialog .muscle-list button').first().tap()
  await p.getByRole('dialog').waitFor()
  await p.goBack()
  await expect(p.locator('dialog .muscle-list')).toBeVisible()
  await back('عضلهٔ دیگر')
  await expect(p.getByRole('dialog')).toHaveCount(0)
  await begin(p)
  await work(p)
  for (const name of [s.session_history_btn,s.pain_button,s.session_skip_btn,s.session_swap_btn,s.session_finish_btn]) {
    await button(p,name).tap()
    await p.getByRole('dialog').waitFor()
    await back(s.rating_ok)
    await expect(p.getByRole('dialog')).toHaveCount(0)
  }
  await input(p).tap()
  await input(p).fill('۲۰')
  for (const size of [{width:412,height:480},{width:915,height:412},portrait]) {
    await p.setViewportSize(size)
    await shot(p,'short-'+size.height)
    await expect(input(p)).toBeInViewport({ratio:1})
    for (const name of [s.rating_easy,s.rating_ok,s.rating_hard])
      await expect(button(p,name)).toBeInViewport({ratio:1})
    assert.equal(await p.evaluate(()=>document.body.scrollWidth),size.width)
    await expect(input(p)).toHaveValue('۲۰')
  }
  await p.emulateMedia({colorScheme:'dark'})
  await p.evaluate(()=>{document.documentElement.style.fontSize='130%'})
  await shot(p,'touch-dark-412')
  await cdp.send('Network.emulateNetworkConditions',{offline:false,latency:500,downloadThroughput:128000,uploadThroughput:64000})
  await button(p,s.rating_ok).tap()
  await p.locator('footer').getByRole('timer').waitFor()
  await synced(p,host)
  await tap(p,s.timer_edit_last)
  await p.getByRole('dialog').waitFor()
  await back(s.timer_skip)
  await expect(p.getByRole('dialog')).toHaveCount(0)
  const background = await p.context().newPage()
  await background.bringToFront()
  await p.clock.setFixedTime(new Date(Date.now()+600000))
  await p.bringToFront()
  await p.evaluate(()=>document.dispatchEvent(new Event('visibilitychange')))
  await expect(button(p,s.rating_ok)).toBeEnabled()
  await back(s.resume)
  await tap(p,s.resume)
  await finish(p)
  await back(s.home_nav_history)
  await tap(p,s.home_nav_history)
  await p.locator('.history').first().tap()
  await back(s.preview_back)
  await back('عضلهٔ دیگر')
  await synced(p,host)
})

test('an expired session can still sign out locally with its queue intact', async t => {
  const host = await site(t), p = await setup(host)
  host.db.exec('UPDATE sessions SET expires=1')
  await step(p)
  await p.getByText(w.expired,{exact:false}).waitFor()
  await tap(p,w.backToday)
  await tap(p,s.home_nav_settings)
  await tap(p,w.logout)
  await tap(p.getByRole('dialog'),w.logout)
  await expect(button(p,w.login)).toBeVisible()
  assert.equal((await local(p)).outbox.length,1)
  await host.login(p,false)
  await synced(p,host)
  assert.equal(allSets(host).filter(c=>c.row.rating==='OK').length,1)
})

test('evicted storage pulls the complete synced history and treats Persian notes as text',async t => {
  const host = await site(t), p = await setup(host)
  const note = 'یادداشت تمرینی <b>آزمون ۱۲</b> & "کمر"'
  await tap(p,s.pain_button)
  await p.locator('textarea').fill(note)
  await tap(p,s.pain_sheet_submit)
  await tap(p,s.keypad_close)
  await finish(p)
  const expected = await synced(p,host)
  await p.close()
  const next = await p.context().newPage()
  const cdp = await p.context().newCDPSession(next)
  await cdp.send('Storage.clearDataForOrigin',{origin:host.origin,storageTypes:'indexeddb,local_storage,cache_storage,service_workers'})
  await next.goto(host.origin)
  await tap(next,s.home_nav_history)
  await next.locator('.history').first().tap()
  await expect(next.getByText(note,{exact:false})).toHaveCount(1)
  assert.deepEqual(sorted((await synced(next,host)).rows),sorted(expected.rows))
})

test('after login renewal the existing notification subscription can schedule a rest without a prompt',async t => {
  const host = await site(t), p = await setup(host)
  const {createECDH, randomBytes} = await import('node:crypto')
  const sub = {endpoint:'https://fcm.googleapis.com/fcm/send/synthetic',
    keys:{auth:randomBytes(16).toString('base64url'),p256dh:createECDH('prime256v1').generateKeys('base64url')}}
  await p.evaluate(sub => {
    localStorage.setItem('prefs',JSON.stringify({notifications:'ON'}))
    return fetch('/api/push/subscription',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(sub)})
  },sub)
  await p.addInitScript(sub=>{
    PushManager.prototype.getSubscription = async ()=>({toJSON:()=>sub})
    Notification.requestPermission = async ()=>{throw Error('unexpected prompt')}
  },sub)
  await p.reload()
  await tap(p,s.resume)
  host.db.exec('DELETE FROM sessions')
  await step(p)
  await p.getByText(w.expired,{exact:false}).tap()
  await host.login(p,false)
  await synced(p,host)
  await expect.poll(()=>host.db.prepare('SELECT count(*) n FROM timer').get().n).toBe(1)
})

test('saved gym: confirm new types and an existing edit in one save, never on open', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await importAndroid(p, 'cluster')
  const gear = async () => (await synced(p,host)).rows.filter(r=>r.table==='EquipmentRow')
    .map(r=>JSON.parse(r.row.item)).sort((a,b)=>a.id.localeCompare(b.id))
  const before = await gear()
  await p.locator('.new-equipment').tap()
  const fresh = p.locator('.gear-list').first()
  await expect(fresh.locator('[aria-checked=true]')).toHaveCount(17)
  await expect(fresh.locator('.picture')).toHaveCount(17)
  await p.goBack()
  await expect(p.locator('.new-equipment')).toBeVisible()
  assert.deepEqual(await gear(),before)
  await p.locator('.new-equipment').tap()
  await fresh.getByRole('switch',{name:'الپتیکال'}).tap()
  const bar = before.find(item=>item.type==='barbell')
  await p.getByRole('switch',{name:bar.nameFa,exact:true}).tap()
  await tap(p,s.equip_save_changes)
  await expect(p.locator('.gear-list')).toHaveCount(0)
  await p.reload()
  await button(p,s.resume).waitFor()
  await expect(p.locator('.new-equipment')).toHaveCount(0)
  const after = await gear()
  assert.equal(after.length,before.length+17)
  for (const item of before)
    assert.deepEqual(after.find(r=>r.id===item.id),item===bar ? {...item,available:!item.available} : item)
  assert.equal(after.find(r=>r.type==='elliptical').available,false)
  assert.equal(after.find(r=>r.type==='ez_bar').available,true)
})

test('assisted pull-up buttons, edit and summary use help while storage stays signed', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await onboard(p)
  await chooseOnly(p,'LATS','assisted_pull_up')
  await p.locator('.start').tap()
  await work(p)
  await input(p).fill('۲۰')
  await tap(p,'کمک بیشتر، آسان‌تر')
  await expect(input(p)).toHaveValue('۲۵')
  await tap(p,'کمک کمتر، سخت‌تر')
  await expect(input(p)).toHaveValue('۲۰')
  await expect(p.locator('.help')).toContainText('۲۰ کیلو کمک')
  await tap(p,s.rating_ok)
  await tap(p,s.timer_edit_last)
  await expect(input(p.getByRole('dialog'))).toHaveValue('۲۰')
  await tap(p.getByRole('dialog'),'کمک بیشتر، آسان‌تر')
  await tap(p,s.edit_set_save)
  await p.getByRole('dialog').waitFor({state:'hidden'})
  await finish(p)
  await expect(p.locator('.records')).toContainText('۲۵ کیلو کمک')
  await synced(p,host)
  assert.ok(allSets(host).some(r=>r.row.exerciseId==='assisted_pull_up' && r.row.loadGrams===-25000))
})

test('back extension keeps the engine load in entry and edit',async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await onboard(p)
  await chooseOnly(p,'LOWER_BACK','back_extension_45')
  await p.locator('.start').tap()
  await work(p,null)
  await expect(input(p)).toHaveCount(0)
  await expect(p.locator('.fixed')).toContainText('بدون وزنه')
  await tap(p,s.rating_ok)
  await tap(p,s.timer_edit_last)
  const edit = p.getByRole('dialog')
  await expect(input(edit)).toHaveCount(0)
  await edit.getByRole('textbox',{name:s.session_reps_header}).fill('۱۲')
  await tap(edit,s.edit_set_save)
  await edit.waitFor({state:'hidden'})
  await finish(p)
  await synced(p,host)
  assert.ok(allSets(host).some(r => r.row.exerciseId === 'back_extension_45' && r.row.loadGrams === 0))
})

test('blocked deletion waits for the other connection and explains what to close', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await onboard(p)
  await synced(p,host)
  // Keep an unrelated connection open, as an older tab could do.
  await p.evaluate(()=>new Promise(resolve=>{
    const request = indexedDB.open('training')
    request.onsuccess = ()=>{window.blocker=request.result;resolve()}
  }))
  await tap(p,s.home_nav_settings)
  await tap(p,w.eraseLocal)
  await tap(p.getByRole('dialog'),w.eraseLocal)
  await expect(p.getByRole('dialog').getByRole('alert')).toContainText('صفحه‌های دیگر برنامه را ببند')
  await p.evaluate(()=>window.blocker.close())
  await button(p,w.login).waitFor()
  assert.equal(await p.evaluate(async()=>(await indexedDB.databases()).some(d=>d.name==='training')),false)
})

test('balance countdown survives offline reload and stretches follow the last rest', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await onboard(p)
  await chooseOnly(p,'LATS','assisted_pull_up')
  await p.locator('.start').tap()
  await p.locator('footer button').first().waitFor()
  while (await button(p,s.session_warmup_done).count() || await button(p,s.timer_skip).count()) {
    if (await button(p,s.timer_skip).count()) await tap(p,s.timer_skip)
    else await step(p)
  }
  await tap(p,'شروع زمان')
  await expect(button(p,'از اول')).toBeDisabled()
  await synced(p,host)
  await p.context().setOffline(true)
  await p.reload()
  await tap(p,s.resume)
  await expect(button(p,'از اول')).toBeDisabled()
  await tap(p,'انجام شد')
  await expect(button(p,s.rating_ok)).toBeVisible()
  for (let i=0; i<3; i++) {
    await step(p)
    await tap(p,s.timer_skip)
  }
  await expect(p.locator('.drill')).toBeVisible()
  await expect(p.getByText('کشش',{exact:true})).toBeVisible()
  await tap(p,'امروز نه')
  await tap(p,s.session_finish_and_summary)
  await expect(p.locator('.extras')).toContainText('انجام شد')
  await expect(p.locator('.extras')).not.toContainText('رد شد')
  await expect(p.locator('.extras .row')).toHaveCount(1)
  await online(p)
  await synced(p,host)
  assert.equal(allSets(host).filter(r=>r.row.rating==='OK').length,3)
})

test('home round resumes offline with the next move and no gym sets', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await onboard(p)
  await synced(p,host)
  await p.evaluate(async () => { await navigator.serviceWorker.ready })
  await p.context().setOffline(true)
  await p.locator('.visits .focus').tap()
  await tap(p,'امروز خانه‌ام: تمرین خانه')
  await expect(p.locator('.drill')).toContainText('هر بار ۳ ثانیه')
  await expect(p.getByRole('timer')).toHaveCount(0)
  const first = await p.locator('.drill h1').innerText()
  await p.getByRole('switch',{name:'راحت بود'}).tap()
  await tap(p,'انجام شد')
  await expect(p.locator('.drill h1')).not.toHaveText(first)
  const second = await p.locator('.drill h1').innerText()
  await p.reload()
  await p.locator('.home-round').tap()
  await expect(p.locator('.drill h1')).toHaveText(second)
  await tap(p,'امروز نه')
  await expect(p.locator('.drill h1')).not.toHaveText(second)
  await tap(p,s.preview_back)
  await tap(p,s.home_nav_history)
  await p.locator('.journal summary').tap()
  await expect(p.locator('.journal details')).toContainText(first)
  await expect(p.locator('.journal details')).not.toContainText(second)
  await online(p)
  await synced(p,host)
  assert.equal(allSets(host).length,0)
  assert.equal(host.rows().filter(r=>r.table==='Workout').length,0)
})

test('short knee day keeps the explicit focus and the five core picks', async t => {
  const host = await site(t), p = await host.device()
  await host.login(p)
  await onboard(p)
  await p.locator('.shorter').tap()
  await p.locator('.visits .focus').tap()
  await tap(p,'زانو و کمر')
  await expect(p.locator('dialog')).toHaveCount(0)
  // The title names the muscles that are really in the visit.
  await expect(p.locator('.visits .focus')).toHaveText(/^امروز زانو، ساق و کمر\s*$/)
  await expect(p.locator('.shorter')).toHaveAttribute('aria-checked','true')
  await expect(p.locator('.pick[aria-pressed=true]')).toHaveCount(5)
  await expect(p.locator('.start')).toBeEnabled()
})

test('repeated refused uploads keep a working set until the owner retries', async t => {
  const host = await site(t), p = await setup(host)
  const before = allSets(host).length
  let refused = 0
  await p.route('**/api/sync', route => {
    if (!route.request().postDataJSON().transactions.length) return route.continue()
    refused++
    return route.fulfill({ status: 400, json: {error:'invalid_input'} })
  })
  await step(p)
  await expect(p.getByText(w.retrySync)).toBeVisible()
  const pending = await local(p)
  assert.ok(pending.outbox.length)
  assert.equal(pending.rows.filter(x => x.table === 'SetLog').length, before + 1)
  const attempts = refused
  await tap(p, w.retry)
  await expect.poll(() => refused).toBeGreaterThan(attempts)
  await expect(p.getByText(w.retrySync)).toBeVisible()
  assert.deepEqual((await local(p)).outbox,pending.outbox)
  assert.equal(allSets(host).length,before)
  await p.unroute('**/api/sync')
  await tap(p, w.retry)
  await synced(p,host)
  await expect(p.getByText(w.retrySync)).toHaveCount(0)
  assert.equal(allSets(host).length,before + 1)
})

test('a second device receiving two sets revokes an already confirmed export', async t => {
  const host = await site(t), a = await setup(host), b = await host.device()
  await host.login(b)
  await synced(b, host)
  await tap(b,s.home_nav_settings)
  await tap(b,s.settings_item_backup_title)
  await b.getByLabel(s.backup_pick_file_button).setInputFiles(parity + 'cluster.bsbak')
  await b.getByLabel(s.backup_restore_password_label).fill(fixtureKey)
  await tap(b,s.backup_inspect_button)
  const confirm = b.getByRole('checkbox')
  const restoreButton = button(b, s.backup_confirm_restore_button)
  await expect(confirm).toBeDisabled()
  const [file] = await Promise.all([b.waitForEvent('download'),tap(b,w.export)])
  const saved = JSON.parse(readFileSync(await file.path(),'utf8')).rows
  await confirm.check()
  await expect(restoreButton).toBeEnabled()
  await a.context().setOffline(true)
  await step(a)
  await step(a)
  await online(a)
  await synced(a,host)
  const added = allSets(host).filter(set => !saved.some(x => x.table === set.table && x.key === set.key))
  assert.equal(added.length,2)
  await online(b)
  await expect(b.getByText(w.outdated)).toBeInViewport()
  await expect(confirm).not.toBeChecked()
  await expect(confirm).toBeDisabled()
  await expect(restoreButton).toBeDisabled()
  const {rows} = await synced(b,host)
  for (const set of added) assert.deepEqual(rows.find(x => x.table === set.table && x.key === set.key),set)
})

// Use a separately built release so the upgrade exercises the old shell, worker,
// IndexedDB and server format. No changes are made to the supplied release.
if (process.env.OFFLINE_STARTS) test('one-tap release upgrade and 100 offline starts at 4x CPU slowdown', async t => {
  const old = resolve(process.env.RELEASE_ROOT, 'web')
  const { default: labels } = await import(join(old, 'app/src/generated/strings.ts'))
  const host = await site(t,old), p = await host.device()
  await host.login(p)
  await onboard(p,'no',labels)
  const before = await synced(p,host)
  await p.evaluate(async () => { await navigator.serviceWorker.ready })
  await host.upgrade()
  const throttle = async page => {
    const cdp = await page.context().newCDPSession(page)
    await cdp.send('Emulation.setCPUThrottlingRate',{rate:4})
  }
  await throttle(p)
  const times = { update: [], single: [], paired: [] }
  async function measure(page,group) {
    const begin = performance.now()
    try {
      await page.reload({waitUntil:'commit',timeout:30000})
      await page.locator('.start').waitFor({timeout:30000})
      const ms = Math.round(performance.now()-begin)
      times[group].push(ms)
      if(ms >= 8000) t.diagnostic(JSON.stringify({group,ms,resources:await page.evaluate(() =>
        performance.getEntriesByType('resource').filter(r=>r.duration>500).map(r=>[r.name.split('/').pop(),r.duration]))}))
    } catch (e) {
      t.diagnostic(await page.locator('body').innerText({timeout:1500}).catch(()=> 'No document'))
      throw e
    }
    await expect(page.locator('body')).not.toContainText('سرور')
  }
  for(let i=0;i<10;i++){
    if(i) appendFileSync(join(host.root,'sw.js'),'\n// release '+i+'\n')
    await p.evaluate(async () => {
      await (await navigator.serviceWorker.ready).update()
      window.dispatchEvent(new Event('online'))
    })
    const update = p.getByText(w.apply,{exact:false})
    await update.waitFor({timeout:30000})
    if(!i) await expect(p.locator('body')).toContainText('سرور')
    await Promise.all([p.waitForEvent('framenavigated',{predicate:f=>f===p.mainFrame(),timeout:30000}),update.tap()])
    await p.locator('.start').waitFor({timeout:30000})
    await expect(p.locator('body')).not.toContainText('سرور')
    await p.context().setOffline(true)
    await measure(p,'update')
    if(i!==9) await p.context().setOffline(false)
  }
  // Part of a home round is still queued on this phone.
  await p.locator('.home-round').tap()
  await tap(p,'انجام شد')
  await expect.poll(async ()=>(await local(p)).outbox.length).toBeGreaterThan(0)
  const saved = await local(p)
  for(let i=0;i<40;i++) await measure(p,'single')
  const sibling = await p.context().newPage()
  await throttle(sibling)
  await sibling.goto(host.origin)
  for(let i=0;i<25;i++) await Promise.all([measure(p,'paired'),measure(sibling,'paired')])
  for(const page of [p,sibling]){
    const current=await local(page)
    assert.deepEqual(current.outbox,saved.outbox)
    assert.deepEqual(sorted(current.rows),sorted(saved.rows))
  }
  assert.deepEqual(sorted(host.rows()), sorted(before.rows))
  for(const [group,samples] of Object.entries(times)) {
    samples.sort((a,b)=>a-b)
    const at = q=>samples[Math.ceil(q*samples.length)-1]
    t.diagnostic(JSON.stringify({group,n:samples.length,median:at(.5),p95:at(.95),max:at(1),over8:samples.filter(t=>t>=8000).length}))
  }
  assert.equal(Object.values(times).flat().length,100)
})

test('expired offline visit keeps edits after reload and returns to Today without a summary',async t=>{
  const host=await site(t), p=await setup(host)
  await step(p)
  await synced(p,host)
  const before=allSets(host).length
  await p.context().setOffline(true)
  await p.clock.setFixedTime(new Date(Date.now()+86400000))
  await p.reload()
  await button(p,w.closeVisit).waitFor()
  await expect(p.locator('.resume,.entry,.drill,[role=timer]')).toHaveCount(0)
  await tap(p,w.checkSets)
  await tap(p,s.edit_btn)
  await input(p.getByRole('dialog')).fill('۲۵')
  await tap(p,s.edit_set_save)
  await p.getByText(s.edit_list_title).waitFor()
  await p.reload()
  await tap(p,w.closeVisit)
  await p.locator('.start').waitFor()
  await expect(p.getByText(s.summary_title)).toHaveCount(0)
  await online(p)
  await synced(p,host)
  assert.equal(allSets(host).length,before)
  assert.ok(allSets(host).some(x=>x.row.rating && x.row.loadGrams===12500))
  assert.equal(host.rows().filter(x=>x.table==='ActiveCursor').length,0)
})

for (const closed of [false,true]) test(closed ? 'closed visit needs a connected retry for late pain' : 'expired visit stops the lift offline and needs a connected retry', async t=>{
  const host=await site(t), p=await setup(host)
  await input(p).fill('۲۰')
  await tap(p,s.rating_hard)
  await p.locator('footer').getByRole('timer').waitFor()
  await tap(p,s.timer_skip)
  if (closed) await finish(p)
  await synced(p,host)
  const before = allSets(host)
  await p.context().setOffline(true)
  await p.clock.setFixedTime(new Date(Date.now()+86400000))
  async function reopen(){
    await p.reload()
    if(closed){
      await tap(p,s.home_nav_history)
      await p.locator('.history').first().tap()
      return p.locator('.records')
    }
    await tap(p,w.checkSets)
    return p.getByRole('dialog')
  }
  const rows=await reopen()
  await expect(rows).toContainText(s.rating_hard)
  if(!closed) await tap(p,s.edit_btn)
  await tap(p,s.pain_button)
  await expect(p.getByRole('dialog')).toContainText('این حرکت تا بررسی دوباره پیشنهاد نمی‌شود.')
  await tap(p,s.area_elbow)
  await p.locator('dialog textarea').fill('  نمونه  ')
  const queued = (await local(p)).outbox
  await tap(p,'ثبت درد')
  await expect(p.getByRole('alert')).toHaveText(w.painUnconfirmed)
  await expect(p.getByRole('alert')).toBeInViewport()
  await expect(p.locator('dialog textarea')).toHaveValue('  نمونه  ')
  await expect(button(p,s.area_elbow)).toHaveAttribute('aria-pressed','true')
  const stopped = await local(p)
  assert.deepEqual(stopped.outbox.slice(0,-1),queued)
  assert.deepEqual(stopped.outbox.at(-1).changes.map(c=>c.table),['ExercisePain'])
  assert.ok(stopped.rows.some(c=>c.table==='ExercisePain' && c.row.status==='NEEDS_CHECK'))
  assert.ok(!stopped.rows.some(c=>c.table==='PainRow'))
  if (!closed) {
    await reopen()
    await tap(p,s.pain_button)
    await expect(p.locator('dialog [aria-pressed=true]')).toHaveCount(0)
    await expect(p.locator('dialog textarea')).toHaveValue('')
    await tap(p,s.area_elbow)
    await p.locator('dialog textarea').fill('  نمونه  ')
  }
  await online(p)
  await synced(p,host)
  assert.equal(host.rows().filter(r=>r.table==='PainRow').length,0)
  await tap(p,'ثبت درد')
  await expect(p.locator('dialog textarea')).toHaveCount(0,{timeout:20000})
  if (closed) await expect(p.getByRole('dialog')).toHaveCount(0)
  await synced(p,host)
  await p.context().setOffline(true)
  await expect(rows).toContainText('· درد')
  await expect(rows).not.toContainText(s.rating_hard)
  const confirmed = await reopen()
  await expect(confirmed).toContainText('· درد')
  await expect(confirmed.getByRole('button',{name:s.pain_button})).toHaveCount(0)
  await expect(confirmed.getByRole('button',{name:s.edit_btn})).toHaveCount(0)
  await expect(confirmed.getByRole('button',{name:'ویرایش درد'})).toHaveCount(0)
  await online(p)
  const {rows:syncedRows}=await synced(p,host)
  assert.deepEqual(sorted(allSets(host)), sorted(before))
  const pain=syncedRows.filter(r=>r.table==='PainRow')
  assert.equal(pain.length,1)
  assert.equal(pain[0].row.area,'ELBOW')
  assert.equal(pain[0].row.noteFa,'نمونه')
})

for (const form of ['health', 'pain']) test('restorePending keeps the refused ' + form + ' draft through a negative receipt', async t => {
  const host = await site(t), p = await setup(host)
  await p.setViewportSize({ width: 360, height: 640 })
  await p.emulateMedia({ colorScheme: form === 'pain' ? 'dark' : 'light' })
  await step(p, '۲۵')
  const before = await synced(p, host)
  const workSets = rows => rows.filter(c => c.table === 'SetLog' && !JSON.parse(c.row.token).isWarmup)
  const [first] = workSets(before.rows)
  assert.equal(first.row.loadGrams, 12500)
  await tap(p, w.backToday)
  await tap(p, s.home_nav_settings)
  await tap(p, s.settings_item_backup_title)
  await p.getByLabel(s.backup_pick_file_button).setInputFiles('../../core/data/src/test/resources/fixtures/v7.bsbak')
  await p.getByLabel(s.backup_restore_password_label).fill(fixtureKey)
  await tap(p, s.backup_inspect_button)
  const confirm = p.getByRole('checkbox')
  await confirm.waitFor()
  await Promise.all([p.waitForEvent('download'), tap(p, w.export)])
  await confirm.check()

  // Lose the final request before it reaches the server. The receipt must
  // survive reload and the server must answer negatively on reconnect.
  let interrupted = false
  await p.route('**/api/sync', route => {
    const request = route.request().postDataJSON()
    if (request.restore && request.transactions.length) interrupted = true
    return interrupted ? route.abort() : route.continue()
  })
  await tap(p, s.backup_confirm_restore_button)
  await p.getByText(w.connection).waitFor()
  assert.ok(interrupted)
  await p.context().setOffline(true)
  await p.reload()
  await p.getByText(w.restorePending).waitFor()
  await p.evaluate(() => { document.documentElement.style.fontSize = '130%' })
  const yes = button(p.locator('#currentPain'), s.health_answer_yes)
  const submit = button(p, form === 'health' ? s.onb_health_save_continue : s.pain_sheet_submit)
  if (form === 'health') {
    await tap(p, s.home_nav_settings)
    await tap(p, s.settings_item_health_title)
    await tap(p, s.health_tab_questionnaire)
    await yes.tap()
  } else {
    await tap(p, s.resume)
    await tap(p, s.pain_button)
    await tap(p, s.area_knee)
    await p.locator('dialog textarea').fill('نمونه')
  }
  await submit.tap()
  async function checkDraft() {
    await expect(p.getByText(w.connection)).toBeInViewport({ ratio: 1 })
    await expect(submit).toBeInViewport({ ratio: 1 })
    await expect(submit).toBeEnabled()
    if (form === 'health') {
      await expect(yes).toHaveAttribute('aria-pressed', 'true')
      await expect(p.locator('main.settings')).toHaveCount(0)
    } else {
      await expect(p.locator('dialog textarea')).toHaveValue('نمونه')
      await expect(button(p, s.area_knee)).toHaveAttribute('aria-pressed', 'true')
      await expect(p.locator('.ratings')).toHaveCount(0)
    }
    const data = await local(p)
    assert.equal(data.outbox.length, 0)
    assert.equal(data.rows.find(c => c.key === 'currentPain').row.answer, 'NO')
    assert.ok(!data.rows.some(c => c.table === 'PainRow'))
    assert.deepEqual(workSets(data.rows), [first])
  }
  await checkDraft()
  await shot(p, 'pending-' + form)
  assert.ok((await local(p)).meta[0].receipt)
  await p.unroute('**/api/sync')
  await online(p)
  await expect.poll(async () => !!(await local(p)).meta[0].receipt, { timeout: 30000 }).toBe(false)
  await checkDraft()
  await submit.tap()
  if (form === 'health') await p.locator('main.settings').waitFor()
  else await p.locator('dialog textarea').waitFor({ state: 'hidden' })
  const { rows } = await synced(p, host)
  if (form === 'health') {
    assert.equal(rows.find(c => c.key === 'currentPain').row.answer, 'YES')
    await tap(p, 'امروز')
    await expect(p.getByText(s.gate_current_pain_blocked_title)).toBeVisible()
    await expect(button(p, s.resume)).toHaveCount(0)
  } else {
    const events = rows.filter(c => c.table === 'PainRow')
    assert.equal(events.length, 1)
    assert.equal(events[0].row.exerciseId, first.row.exerciseId)
    assert.equal(events[0].row.noteFa, 'نمونه')
    assert.deepEqual(workSets(rows).filter(c => c.row.status === 'DONE'), [first])
    await expect(p.locator('.ratings')).toHaveCount(0)
  }
})

for (const theme of ['light','dark']) test('late pain survives a lost history response in '+theme, async t=>{
  const host = await site(t), p = await setup(host)
  await p.setViewportSize({width:360,height:640})
  await p.emulateMedia({colorScheme:theme})
  await p.addInitScript(() => document.addEventListener('DOMContentLoaded', () => {
    document.documentElement.style.fontSize = '130%'
  }))
  await p.evaluate(() => { document.documentElement.style.fontSize = '130%' })
  await step(p,'۲۵')
  await tap(p,s.timer_skip)
  await finish(p)
  await synced(p,host)
  const first = allSets(host).find(c=>!JSON.parse(c.row.token).isWarmup).row
  await tap(p,w.backToday)
  await tap(p,s.home_nav_history)
  await p.locator('.history').first().tap()
  await tap(p,s.pain_button)
  await tap(p,s.area_elbow)
  await p.locator('dialog textarea').fill('نمونه')
  await p.evaluate(loseReply=>{
    const send = window.fetch.bind(window)
    window.fetch = async (url,options)=>{
      if (url!=='/api/sync') return send(url,options)
      if (window.acceptedPain) throw Error('lost read')
      const tx = JSON.parse(options.body).transactions.find(x=>x.changes.some(c=>c.table==='PainRow'))
      const response = await send(url,options)
      if (tx && (await response.clone().json()).applied.includes(tx.id)) {
        window.acceptedPain = true
        if (loseReply) throw Error('lost reply')
      }
      return response
    }
  },theme==='light')
  await tap(p,'ثبت درد')
  const alert = p.getByRole('alert')
  await expect(alert).toHaveText('این حرکت متوقف شد. ثبت درد در تاریخچه کامل نشد. وصل که شدی دوباره بزن.')
  await expect(alert).toBeInViewport({ratio:1})
  await expect(button(p,'ثبت درد')).toBeInViewport({ratio:1})
  await expect(p.locator('dialog textarea')).toHaveValue('نمونه')
  await expect(button(p,s.area_elbow)).toHaveAttribute('aria-pressed','true')
  assert.equal(await p.evaluate(()=>window.acceptedPain),true)
  await shot(p,'late-stop-'+theme)
  await p.context().setOffline(true)
  await p.reload()
  await p.locator('.start').waitFor()
  await expect(p.locator('.pick[data-exercise="'+first.exerciseId+'"]')).toHaveCount(0)
  const stopped = (await local(p)).rows.find(c=>c.table==='ExercisePain' && c.key===first.exerciseId)
  assert.equal(stopped.row.status,'NEEDS_CHECK')
  await tap(p,s.pain_followup_no)
  await expect(button(p,s.pain_followup_no)).toHaveCount(0)
  await expect(p.locator('.home-round')).toHaveCount(0)
  await shot(p,'late-reopened-'+theme)
  await tap(p,s.home_nav_history)
  await p.locator('.history').first().tap()
  await tap(p,s.pain_button)
  await expect(p.locator('dialog [aria-pressed=true]')).toHaveCount(0)
  await expect(p.locator('dialog textarea')).toHaveValue('')
  await tap(p,'ثبت درد')
  await expect(alert).toHaveText(w.painRetry)
  const original = host.rows().filter(c=>c.table==='PainRow')
  assert.equal(original.length,1)
  assert.equal(original[0].row.area,'ELBOW')
  assert.equal(original[0].row.noteFa,'نمونه')
  if (theme==='light') {
    // Let only the untouched retry recover the first submission.
    await button(p,'ثبت درد').evaluate(button=>{
      const send = window.fetch
      window.fetch = (url,options)=>url==='/api/sync' ? Promise.reject(Error('offline')) : send(url,options)
      button.addEventListener('click',()=>{ window.fetch = send },{once:true})
    })
    await p.context().setOffline(false)
    await expect.poll(()=>p.evaluate(()=>navigator.onLine)).toBe(true)
    await expect(button(p,'ثبت درد')).toBeEnabled()
    await tap(p,'ثبت درد')
    await expect(p.locator('dialog [aria-pressed=true]')).toHaveCount(0)
    await expect(p.locator('dialog textarea')).toHaveValue('')
  } else {
    // Background confirmation must leave the draft visible.
    await tap(p,s.area_knee)
    await p.locator('dialog textarea').fill('پیش‌نویس')
    await online(p)
    await expect(button(p,s.area_knee)).toHaveAttribute('aria-pressed','true')
    await expect(p.locator('dialog textarea')).toHaveValue('پیش‌نویس')
  }
  await expect(alert).toHaveText('درد این ست قبلاً ثبت شده است: آرنج. همان گزارش می‌ماند.',{timeout:20000})
  await expect(alert).toBeInViewport({ratio:1})
  await expect(button(p,'ثبت درد')).toBeDisabled()
  await expect(p.locator('dialog textarea')).toHaveValue(theme==='light'?'':'پیش‌نویس')
  await expect(button(p,s.keypad_close)).toBeInViewport()
  await shot(p,'late-confirmed-'+theme)
  await tap(p,s.keypad_close)
  await expect(p.getByRole('dialog')).toHaveCount(0)
  await expect(p.locator('.late-pain')).toHaveCount(0)
  await expect(p.locator('main')).toContainText('نمونه')
  await synced(p,host)
  for (const rows of [host.rows(),(await local(p)).rows]) {
    assert.deepEqual(rows.filter(c=>c.table==='PainRow'),original)
    assert.equal(rows.find(c=>c.table==='ExercisePain').row.status,'RETURNING')
  }
})

async function weeklyToday(host, p) {
  await host.login(p)
  await onboard(p)
  await tap(p,s.home_nav_settings)
  await tap(p,'هفتگی بر اساس عضله')
  await tap(p,s.preview_back)
  await p.locator('.program-days').waitFor()
  await synced(p,host)
}

test('weekly muscle sheet can add a hamstring helper on day one', async t=>{
  const host=await site(t), p=await host.device()
  await weeklyToday(host,p)
  await p.context().setOffline(true)
  await tap(p,'عضلهٔ دیگر')
  await p.locator('[data-add-muscle="HAMSTRINGS"]').tap()
  await p.locator('[data-add="back_extension_45"]').tap()
  await expect(button(p,'برداشتن حرکت اضافه')).toBeVisible()
  await shot(p,'helper')
  await tap(p,'برداشتن حرکت اضافه')
  await expect(button(p,'برداشتن حرکت اضافه')).toHaveCount(0)
})

test('weekly day picker refreshes offline across midnight without a free day before Start',async t=>{
  const host=await site(t), p=await host.device()
  await p.clock.install({time:new Date('2026-04-02T23:58:00Z')})
  await weeklyToday(host,p)
  await p.context().setOffline(true)
  const days=p.locator('.program-days button')
  await days.nth(2).tap()
  await expect(days.nth(2)).toHaveAttribute('aria-pressed','true')
  await p.clock.fastForward(125000)
  await expect(days.first()).toHaveAttribute('aria-pressed','true')
  await p.locator('.start').tap()
  await p.locator('.entry, .drill').waitFor()
  const workout=(await local(p)).rows.find(r=>r.table==='Workout')
  assert.equal(JSON.parse(workout.row.plan).slots[0].programKey,11)
})
