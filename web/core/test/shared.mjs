import { test } from 'node:test'
import init from '../build/node_modules/sql.js/dist/sql-asm-memory-growth.js'
import suite from '../build/compileSync/js/test/testDevelopmentExecutable/kotlin/Badansazi-web-core-test.js'

suite.cases(await init(), (name, run) => test(name, async () => {
  try { await run() } catch (e) { throw new Error(e.stack ?? String(e)) }
}))

import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
test('Android rows and suggestions agree with JS after each checkpoint', async () => {
  const expected = JSON.parse(readFileSync('../../core/data/build/parity/testDebugUnitTest/trace.json'))
  const actual = await suite.trace(await init())
  assert.equal(actual.length, expected.length)
  actual.forEach((line, i) => assert.equal(line, expected[i], 'trace row ' + i))
})
