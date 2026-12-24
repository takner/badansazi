// Fixed origin, no upstream. Change only the service worker bytes for the update test.
import { preview } from 'vite'
const server = await preview({
  build: { outDir: '.test-dist' },
  preview: { host: '127.0.0.1', port: 4173, strictPort: true },
})
let version = 0
server.middlewares.stack.unshift({
  route: '',
  handle: async (req, res, next) => {
    if (req.url === '/api/me') {
      res.setHeader('content-type', 'application/json')
      res.end('{}')
      return
    }
    if (req.url === '/version') {
      version++
      res.end()
      return
    }
    if (req.url === '/sw.js') {
      const { readFile } = await import('node:fs/promises')
      res.setHeader('Content-Type', 'application/javascript')
      res.end((await readFile('.test-dist/sw.js', 'utf8')) + '\n//' + version)
      return
    }
    next()
  },
})
