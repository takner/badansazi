import { dataDir, openDatabase } from './database.js'
import { restore } from './backup.js'

process.umask(0o077)
try {
  const db = openDatabase(dataDir)
  try { restore(db, dataDir, process.argv[2] ?? '') } finally { db.close() }
  console.log('بازیابی انجام شد.')
} catch {
  console.error('بازیابی انجام نشد.')
  process.exitCode = 1
}
