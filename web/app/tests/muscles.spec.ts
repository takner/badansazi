import { test, expect, type Page } from '@playwright/test'
import s from '../src/generated/strings'

async function home(page: Page) {
  await page.goto('/?scene=home')
  await expect(page.locator('.start')).toContainText('۷ عضله · ۲۱ ست')
}

test('pick two, remove a group, add another and send the current selection at start', async ({ page }) => {
  await home(page)
  const first = page.locator('.group').first()
  await first.locator('.pick').nth(1).tap()
  await expect(first.locator('[aria-pressed=true]')).toHaveCount(2)
  await expect(page.locator('.start')).toContainText('۷ عضله · ۲۴ ست')
  await first.locator('.pick').first().tap()
  await first.locator('.row button').tap()
  await page.getByText('از تمرین امروز بردار').tap()
  await expect(page.locator('.start')).toContainText('۶ عضله · ۱۸ ست')
  await expect(page.locator('[data-muscle=FRONT_DELT]')).toHaveAttribute('data-tone', '0')
  await page.getByText('عضلهٔ دیگر').tap()
  await page.getByRole('dialog').getByText('عضلات دور زانو').tap()
  await expect(page.getByRole('dialog')).toContainText('دیروز تمرینش دادی')
  await page.getByText('به تمرین امروز اضافه کن').tap()
  await expect(page.locator('.start')).toContainText('۷ عضله · ۲۱ ست')
  const picks = await page.evaluate(() =>
    window.snapshot!().day!.muscles.map((m) => ({
      muscle: m.muscle,
      exerciseIds: m.picked,
    })),
  )
  await page.locator('.start').tap()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  expect(await page.evaluate(() => window.commands.at(-1))).toMatchObject({
    type: 'start',
    variant: 'FULL',
    picks,
    confirmedSameDay: false,
  })
})

test('short day, dismissed tip and honest empty or blocked states', async ({ page }) => {
  await home(page)
  await page.getByRole('button', { name: 'بستن راهنما' }).tap()
  await page.getByRole('switch', { name: 'تمرین کوتاه' }).tap()
  await expect(page.locator('.start')).toContainText('۳ عضله · ۹ ست')
  await page.reload()
  await expect(page.locator('.start')).toContainText('۳ عضله · ۹ ست')
  await expect(page.locator('.tip')).toHaveCount(0)
  await page.evaluate(() => {
    const state = window.snapshot!()
    state.muscles[0].blocked = { careful:null, code: 'NO_ALLOWED_SUBSTITUTE', args: [] }
    state.muscles[0].exerciseIds = []
    state.day!.muscles = [{ ...state.day!.muscles[0], suggestions: [], picked: [] }]
    state.day!.preview.slots = []
    window.stage!(state)
  })
  await expect(page.locator('.group')).toContainText(s.reason_no_allowed_substitute)
  await expect(page.getByText(s.warmup_preview_title)).toHaveCount(0)
  await expect(page.locator('.pick')).toHaveCount(0)
  await expect(page.locator('.start')).toBeDisabled()
})

test('chart, list, browser back, recency and default priorities', async ({ page }) => {
  await home(page)
  await page.getByRole('navigation').getByText('عضلات').tap()
  const list = page.locator('.muscle-list button')
  await expect(list).toHaveCount(21)
  await expect(page.locator('path[data-muscle]')).toHaveCount(21)
  await page.locator('[data-muscle=FRONT_DELT]').dispatchEvent('click')
  const sheet = page.getByRole('dialog', { name: 'سرشانهٔ جلو' })
  await expect(sheet).toContainText('۳ از ۱۰ ست')
  await sheet.getByRole('button', { name: 'اولویت ۴' }).tap()
  await expect(sheet.getByRole('button', { name: 'اولویت ۴' })).toHaveAttribute('aria-pressed', 'true')
  await page.goBack()
  await expect(sheet).toHaveCount(0)
  await expect(list.first()).toContainText('۴')
  await page.getByText('چند روز پیش').tap()
  await expect(page.locator('[data-muscle=FRONT_DELT]')).toHaveAttribute('data-tone', '2')
  await list.first().tap()
  const box = (await sheet.locator('header').boundingBox())!
  await page.mouse.move(160, box.y + 10)
  await page.mouse.down()
  await page.mouse.move(160, box.y + 80)
  expect((await sheet.boundingBox())!.y).toBeGreaterThan(box.y + 50)
  await page.mouse.move(160, box.y + 150)
  await page.mouse.up()
  await expect(sheet).toHaveCount(0)
  await page.getByText('برگشت به پیش‌فرض').tap()
  await page.getByRole('dialog').getByText('برگشت به پیش‌فرض').tap()
  await page.getByRole('button', { name: 'اولویت', exact: true }).tap()
  await expect(list.first().locator('.level')).toHaveText('۱')
  await page.goBack()
  await expect(page.locator('.start')).toBeVisible()
})

