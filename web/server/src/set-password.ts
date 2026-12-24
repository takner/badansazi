import { stdin, stdout } from 'node:process'
import { createInterface } from 'node:readline/promises'
import { setPassword, validPassword } from './auth.js'
import { dataDir, openDatabase } from './database.js'

async function main() {
  if (!stdin.isTTY || !stdout.isTTY || process.argv.length !== 2) throw Error()
  // Readline controls raw mode. No output stream means no echo or history display.
  const reader = createInterface({ input: stdin, terminal: true, historySize: 0 })
  try {
    stdout.write('گذرواژهٔ جدید (حداقل ۱۲ نویسه)\n')
    const first = await reader.question('')
    stdout.write('تکرار گذرواژه\n')
    const second = await reader.question('')
    if (!validPassword(first) || first !== second) throw Error()
    const db = openDatabase(dataDir)
    try { await setPassword(db, first) } finally { db.close() }
    stdout.write('گذرواژه ذخیره شد.\n')
  } finally {
    reader.close()
  }
}
process.umask(0o077)
main().catch(() => {
  console.error('گذرواژه تغییر نکرد. ورودی و دسترسی به پایگاه داده را بررسی کنید.')
  process.exitCode = 1
})
