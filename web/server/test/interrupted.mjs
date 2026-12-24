import { writeSync } from 'node:fs'
import { createApp } from '../dist/server.js'
import { origin } from './helpers.mjs'

const { server, db } = createApp({ dir: process.env.DATA_DIR, origin })
db.function('pause_write', () => {
  writeSync(1, 'writing\n')
  Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0)
})
db.exec(`CREATE TEMP TRIGGER pause AFTER INSERT ON changes WHEN NEW.key='3'
  BEGIN SELECT pause_write(); END`)
server.listen(0, '127.0.0.1', () => console.log(server.address().port))
