// Run once for each built schema-7 checkout with RELEASE_ROOT pointing to it.
import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { pathToFileURL } from 'node:url'
import { resolve } from 'node:path'
import { fixture } from '../../server/test/helpers.mjs'
import { createCore, indexedDBPort } from '../build/dist/core.mjs'
import { now, zone, onboard, entry } from './training.mjs'

test('schema 7 upgrade preserves the open visit, timer, offline work and settings', async t => {
  const release = path => import(pathToFileURL(resolve(process.env.RELEASE_ROOT, 'web', path)))
  const old = await release('core/build/dist/core.mjs')
  let api = await (await release('server/test/helpers.mjs')).fixture(t)
  const cookie = await api.login()
  const options = {transport:body=>api.sync(cookie,body),now,zone,autoSync:false}
  const name = 'gym-upgrade'
  const port = await old.indexedDBPort(name)
  const tab = await old.createCore({...options,port})
  await onboard(tab)
  for (let i=0; i<2; i++) {
    assert.equal((await tab.dispatch({type:'start',variant:'FULL',picks:null,confirmedSameDay:true})).type,'Started')
    while (tab.getState().active.position.isWarmup) {
      assert.equal((await tab.dispatch(entry(tab))).type,'Saved')
      await tab.dispatch({type:'skip'})
    }
    assert.equal((await tab.dispatch({type:'sync'})).type,'Ok')
    assert.equal((await tab.dispatch(entry(tab))).type,'Saved')
    if (!i) await tab.dispatch({type:'finish'})
  }
  const before = await port.load()
  const {active,history,equipment,timer} = tab.getState()
  assert.ok(before.outbox.length)
  await tab.close()
  await api.close()
  api = await fixture(t,false,{dir:api.dir})
  const next = await indexedDBPort(name)
  const c = await createCore({...options,port:next})
  t.after(()=>c.close())
  assert.deepEqual(await next.load(),before)
  assert.deepEqual(c.getState().timer,timer)
  assert.deepEqual(c.getState().active.records,active.records)
  assert.deepEqual(c.getState().active.preview.slots,active.preview.slots)
  assert.deepEqual(c.getState().history,history)
  assert.deepEqual(c.getState().equipment,equipment)
  assert.equal(c.getState().freeDay,null)
  assert.deepEqual(c.getState().preferredLifts,{})
  assert.equal((await c.dispatch({type:'sync'})).type,'Ok')
  assert.equal((await next.load()).outbox.length,0)
  assert.equal((await c.dispatch({type:'finish'})).type,'Finished')
  assert.equal(c.getState().history.length,2)
})
