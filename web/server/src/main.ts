import { dataDir } from './database.js'
import { createApp } from './server.js'

process.umask(0o077)
try {
  const { server } = createApp({ dir: dataDir, origin: process.env.ORIGIN ?? '' })
  server.listen(8080)
  process.once('SIGTERM', () => server.close())
} catch {
  console.error('Server initialization failed')
  process.exitCode = 1
}
