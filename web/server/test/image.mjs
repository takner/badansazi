// Run explicitly after docker build. No proxy, exposed port or external network.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { hidden } from './terminal.mjs'

// Use a fresh project and volume, and explicitly disable Traefik and networking.
const project = 'body-test-' + randomUUID()
const args = ['compose', '-p', project, '--env-file', 'web/deploy/.env.example',
  '-f', 'web/deploy/compose.yml', '-f', 'web/server/test/image.yml']
const compose = (...cmd) => execFileSync('docker', [...args, ...cmd], { encoding: 'utf8' }).trim()
const secret = randomUUID()
try {
  compose('up', '--no-build', '--wait', '--wait-timeout', '45')
  await hidden('docker ' + args.join(' ') + ' exec -it body node dist/set-password.js', secret)
  const check = `
    import assert from 'node:assert/strict'
    import { readFileSync, statSync } from 'node:fs'
    assert.notEqual(process.getuid(), 0)
    assert.equal(statSync('/data/vapid.json').mode & 0o777, 0o600)
    const base = 'http://127.0.0.1:8080'
    assert.match(await (await fetch(base + '/')).text(), /dir="rtl"/)
    const worker = await (await fetch(base + '/sw.js')).text()
    const assets = JSON.parse(worker.match(/const files = (.*)/)[1])
    const wasm = await fetch(base + assets.find(path => path.endsWith('.wasm')))
    assert.equal(wasm.headers.get('content-type'), 'application/wasm')
    await WebAssembly.compileStreaming(wasm)
    assert.ok(assets.includes('/media/manifest.json'))
    assert.ok(assets.includes('/body/figure.svg'))
    assert.ok(assets.includes('/body/figure.source.json'))
    const catalog = await (await fetch(base + '/catalog.json')).json()
    const media = await (await fetch(base + '/media/manifest.json')).json()
    assert.equal(media.length, catalog.exercises.length)
    for (const { file, posterFile } of media) {
      assert.ok(assets.includes('/media/' + file))
      assert.ok(assets.includes('/media/' + posterFile))
    }
    assert.ok(catalog.moves.length)
    for (const { id } of catalog.moves) assert.ok(assets.includes('/media/moves/' + id + '.webp'))
    const js = await (await fetch(base + assets.find(path => path.startsWith('/assets/index-') && path.endsWith('.js')))).text()
    assert.ok(!js.includes('body-demo-v1') && js.includes('/api/'))
    const headers = { origin: process.env.ORIGIN, 'content-type': 'application/json' }
    const post = (path, body) => fetch(base + path, { method: 'POST', headers, body: JSON.stringify(body) })
    const login = await post('/api/login', { password: readFileSync(0, 'utf8') })
    assert.equal(login.status, 200)
    headers.cookie = login.headers.get('set-cookie').split(';')[0]
    const sync = await post('/api/sync', { schema: 7, deviceId: 'test', cursor: 0, transactions: [] })
    assert.equal(sync.status, 200)
    assert.deepEqual((await sync.json()).changes, [])
  `
  execFileSync('docker', [...args, 'exec', '-T', 'body', 'node', '--input-type=module', '-e', check], { input: secret })
  const file = compose('exec', '-T', 'body', 'ls', '/data/backups')
  assert.match(file, /^\d{4}-\d{2}-\d{2}\.sqlite$/)
  compose('stop', 'body')
  compose('run', '--rm', '-T', 'body', 'node', 'dist/restore.js', file)
  console.log('Healthy, non-root, VAPID 0600, RTL, hidden password, login, sync and offline restore passed')
} finally {
  compose('down', '--volumes')
}
