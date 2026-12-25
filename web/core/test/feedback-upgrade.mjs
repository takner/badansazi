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

test('an older phone reads visit preferences intact until it replaces the training style', async t => {
  const old = await import(pathToFileURL(resolve(process.env.RELEASE_ROOT, 'web/core/build/dist/core.mjs')))
  const api = await fixture(t)
  const cookie = await api.login()
  const options = {transport:body=>api.sync(cookie,body),now,zone,autoSync:false}
  const sync = async c => assert.equal((await c.dispatch({type:'sync'})).type,'Ok')
  const port = await indexedDBPort('new-phone')
  const current = await createCore({...options,port,deviceNumber:11})
  t.after(()=>current.close())
  await onboard(current)
  await sync(current)
  const open = async () => {
    const port = await old.indexedDBPort('old-phone')
    const c = await old.createCore({...options,port,deviceNumber:12})
    return {c,port}
  }
  const first = await open()
  await sync(first.c)
  const picks = [{muscle:'SIDE_DELT',exerciseIds:['machine_lateral_raise']}]
  assert.equal((await current.dispatch({type:'start',variant:'FULL',picks,confirmedSameDay:true})).type,'Started')
  const exerciseId = 'dumbbell_lateral_raise'
  const at = () => current.getState().active.position
  assert.equal((await current.dispatch({type:'swap',at:at(),exerciseId})).type,'Saved')
  assert.equal((await current.dispatch({type:'preferSwap',at:at(),exerciseId})).type,'Ok')
  while (at().isWarmup) {
    assert.equal((await current.dispatch(entry(current))).type,'Saved')
    await current.dispatch({type:'skip'})
  }
  assert.equal((await current.dispatch(entry(current))).type,'Saved')
  assert.equal((await current.dispatch({type:'finish'})).type,'Finished')
  assert.equal((await current.dispatch({type:'setFreeDay',day:'MONDAY'})).type,'Ok')
  await sync(current)

  // Compare every persisted row independently of device-local ordering and cursors.
  const rows = async p => Object.fromEntries((await p.load()).rows.map(({table,key,row})=>
    [table+':'+key,table==='ProfileRow' ? {...row,trainingStyle:JSON.parse(row.trainingStyle)} : row]))
  const expected = await rows(port)
  const style = Object.entries(expected).find(([key])=>key.startsWith('ProfileRow:'))[1].trainingStyle
  assert.deepEqual(style.visitPreferences,{freeDay:'MONDAY',preferredLifts:{SIDE_DELT:exerciseId}})
  await sync(first.c)
  assert.deepEqual(await rows(first.port),expected)
  await first.c.close()

  const reopened = await open()
  t.after(()=>reopened.c.close())
  assert.equal(reopened.c.getState().history.length,1)
  assert.equal(reopened.c.getState().onboarding.style.bodyweight,true)
  await sync(reopened.c)
  assert.deepEqual(await rows(reopened.port),expected)
  const step = {type:'TrainingStyle',bodyweight:false,clusters:false}
  assert.equal((await reopened.c.dispatch({type:'save',step})).type,'Ok')
  await sync(reopened.c)
  await sync(current)
  style.bodyweight = false
  delete style.visitPreferences
  assert.deepEqual(await rows(reopened.port),expected)
  assert.deepEqual(await rows(port),expected)
  assert.equal(current.getState().onboarding.style.bodyweight,false)
  assert.equal(current.getState().freeDay,null)
  assert.deepEqual(current.getState().preferredLifts,{})
})

