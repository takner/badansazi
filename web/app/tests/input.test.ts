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
