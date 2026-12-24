import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { once } from 'node:events'

// util-linux script allocates a PTY, including for docker exec -it in CI.
// Supply only synthetic input, after the prompt and raw-mode transition.
export async function hidden(command, password, env = process.env) {
  const proc = spawn('script', ['-qefc', command, '/dev/null'], { env, timeout: 15000 })
  let output = ''
  let count = 0
  proc.stdout.setEncoding('utf8')
  proc.stdout.on('data', data => {
    output += data
    if ((count === 0 && output.includes('گذرواژهٔ جدید')) ||
        (count === 1 && output.includes('تکرار گذرواژه'))) {
      count++
      proc.stdin.write(password + '\r')
    }
  })
  const [status] = await once(proc, 'exit')
  assert.equal(status, 0)
  assert.equal(count, 2)
  assert.equal(output.includes(password), false)
}