test('a raw return limit opens on the prior phone and its rounded limits survive upgrade', async t => {
  const old = await import(pathToFileURL(resolve(process.env.RELEASE_ROOT, 'web/core/build/dist/core.mjs')))
  const api = await fixture(t)
  const cookie = await api.login()
  let ms = Date.parse(now())
  const options = {transport:body=>api.sync(cookie,body),now:()=>new Date(ms).toISOString(),zone,autoSync:false}
  let c
  t.after(async()=>{await c?.close()})
  const active = () => c.getState().active
  const open = async (library,name) => {
    await c?.close()
    c = await library.createCore({...options,port:await library.indexedDBPort(name)})
  }
  const run = async (cmd,expected) => assert.equal((await c.dispatch(cmd)).type,expected,cmd.type)
  const id = 'lat_pulldown'
  const start = async () => {
    await run({type:'start',variant:'FULL',picks:[{muscle:'LATS',exerciseIds:[id]}],confirmedSameDay:true},'Started')
    while (active().position.isWarmup) {
      await run({...entry(c),loadGrams:4000},'Saved')
      await run({type:'skip'},'Ok')
    }
  }
  const current = {createCore,indexedDBPort}
  for (const [first,plates] of [[current,1],[current,2],[old,1],[old,2]]) {
    const name = 'limit-'+(first===old?'old':'new')+plates
    await open(first,name)
    await onboard(c)
    const station = c.getState().equipment.find(g=>g.type==='lat_pulldown_station')
    await run({type:'updateEquipment',item:{...station,stepGrams:4000}},'Ok')
    await start()
    while (active().position) {
      await run({...entry(c),loadGrams:plates*4000},'Saved')
      await run({type:'skip'},'Ok')
    }
    await run({type:'finish'},'Finished')
    ms += 60*86400000
    await start()
    const raw = plates*2800, rounded = plates===1 ? 0 : 4000
    assert.equal(active().preview.loadCeilings[id],first===old ? rounded : raw)
    await run({...entry(c),loadGrams:plates*4000},'Saved')
    await open(first===old ? current : old,name)
    assert.equal(active().records.at(-1).loadGrams,plates*4000)
    assert.equal(active().target.loadGrams,first===old ? rounded||null : rounded)
    assert.ok(active().preview.loadCeilings[id]<=raw)
    if (first===old) {
      await run({type:'updateEquipment',item:{...station,stepGrams:100}},'Ok')
      assert.equal(active().preview.loadCeilings[id],rounded)
      assert.equal(active().target.loadGrams,rounded||null)
    }
  }
})

test('a prior phone opens a pending signed return without losing the blank on upgrade', async t => {
  const old = await import(pathToFileURL(resolve(process.env.RELEASE_ROOT, 'web/core/build/dist/core.mjs')))
  const api = await fixture(t)
  const cookie = await api.login()
  let time = Date.parse(now())
  const options = {transport:body=>api.sync(cookie,body),now:()=>new Date(time).toISOString(),zone,autoSync:false}
  let c
  const open = async library => {
    await c?.close()
    c = await library.createCore({...options,port:await library.indexedDBPort('pending-return')})
  }
  t.after(async()=>{await c?.close()})
  const active = () => c.getState().active
  const current = {createCore,indexedDBPort}
  await open(current)
  await onboard(c)
  const picks = [{muscle:'LATS',exerciseIds:['pull_up']}]
  const start = async () => {
    assert.equal((await c.dispatch({type:'start',variant:'FULL',picks,confirmedSameDay:true})).type,'Started')
    while (active().position.isWarmup) {
      assert.equal((await c.dispatch({...entry(c),loadGrams:0})).type,'Saved')
      await c.dispatch({type:'skip'})
    }
  }
  await start()
  assert.equal((await c.dispatch({...entry(c),loadGrams:-5000})).type,'Saved')
  assert.equal((await c.dispatch({type:'finish'})).type,'Finished')
  time += 60*86400000
  await start()
  assert.equal(active().target.loadGrams,null)
  const {id,records,preview} = active()
  assert.ok(preview.loadCeilings)
  await open(old)
  assert.equal(active().id,id)
  assert.deepEqual(active().records,records)
  assert.deepEqual(active().preview.loadCeilings,preview.loadCeilings)
  assert.equal((await c.dispatch({type:'sync'})).type,'Ok')
  await open(current)
  assert.equal(active().target.loadGrams,null)
  assert.deepEqual(active().preview.loadCeilings,preview.loadCeilings)
})
