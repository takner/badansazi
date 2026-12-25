import assert from 'node:assert/strict'
import test from 'node:test'
import { ascii, fa, kg, grams, count, clock, secondsLeft } from '../src/input.ts'
test('mixed Arabic, Persian and Latin digits', () => {
  assert.equal(ascii(' ۳٤0 '), '340')
  assert.equal(count('۱٢'), 12)
  assert.equal(fa('1234567890'), '۱۲۳۴۵۶۷۸۹۰')
})
test('kg round trips to signed integer grams without float truncation', () => {
  for (const n of [0, 1, -1, 1005, 2500, 10525, -3500, 110000]) assert.equal(grams(kg(n)), n)
  assert.equal(grams('−۲٫٥'), -2500)
  assert.equal(grams('٠,٠٠٩'), 9)
  assert.equal(grams('.۵'), 500)
})
test('invalid entry stays invalid', () => {
  for (const raw of ['', '+', '-', '۵٫', '1e2', '۵٫۲٫۱', '0.0001', '۱۰-', '999999999999'])
    assert.equal(grams(raw), null)
  for (const raw of ['-1', '٫۵', '1.0', '', ' ', 'x', '2147483648']) assert.equal(count(raw), null)
  assert.equal(count('۰'), 0)
})
test('deadline rounds up and clamps on resume', () => {
  const end = '2026-01-01T12:00:00Z'
  assert.equal(clock(secondsLeft(end, Date.parse(end) - 60001)), '۰۱:۰۱')
  assert.equal(secondsLeft(end, Date.parse(end) + 5000), 0)
})
test('Android input punctuation and Arabic-Indic display', () => {
  assert.equal(fa('۲٤۵'), '۲۴۵')
  assert.equal(grams('١٢/۵'), 12500)
  assert.equal(grams('۴،۲۵'), 4250)
})

import { loadEntry } from '../../core/index.mjs'
test('shared entry mode rounds to storage grams, handles single dumbbells and suggests available loads', () => {
  const gear = {
    id: 'd',
    type: 'd',
    nameFa: 'د',
    available: true,
    minGrams: 5000,
    maxGrams: 30000,
    stepGrams: 2500,
    extraLoadsGrams: [8250],
    barWeightGrams: null,
  }
  const both = (grams: number) => loadEntry('PER_HAND', 2, 'BOTH_HANDS', grams, true, gear)
  assert.equal(both(15001).stored, 7501)
  assert.equal(both(16000).nearest, 16500)
  assert.equal(both(12500).nearest, 10000)
  assert.equal(both(15000).nearest, null)
  assert.equal(both(65000).high, true)
  assert.equal(loadEntry('PER_HAND', 1, 'BOTH_HANDS', 7500, false, gear).display, 7500)
  assert.equal(loadEntry('PER_HAND', 2, 'BOTH_HANDS', 7500, false, gear).display, 15000)
  assert.equal(loadEntry('TOTAL', 2, 'BOTH_HANDS', 7500, false, gear).display, 7500)
})

test('screening dates are calendar days even west of UTC, workout instants follow local time', async () => {
  const { date } = await import('../src/input.ts')
  const old = process.env.TZ
  try {
    process.env.TZ = 'America/Los_Angeles'
    assert.equal(date('2026-03-21'), date('2026-03-21T12:00:00Z'))
    assert.equal(date('2026-03-21T01:00:00Z'), date('2026-03-20'))
  } finally {
    if (old == null) delete process.env.TZ
    else process.env.TZ = old
  }
})

import { minutes } from '../src/input.ts'
test('elapsed workout time cannot become negative when the clock goes back', () => {
  const start = '2026-01-01T11:00:00Z',
    end = '2026-01-01T11:45:00Z'
  assert.equal(minutes(start, end), 45)
  assert.equal(minutes(end, start), 0)
})
