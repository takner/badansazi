import assert from 'node:assert/strict'
import {test} from 'node:test'
import {setTimeout as pause} from 'node:timers/promises'
import {fixture,batch,tx,set} from './helpers.mjs'

const record=id=>({...set(id),row:{...set(id).row,token:'تمرین'.repeat(60)}})

test('export streams a consistent large snapshot to a slow reader', async t=>{
  const {server,login,sync}=await fixture(t)
  const cookie=await login()
  let cursor=0
  for(const size of [13591,20000]) {
    while(cursor<size) {
      const rows=Array.from({length:Math.min(1000,size-cursor)},(_,i)=>record(cursor+i+1))
      const res=await sync(cookie,batch([tx(...rows)],cursor))
      assert.equal(res.status,200)
      cursor+=rows.length
    }
    const url='http://127.0.0.1:'+server.address().port+'/api/export'
    const result=await fetch(url,{headers:{cookie},signal:AbortSignal.timeout(12000)})
    assert.equal(result.status,200)
    assert.ok(result.headers.get('x-restore-revision').startsWith(size+':'))
    const buffers=[]
    let bytes=0
    try {
      for await(const part of result.body) {
        buffers.push(part)
        bytes+=part.length
        await pause(5)
      }
    } finally { t.diagnostic(process.version+' rows='+size+' read='+bytes) }
    const rows=JSON.parse(Buffer.concat(buffers)).rows
    assert.equal(rows.length,size)
    rows.forEach((row,i)=>assert.deepEqual(row,record(i+1)))
  }
})
