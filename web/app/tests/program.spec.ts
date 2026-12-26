import { test, expect } from '@playwright/test'
import { join } from 'node:path'
import type { CoreState } from '../src/core/contract'
import s from '../src/generated/strings'

// Use the actual bundled engine for the snapshots. Only the account and HTTP peer are synthetic.
async function snapshots() {
  const core = (path:string) => import(new URL('../../core/'+path,import.meta.url).href)
  await core('build/node_modules/fake-indexeddb/auto/index.mjs')
  const { createCore, indexedDBPort } = await core('build/dist/core.mjs')
  const { onboard, entry, now, zone } = await core('test/training.mjs')
  let clock=Date.parse(now())
  const port=await indexedDBPort('program-'+crypto.randomUUID())
  const c=await createCore({port,zone,autoSync:false,now:()=>new Date(clock).toISOString(),
    transport:async()=>({status:200,data:{applied:[],changes:[],cursor:0,more:false}})})
  try {
    await onboard(c)
    const start={type:'start',variant:'FULL',picks:null,confirmedSameDay:true}
    const warm=async()=>{
      expect((await c.dispatch(start)).type).toBe('Started')
      while(c.getState().active.position.isWarmup){
        expect((await c.dispatch(entry(c))).type).toBe('Saved')
        await c.dispatch({type:'skip'})
      }
      for(const extra of c.getState().active.extras)
        if(extra.state==='OPEN')expect((await c.dispatch({type:'skipExtra',id:extra.id})).type).toBe('Ok')
    }
    await warm()
    expect((await c.dispatch({...entry(c),reps:12})).type).toBe('Saved')
    await c.dispatch({type:'finish'})
    clock+=3*86400000
    await c.dispatch({type:'programDay',day:1})
    const today:CoreState=structuredClone(c.getState())
    await warm()
    const active:CoreState=structuredClone(c.getState())
    return {today,active}
  } finally {await c.close()}
}

for(const height of [640,800])for(const theme of ['dark','light'] as const)
  test('weekly program, muscle index and last work at 130% '+height+' '+theme,async({page})=>{
    const {today,active}=await snapshots()
    await page.setViewportSize({width:360,height})
    await page.emulateMedia({colorScheme:theme})
    await page.goto('/?scene=home')
    await page.waitForFunction(()=>!!window.stage)
    await page.evaluate(st=>{
      window.stage!(st)
      document.documentElement.style.fontSize='130%'
    },today)
    const shot=async(name:string)=>{
      await page.evaluate(async()=>{await document.fonts.ready})
      expect(await page.evaluate(()=>getComputedStyle(document.body).direction)).toBe('rtl')
      expect(await page.evaluate(()=>document.body.scrollWidth)).toBeLessThanOrEqual(360)
      if(process.env.SHOTS)await page.screenshot({path:join(process.env.SHOTS,
        'weekly-'+height+'-'+theme+'-130-'+name+'.png')})
    }
    const first=page.locator('[data-place="11"]')
    await expect(first).toContainText('دفعهٔ قبل')
    await expect(first.locator('[aria-pressed=true]')).toHaveAttribute('data-exercise','incline_dumbbell_press')
    await expect(page.locator('[data-place]')).toHaveCount(6)
    await shot('today')
    await first.evaluate(e=>e.scrollIntoView({block:'start'}))
    await shot('choices')
    await page.getByRole('button',{name:'عضلات',exact:true}).tap()
    const muscle=page.locator('.weekly details').first()
    await muscle.locator('summary').tap()
    await expect(muscle).toContainText('بهترین ست')
    await muscle.evaluate(e=>e.scrollIntoView({block:'start'}))
    await shot('muscle')
    await page.goto('/?scene=home')
    await page.waitForFunction(()=>!!window.stage)
    await page.evaluate(st=>{
      document.documentElement.style.fontSize='130%'
      window.stage!(st)
    },active)
    await page.getByRole('button',{name:s.resume,exact:true}).tap()
    const last=page.locator('.entry .best-set')
    await expect(last).toContainText('۲۰ کیلو × ۱۲')
    await last.scrollIntoViewIfNeeded()
    await shot('best')
  })

// Check actual bytes offline separately from the catalog's release approval gate.
test('all weekly posters and animations decode from the offline cache',async({page,context})=>{
  const {today}=await snapshots()
  const files=Object.values(today.catalog).flatMap(({media})=>
    media.type==='Animated'?[media.path,media.posterPath]:[])
  expect(files).toHaveLength(2*Object.keys(today.catalog).length)
  await page.goto('/?scene=home')
  await page.evaluate(async()=>{await navigator.serviceWorker.ready})
  await context.setOffline(true)
  await page.reload()
  await expect(page.locator('.shell')).toBeVisible()
  const count=await page.evaluate(async paths=>{
    for(const path of paths){
      const img=new Image()
      img.src=path
      await img.decode().catch(()=>{throw Error('Cannot decode '+path)})
    }
    return paths.length
  },files)
  expect(count).toBe(files.length)
})
