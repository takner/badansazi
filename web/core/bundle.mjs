import { build } from './build/node_modules/esbuild/lib/main.js'
import { gzipSync } from 'node:zlib'
import { copyFileSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

await build({
  entryPoints: ['src/browser/core.mjs'],
  bundle: true, format: 'esm', platform: 'browser', target: 'es2022',
  nodePaths: [resolve('build/node_modules')],
  define: { 'globalThis.process': 'undefined', process: 'undefined' }, external: ['node:fs', 'node:crypto'],
  minify: true, outfile: 'build/dist/core.mjs',
})
copyFileSync('build/node_modules/sql.js/dist/sql-wasm-browser.wasm', 'build/dist/sql-wasm-browser.wasm')
const bundle = readFileSync('build/dist/core.mjs')
console.log(bundle.length, 'bytes,', gzipSync(bundle).length, 'gzipped')