test('lists use posters, long press opens the loop, reduced motion restores its poster', async ({ page }) => {
  await home(page)
  const requested = page.waitForRequest('**/media/machine_shoulder_press.poster.webp')
  await page.evaluate(() => {
    const state = window.snapshot!()
    const id = state.day!.muscles[0].picked[0]
    state.catalog[id].media = {
      type: 'Animated',
      path: 'media/machine_shoulder_press.webp',
      posterPath: 'media/machine_shoulder_press.poster.webp',
      sourceNote: '',
      releaseReady: false,
    }
    window.stage!(state)
  })
  await requested
  const pick = page.locator('.pick').first()
  await expect(pick.locator('img[src$="press.webp"]')).toHaveCount(0)
  const box = (await pick.boundingBox())!
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2)
  await page.mouse.down()
  await expect(page.locator('.media img')).toHaveAttribute('src', '/media/machine_shoulder_press.webp')
  await page.mouse.up()
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await expect(page.locator('.media img[src$="press.webp"]')).toHaveCount(0)
  await page.goBack()
  await expect(pick).toHaveAttribute('aria-pressed', 'true')
  await page.locator('.info').first().tap()
  await expect(page.locator('.media')).toBeVisible()
})

test('priority buttons and chart use the same descending saffron steps in dark mode', async ({ page }) => {
  await page.emulateMedia({colorScheme:'dark'})
  await home(page)
  await page.locator('nav').getByText('عضلات').tap()
  await page.locator('.muscle-list button').first().tap()
  const colours=await page.locator('.priorities button').evaluateAll(buttons=>
    buttons.map(b=>getComputedStyle(b).backgroundColor))
  expect(colours.slice(0,3)).toEqual(['rgb(255, 188, 33)','rgb(206, 135, 31)','rgb(133, 93, 57)'])
  for(const level of [1,2,3,4]){
    const tone='[data-tone="'+level+'"]'
    await page.locator('.priorities button'+tone).tap()
    await expect(page.locator('.figure path[data-muscle="FRONT_DELT"]')).toHaveCSS('fill',colours[level-1])
    await expect(page.locator('.level'+tone).first()).toHaveCSS('background-color', colours[level-1])
  }
})

test('flexible day shows training days, focus, muscle parts and the off switch', async ({page})=>{
  await home(page)
  await page.evaluate(()=>{
    const state=window.snapshot!()
    Object.assign(state.day!,{daysInRow:3,advice:'SMALLER_DAY',focus:'KNEE_AND_BACK',trainedDays:[new Intl.DateTimeFormat('sv-SE').format(new Date())]})
    state.day!.preview.slots = state.day!.preview.slots.slice(0,2).map((slot,i)=>({
      ...slot,exercise:{...slot.exercise,muscle:i?'LOWER_BACK':'KNEE_QUADS'},
    }))
    state.day!.muscles[0].suggestions[0].parts=['FRONT_DELT']
    state.muscles[0].parts=[{part:'FRONT_DELT',halfSets14:9,daysSince:2,blocked:null}]
    window.stage!(state)
  })
  await expect(page.locator('.marks i')).toHaveCount(7)
  await expect(page.locator('.marks .trained')).toHaveCount(1)
  await expect(page.locator('.visits')).toContainText('امروز زانو و کمر')
  await expect(page.locator('.day-heading')).toContainText('۳ روز پشت سر هم')
  await expect(page.locator('.pick').first()).toContainText('بیشتر روی سرشانهٔ جلو')
  await page.locator('.group .row button').first().tap()
  await expect(page.locator('.parts')).toContainText('۴٫۵ ست')
  await page.locator('dialog .off').tap()
  expect(await page.evaluate(()=>window.commands.at(-1))).toMatchObject({type:'setMuscleLevel',level:0})
})

test('switch day focus and show the reason for exercise order', async ({page})=>{
  await home(page)
  await page.locator('.visits .focus').tap()
  await page.getByRole('button',{name:'سرشانه و بازو',exact:true}).tap()
  expect(await page.evaluate(()=>window.commands.at(-1))).toEqual({type:'planDay',variant:'FULL',picks:null,focus:'SHOULDERS_ARMS'})
  await expect(page.locator('.order-note').first()).toHaveText('بعد از عضلات بزرگ‌تر')
})

