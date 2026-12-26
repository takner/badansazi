// RELEASE_ROOT is the unmodified 3831f76 browser bundle.
import '../build/node_modules/fake-indexeddb/auto/index.mjs'
import {test} from 'node:test'
import assert from 'node:assert/strict'
import {pathToFileURL} from 'node:url'
import {resolve} from 'node:path'
import {fixture} from '../../server/test/helpers.mjs'
import {createCore,indexedDBPort} from '../build/dist/core.mjs'
import {now,zone,onboard,entry} from './training.mjs'

test('3831f76 open visit, offline sets and a round trip to the old phone',async t=>{
  const old=await import(pathToFileURL(resolve(process.env.RELEASE_ROOT,'web/core/build/dist/core.mjs')))
  const api=await fixture(t), cookie=await api.login()
  const options={transport:body=>api.sync(cookie,body),now,zone,autoSync:false}
  const name='weekly-upgrade'
  const port=await old.indexedDBPort(name)
  const previous=await old.createCore({...options,port})
  await onboard(previous)
  const start={type:'start',variant:'FULL',picks:null,confirmedSameDay:true}
  assert.equal((await previous.dispatch(start)).type,'Started')
  assert.equal((await previous.dispatch({type:'sync'})).type,'Ok')
  async function log(c){
    do {
      const cmd=entry(c)
      assert.equal((await c.dispatch(cmd)).type,'Saved')
      if(!cmd.at.isWarmup)return
      await c.dispatch({type:'skip'})
    }while(true)
  }
  await log(previous)
  const before=await port.load()
  assert.ok(before.outbox.length>0)
  const {active}=previous.getState()
  await previous.close()
  const next=await indexedDBPort(name)
  const c=await createCore({...options,port:next})
  t.after(()=>c.close())
  assert.deepEqual(await next.load(),before)
  for(const key of ['preview','records','position','timer','target'])
    assert.deepEqual(c.getState().active[key],active[key],key)
  assert.equal((await c.dispatch({type:'sync'})).type,'Ok')
  assert.equal((await next.load()).outbox.length,0)
  assert.equal((await c.dispatch({type:'finish'})).type,'Finished')
  assert.equal(c.getState().program.day,1)
  assert.equal((await c.dispatch(start)).type,'Started')
  await log(c)
  await c.dispatch({type:'skip'})
  await log(c)
  assert.equal(c.getState().active.currentSlot.exercise.id,'seated_dumbbell_lateral_raise')
  await c.dispatch({type:'skip'})
  await log(c)
  assert.equal((await c.dispatch({type:'sync'})).type,'Ok')
  assert.equal(c.getState().sync.pending,0)
  const peer=await old.createCore({...options,port:await old.indexedDBPort(name+'-peer')})
  t.after(()=>peer.close())
  assert.equal((await peer.dispatch({type:'sync'})).type,'Ok')
  assert.deepEqual(peer.getState().active.records,c.getState().active.records)
  assert.equal((await c.dispatch({type:'finish'})).type,'Finished')
  await c.dispatch({type:'sync'})
  await peer.dispatch({type:'sync'})
  assert.equal(peer.getState().active,null)
  assert.deepEqual(peer.getState().history.map(h=>h.records),c.getState().history.map(h=>h.records))
})
