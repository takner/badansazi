// Run with RELEASE_ROOT pointing to the built m15 checkout.
import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { pathToFileURL } from 'node:url'
import { resolve } from 'node:path'
import { fixture } from '../../server/test/helpers.mjs'
import { createCore, indexedDBPort } from '../build/dist/core.mjs'
import { now, zone, onboard } from './training.mjs'

test('an automatic visit keeps both machine shoulders until the next visit', async t => {
  const old = await import(pathToFileURL(resolve(process.env.RELEASE_ROOT,'web/core/build/dist/core.mjs')))
  const api = await fixture(t)
  const cookie = await api.login()
  const options = {transport:body=>api.sync(cookie,body),now,zone,autoSync:false}
  const name = 'shoulder-upgrade'
  const port = await old.indexedDBPort(name)
  const previous = await old.createCore({...options,port})
  await onboard(previous)
  const start = {type:'start',variant:'FULL',picks:null,confirmedSameDay:true}
  assert.equal((await previous.dispatch(start)).type,'Started')
  const {active} = previous.getState()
  const firstThree = visit => visit.preview.slots.slice(0,3).map(s=>s.exercise.id)
  assert.deepEqual(firstThree(active),['incline_dumbbell_press','machine_shoulder_press','machine_lateral_raise'])
  const before = await port.load()
  await previous.close()
  const next = await indexedDBPort(name)
  const c = await createCore({...options,port:next})
  t.after(()=>c.close())
  assert.deepEqual(await next.load(),before)
  assert.deepEqual(c.getState().active.preview,active.preview)
  assert.deepEqual(c.getState().active.position,active.position)
  assert.deepEqual(c.getState().preferredLifts,{})
  assert.equal((await c.dispatch({type:'finish'})).type,'Finished')
  assert.equal((await c.dispatch(start)).type,'Started')
  assert.deepEqual(firstThree(c.getState().active),
    ['incline_dumbbell_press','seated_dumbbell_shoulder_press','dumbbell_lateral_raise'])
})
