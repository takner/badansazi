import { readFile, readdir, writeFile } from 'node:fs/promises'
import { createHash } from 'node:crypto'
import { join } from 'node:path'
const directory = process.argv[2] ?? 'dist'
const urls = []
const hash = createHash('sha256')
async function visit(dir = '') {
  for (const item of (await readdir(join(directory, dir), { withFileTypes: true })).sort((a, b) =>
    a.name.localeCompare(b.name),
  )) {
    const path = dir + '/' + item.name
    if (item.isDirectory()) await visit(path)
    else if (path !== '/sw.js') {
      urls.push(path)
      hash.update(path).update(await readFile(join(directory, path)))
    }
  }
}
await visit()
const source = await readFile('scripts/sw.js', 'utf8')
const version = hash.update(source).digest('hex').slice(0, 20)
const worker = source
  .replace('__CACHE__', 'body-shell-' + version)
  .replace('__FILES__', JSON.stringify(urls))
  .replace('__NOTICE__', JSON.stringify((await import('../src/web.ts')).w.alert))
await writeFile(join(directory, 'sw.js'), worker)