test('home moves stay out of gym picks and have their own journal entry',async({page})=>{
  await home(page)
  await page.evaluate(()=>{
    const state=window.snapshot!()
    state.moves=[{id:'mat',kind:'HOME',nameFa:'حرکت خانه',muscles:[],tags:[],cuesFa:[],careful:null}]
    const block={id:'round-1',restSeconds:null,kind:'HOME',moveId:'mat',sets:1,seconds:20,reps:null,loadGrams:null,step:1,state:'OPEN',perSide:false} as const
    state.home={minutes:12,daysSince:null,moves:[block]}
    window.stage!(state)
    const done=structuredClone(state)
    done.home!.moves[0].state='DONE'
    done.homeHistory=[{date:'2026-12-12',moves:done.home!.moves}]
    window.scripted=[done]
  })
  await expect(page.locator('.pick').filter({hasText:'حرکت خانه'})).toHaveCount(0)
  await page.locator('.home-round').tap()
  await expect(page.locator('.drill')).toContainText('حرکت خانه')
  await page.getByRole('switch',{name:'راحت بود'}).tap()
  await page.getByRole('button',{name:'انجام شد'}).tap()
  expect(await page.evaluate(()=>window.commands.at(-1))).toEqual({type:'finishExtra',id:'round-1',easy:true})
  await page.getByRole('button',{name:'برگشت به امروز'}).tap()
  await page.locator('nav button').nth(2).tap()
  await page.locator('.journal details summary').tap()
  await expect(page.locator('.journal details')).toContainText('حرکت خانه')
})

test('today numbers muscles in order and keeps the full estimate on one line at 130%', async ({page}) => {
  await page.setViewportSize({width:360,height:800})
  await home(page)
  await page.evaluate(() => { document.documentElement.style.fontSize = '130%' })
  await expect(page.locator('.ordinal')).toHaveText(['۱','۲','۳','۴','۵','۶','۷'])
  await expect(page.locator('.group').first()).toContainText('اولویت ۱')
  const line = page.locator('.start span:last-child')
  await expect(line).toContainText('۷ عضله · ۲۱ ست · ۳۰ تا ۴۰ دقیقه')
  expect(await line.evaluate(el => {
    const range = document.createRange()
    range.selectNodeContents(el)
    return new Set([...range.getClientRects()].map(r=>r.top)).size
  })).toBe(1)
})

test('the journal counts completed extras once per move and hides skipped moves', async ({ page }) => {
  await home(page)
  await page.evaluate(() => {
    const state = window.snapshot!()
    const move: (typeof state.moves)[number] = { id:'one', nameFa:'گردن', kind:'POSTURE', muscles:[], tags:[], cuesFa:[], careful:null } as const
    state.moves = [move,{...move,id:'two',nameFa:'کشش'}]
    const block = { id:'a', kind:'POSTURE', moveId:'one', sets:1, seconds:3, reps:8, loadGrams:null,
      step:1, state:'DONE', perSide:false, restSeconds:null } as const
    state.homeHistory = [{date:'2026-12-12',moves:[block,{...block,id:'b'},{...block,id:'c',moveId:'two',state:'SKIPPED'}]}]
    window.stage!(state)
  })
  await page.locator('nav button').nth(2).tap()
  await page.locator('.journal details summary').tap()
  await expect(page.locator('.extras .row')).toHaveCount(1)
  await expect(page.locator('.extras')).toContainText('۲ بار')
  await expect(page.locator('.extras')).not.toContainText('کشش')
})

test('level one side plank rests on the lower knee and counts each side', async ({ page }) => {
  await home(page)
  await page.evaluate(() => {
    const state = window.snapshot!()
    state.home = { minutes: 12, daysSince: null, moves: [{
      id: 'home-side', moveId: 'side_plank', kind: 'HOME', sets: 2, step: 1, seconds: 15,
      reps: null, loadGrams: null, restSeconds: null, state: 'OPEN', perSide: true,
    }] }
    window.stage!(state)
  })
  await page.locator('.home-round').tap()
  await expect(page.locator('.drill')).toContainText('زانوی پایینی روی زیرانداز')
  await expect(page.locator('.drill')).toContainText('۱۵ ثانیه برای هر طرف')
})

test('day cards label first estimates separately from logged weights', async ({ page }) => {
  await home(page)
  await page.evaluate(() => {
    const state = window.snapshot!()
    const choices = state.day!.muscles[0].suggestions
    choices[0].lastLoadGrams = null
    choices[0].startLoadGrams = 15000
    choices[1].lastLoadGrams = 7500
    window.stage!(state)
  })
  const cards = page.locator('.group').first().locator('.pick')
  await expect(cards.first()).toContainText('شروع پیشنهادی ۱۵ کیلو')
  await expect(cards.nth(1)).not.toContainText('شروع پیشنهادی')
})
