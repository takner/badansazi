import { test, expect } from '@playwright/test'
import { join } from 'node:path'
import type { CoreState } from '../src/core/contract'
import s from '../src/generated/strings'
import { w } from '../src/web'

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
    const noFree:CoreState=structuredClone(c.getState())
    expect((await c.dispatch({type:'setFreeDay',day:'MONDAY'})).type).toBe('Ok')
    const today:CoreState=structuredClone(c.getState())
    await warm()
    const active:CoreState=structuredClone(c.getState())
    await c.dispatch({type:'finish'})
    clock+=6*86400000
    await c.dispatch({type:'refresh'})
    const free:CoreState=structuredClone(c.getState())
    return {today,active,noFree,free}
  } finally {await c.close()}
}

for(const height of [640,800])for(const theme of ['dark','light'] as const)
  test('weekly program, muscle index and last work at 130% '+height+' '+theme,async({page})=>{
    const {today,active}=await snapshots()
    await page.setViewportSize({width:360,height})
    await page.emulateMedia({colorScheme:theme})
    // Keep the browser's Persian date aligned with the engine's synthetic Tuesday.
    await page.clock.setFixedTime(new Date('2026-03-24T09:00:00Z'))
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
    await expect(page.locator('.day-heading h1')).toHaveText('سه‌شنبه · بالاسینه و عرض شانه')
    await expect(page.locator('.program-days button')).toHaveCount(6)
    await expect(page.locator('.program-days button').last()).toContainText('یکشنبه')
    await shot('today')
    await page.locator('.program-days').evaluate(e=>e.scrollIntoView({block:'start'}))
    await shot('days')
    const triceps=page.locator('[data-place="15"]')
    await expect(triceps.locator('.pick')).toHaveCount(4)
    await expect(triceps.locator('[data-exercise="rope_triceps_pushdown"]')).toContainText('بخش دیگر همین عضله')
    await triceps.evaluate(e=>e.scrollIntoView({block:'start'}))
    await shot('triceps')
    await first.evaluate(e=>e.scrollIntoView({block:'start'}))
    await shot('choices')
    await page.getByRole('button',{name:'عضلات',exact:true}).tap()
    const muscle=page.locator('.weekly details').first()
    await expect(muscle.locator('summary')).toContainText('سه‌شنبه و جمعه')
    await muscle.locator('summary').tap()
    await expect(muscle).toContainText('بهترین ست')
    await page.evaluate(()=>new Promise(requestAnimationFrame))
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


test('free-day shortcut opens its setting, Monday is optional and still allows training',async({page})=>{
  const {noFree,free}=await snapshots()
  await page.goto('/?scene=home')
  await page.waitForFunction(()=>!!window.stage)
  await page.evaluate(st=>window.stage!(st),noFree)
  await page.getByRole('button',{name:/روز استراحت را انتخاب کن/}).tap()
  await expect(page.getByRole('heading',{name:'روز استراحت هفتگی'})).toBeInViewport()
  await expect(page.getByRole('button',{name:'دوشنبه',exact:true})).toBeInViewport()
  await page.getByRole('button',{name:s.preview_back}).tap()
  await page.evaluate(st=>window.stage!(st),free)
  await expect(page.locator('.day-heading h1')).toHaveText('امروز روز استراحت توست')
  await expect(page.locator('.day-heading')).toContainText('سه‌شنبه · بالاسینه و عرض شانه')
  await expect(page.locator('.program-days button').first()).toHaveAttribute('aria-pressed','true')
  await expect(page.locator('.start')).toBeEnabled()
})

async function strengthEntry(id:string) {
  const core = (path:string) => import(new URL('../../core/'+path,import.meta.url).href)
  await core('build/node_modules/fake-indexeddb/auto/index.mjs')
  const { createCore, indexedDBPort } = await core('build/dist/core.mjs')
  const { onboard, entry, now, zone } = await core('test/training.mjs')
  const c=await createCore({port:await indexedDBPort(crypto.randomUUID()),zone,autoSync:false,now,
    transport:async()=>({status:200,data:{applied:[],changes:[],cursor:0,more:false}})})
  try {
    await onboard(c)
    const muscle=c.getState().catalog[id].exercise.muscle
    for(const key of [21,22,23,24,25,26])
      await c.dispatch({type:'programDay',day:2,key,exerciseId:null})
    await c.dispatch({type:'programDay',day:2,additions:[{muscle,exerciseIds:[id]}]})
    expect((await c.dispatch({type:'start',variant:'FULL',picks:null,confirmedSameDay:true})).type).toBe('Started')
    const warmup:CoreState=structuredClone(c.getState())
    while(c.getState().active.position.isWarmup){
      expect((await c.dispatch({...entry(c),loadGrams:c.getState().active.target.loadGrams??5000})).type).toBe('Saved')
      await c.dispatch({type:'skip'})
    }
    for(const extra of c.getState().active.extras)
      if(extra.state==='OPEN')await c.dispatch({type:'skipExtra',id:extra.id})
    return {warmup,work:structuredClone(c.getState()) as CoreState}
  } finally {await c.close()}
}

test('the bench stand accepts repetitions without a weight field',async({page})=>{
  const {work}=await strengthEntry('high_bench_stand')
  await page.goto('/?scene=home')
  await page.waitForFunction(()=>!!window.stage)
  await page.evaluate(st=>window.stage!(st),work)
  await page.getByRole('button',{name:s.resume,exact:true}).tap()
  await expect(page.locator('.entry .fixed')).toContainText('بدون وزنه')
  await expect(page.getByRole('textbox',{name:s.session_weight_header})).toHaveCount(0)
  await expect(page.locator('.first-load')).toHaveCount(0)
  await page.getByRole('button',{name:s.rating_ok,exact:true}).tap()
  expect(await page.evaluate(()=>window.commands.at(-1))).toMatchObject({type:'logSet',loadGrams:0})
})

test('a new weighted lift asks for a light weight and cannot log a blank field',async({page})=>{
  const {work}=await strengthEntry('seated_dumbbell_lateral_raise')
  await page.goto('/?scene=home')
  await page.waitForFunction(()=>!!window.stage)
  await page.evaluate(st=>window.stage!(st),work)
  await page.getByRole('button',{name:s.resume,exact:true}).tap()
  await expect(page.locator('.first-load')).toContainText('بار اول')
  await expect(page.locator('.first-load')).toContainText('وزنهٔ سبک')
  const load=page.getByRole('textbox',{name:s.session_weight_header})
  const save=page.getByRole('button',{name:s.rating_ok,exact:true})
  await expect(load).toHaveValue('')
  await expect(save).toBeDisabled()
  await load.fill('۵')
  await expect(save).toBeEnabled()
})

for (const [theme,day,place] of [['light',3,31],['dark',6,63]] as const)
  test('offline switch restores the glute place at 130% '+theme,async({page,context})=>{
    const core = (path:string) => import(new URL('../../core/'+path,import.meta.url).href)
    await core('build/node_modules/fake-indexeddb/auto/index.mjs')
    const {createCore,indexedDBPort}=await core('build/dist/core.mjs')
    const {onboard,now,zone}=await core('test/training.mjs')
    const c=await createCore({port:await indexedDBPort(crypto.randomUUID()),zone,autoSync:false,now,
      transport:async()=>({status:200,data:{applied:[],changes:[],cursor:0,more:false}})})
    try {
      await onboard(c)
      await c.dispatch({type:'programDay',day})
      const enable={type:'setMuscleLevel',muscle:'GLUTES',level:2}
      await c.dispatch({...enable,level:0})
      const off:CoreState=structuredClone(c.getState())
      const name=off.program!.cards.find(card=>card.key===place)!.en
      await page.emulateMedia({colorScheme:theme})
      await page.goto('/?scene=home')
      await page.waitForFunction(()=>!!window.stage)
      await page.evaluate(async state=>{
        await navigator.serviceWorker.ready
        document.documentElement.style.fontSize='130%'
        window.stage!(state)
      },off)
      await context.setOffline(true)
      const card=page.locator('[data-place="'+place+'"]')
      const activate=page.getByRole('button',{name:'روشنش کن',exact:true})
      await expect(card).toContainText('این عضله خاموش است.')
      await page.getByRole('button',{name:'عضلات',exact:true}).tap()
      const group=page.locator('.weekly details').filter({hasText:name})
      await group.locator('summary').tap()
      await expect(group.getByText('این عضله خاموش است.')).toBeVisible()
      await expect(activate).toHaveCount(0)
      await page.getByRole('button',{name:'امروز',exact:true}).tap()
      await card.evaluate(e=>e.scrollIntoView({block:'center'}))
      await expect(activate).toBeVisible()
      expect(await page.evaluate(()=>window.commands)).toEqual([])
      if(process.env.SHOTS)await page.screenshot({path:join(process.env.SHOTS,'off-'+theme+'.png')})
      await c.dispatch(enable)
      await page.evaluate(state=>{window.scripted=[state]},structuredClone(c.getState()))
      await activate.tap()
      expect(await page.evaluate(()=>window.commands)).toEqual([enable])
      await expect(card.locator('.pick[aria-pressed=true]')).toHaveCount(1)
      await expect(activate).toHaveCount(0)
    } finally {await c.close()}
  })

async function weeklyOff(page:import('@playwright/test').Page,muscle:string) {
  const core=(path:string)=>import(new URL('../../core/'+path,import.meta.url).href)
  await core('build/node_modules/fake-indexeddb/auto/index.mjs')
  const {createCore,indexedDBPort}=await core('build/dist/core.mjs')
  const {onboard,zone,now}=await core('test/training.mjs')
  const port=await indexedDBPort(crypto.randomUUID())
  const c=await createCore({port,zone,now,autoSync:false,
    transport:async()=>({status:200,data:{applied:[],changes:[],cursor:0,more:false}})})
  try {
    await onboard(c)
    if(muscle==='HAMSTRINGS'){
      const items=(c.getState() as CoreState).equipment.map(e=>
        ['cable','lying_leg_curl_machine','back_extension_bench'].includes(e.type)?{...e,available:false}:e)
      expect((await c.dispatch({type:'save',step:{type:'Gym',items,dumbbellMode:'PER_HAND'}})).type).toBe('Ok')
    }
    expect((await c.dispatch({type:'setMuscleLevel',muscle,level:0})).type).toBe('Ok')
    await page.addInitScript(seed=>{window.weeklySeed=seed},await port.load())
  } finally {await c.close()}
  await page.goto('/')
  await page.locator('.program-days button').nth(2).click()
  await page.evaluate(async()=>{await navigator.serviceWorker.ready})
  await page.context().setOffline(true)
}

test('a full offline day keeps all five additions when glutes return',async({page})=>{
  await weeklyOff(page,'GLUTES')
  for(const [m,id] of [['UPPER_CHEST','incline_dumbbell_press'],['SIDE_DELT','machine_lateral_raise'],
    ['LATS','lat_pulldown'],['BICEPS','dumbbell_curl'],['TRICEPS','rope_triceps_pushdown']]){
    await page.locator('.add').click()
    await page.locator('[data-add-muscle='+m+']').click()
    await page.locator('[data-add='+id+']').click()
    await expect(page.locator('dialog[open]')).toHaveCount(0)
  }
  const extra=page.locator('.weekly>section.row')
  await expect(extra).toHaveCount(5)
  const card=page.locator('[data-place="31"]')
  await card.getByText('روشنش کن').click()
  await expect(card.locator('.pick').first()).toBeVisible()
  await expect(extra).toHaveCount(5)
  await expect(card.locator('[aria-pressed=true]')).toHaveCount(0)
  await page.reload()
  await expect(extra).toHaveCount(5)
  await expect(card).toContainText('برنامهٔ این روز پر است. برای انتخاب حرکت، یک یا چند حرکت اضافه را بردار.')
  const choice=card.locator('.pick').first()
  await choice.click()
  await expect(card).toContainText('تعداد حرکت‌های امروز به سقف رسیده است.')
  await expect(extra).toHaveCount(5)
  await extra.last().getByRole('button').click()
  await choice.click()
  await expect(choice).toHaveAttribute('aria-pressed','true')
  await expect(extra).toHaveCount(4)
})

test('one hamstring station explains the duplicate in the plan and index',async({page})=>{
  await weeklyOff(page,'HAMSTRINGS')
  const card=page.locator('[data-place="33"]')
  await card.getByText('روشنش کن').click()
  await expect(page.locator('[data-place="32"] [data-exercise=seated_leg_curl]')).toHaveAttribute('aria-pressed','true')
  await expect(card).toContainText('حرکت مجازی این بخش را همین امروز در بخش دیگری داری.')
  await page.locator('.program-days button').first().click()
  await page.getByRole('button',{name:'عضلات',exact:true}).click()
  const group=page.locator('.weekly details').filter({hasText:'Hamstrings · knee flexion'})
  await group.locator('summary').click()
  await expect(group).toContainText('حرکت مجازی این بخش را در همان روز در بخش دیگری داری.')
})

for(const mode of ['logout','offline','local','erase','expired'] as const)
  test(mode==='offline'?'offline logout keeps the session, preferences and weekly draft':'weekly draft ends on '+mode,async({page,context})=>{
    if(mode==='offline')await page.addInitScript(()=>localStorage.setItem('prefs',JSON.stringify({notifications:'ON'})))
    await weeklyOff(page,'GLUTES')
    await page.locator('.add').click()
    await page.locator('[data-add-muscle=LATS]').click()
    await page.locator('[data-add=lat_pulldown]').click()
    const drafts=()=>page.evaluate(()=>Object.keys(sessionStorage).filter(k=>k.startsWith('weekly-draft:')))
    await expect(page.locator('.weekly>section.row')).toHaveCount(1)
    expect(await drafts()).toHaveLength(1)
    if(mode==='expired'){
      await page.route('**/api/me',r=>r.fulfill({status:401}))
      await context.setOffline(false)
      await page.reload()
      await expect(page.getByText(w.expired,{exact:false})).toBeVisible()
      await expect(page.locator('.weekly>section.row')).toHaveCount(0)
    }else{
      if(mode!=='offline' && mode!=='local'){
        await page.route('**/api/logout',r=>r.fulfill({json:{}}))
        await page.route('**/api/erase',r=>r.fulfill({json:{}}))
        await context.setOffline(false)
      }
      await page.getByRole('button',{name:s.home_nav_settings,exact:true}).click()
      const name=mode==='erase'?w.erase:mode==='local'?w.eraseLocal:w.logout
      await page.getByRole('button',{name,exact:true}).click()
      const dialog=page.getByRole('dialog')
      if(mode==='erase')await dialog.getByLabel(w.password).fill('fixture')
      const account=()=>page.evaluate(()=>[localStorage.owner,localStorage.prefs,JSON.stringify(sessionStorage)])
      const before=mode==='offline'?await account():null
      await dialog.getByRole('button',{name,exact:true}).click()
      if(mode==='offline'){
        await expect(dialog.getByRole('alert').filter({hasText:w.offline})).toHaveText(w.offline)
        expect(await account()).toEqual(before)
        await page.reload()
        await expect(page.locator('.weekly>section.row')).toHaveCount(1)
        return
      }
      await expect(page.getByRole('button',{name:w.login,exact:true})).toBeVisible()
      await expect(page.locator('input[type=password]')).toBeVisible()
    }
    expect(await drafts()).toEqual([])
  })

test('full day with no additions does not suggest removing one',async({page})=>{
  const {today}=await snapshots()
  const program=today.program!
  const card=program.cards.find(c=>Math.floor(c.key/10)===program.day)!
  expect(program.additions).toHaveLength(0)
  card.selected=null
  card.emptyReason='DAY_FULL'
  await page.goto('/?scene=home')
  await page.waitForFunction(()=>!!window.stage)
  await page.evaluate(st=>window.stage!(st),today)
  await expect(page.locator('[data-place="'+card.key+'"] aside').filter({hasText:'برنامهٔ این روز'}))
    .toHaveText('برنامهٔ این روز پر است.')
})
