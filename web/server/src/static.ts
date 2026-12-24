import { createReadStream, existsSync, realpathSync, statSync } from 'node:fs'
import { extname, join, sep } from 'node:path'
import type { ServerResponse } from 'node:http'
import { pipeline } from 'node:stream/promises'
import { check } from './input.js'

const types: Record<string, string> = {
  '.wasm': 'application/wasm', '.txt': 'text/plain; charset=utf-8',
  '.html': 'text/html; charset=utf-8', '.css': 'text/css', '.js': 'text/javascript',
  '.mjs': 'text/javascript', '.json': 'application/json', '.webmanifest': 'application/manifest+json',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.webp': 'image/webp', '.gif': 'image/gif',
  '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.avif': 'image/avif', '.ico': 'image/x-icon',
  '.woff2': 'font/woff2', '.woff': 'font/woff', '.ttf': 'font/ttf', '.mp4': 'video/mp4',
  '.webm': 'video/webm', '.wav': 'audio/wav', '.mp3': 'audio/mpeg', '.ogg': 'audio/ogg'
}

export async function serve(root: string, path: string, res: ServerResponse) {
  check(path.startsWith('/') && !path.startsWith('//'))
  try { path = decodeURIComponent(path) } catch { check(false) }
  check(!/[\x00-\x1f\\]/.test(path) && !path.split('/').some(p => p.startsWith('.')))
  const html = path === '/' || !extname(path)
  const file = join(root, html ? 'index.html' : path)
  const type = types[extname(file)]
  check(type && existsSync(file) && realpathSync(file).startsWith(realpathSync(root) + sep) &&
    statSync(file).isFile(), 404, 'missing')
  res.setHeader('Content-Type', type)
  res.setHeader('Cache-Control', 'no-cache')
  await pipeline(createReadStream(file), res)
}
