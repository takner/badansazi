import { expect, test, type Page } from '@playwright/test'
import { join } from 'node:path'
import { homedir } from 'node:os'
import type { Scenario } from '../src/core/fake'
import s from '../src/generated/strings'
import { w } from '../src/web'

const shot = async (page: Page, name: string) => {
  await page.evaluate(() => document.fonts.ready)
  await page.screenshot({
    path: join(process.env.SHOTS ?? join(homedir(), '.cache/badansazi/shots-web'), name + '.png'),
  })
}
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
async function start(page: Page, scene: Scenario) {
  await page.goto('/?scene=' + scene)
  await expect(page.locator('.shell')).toBeVisible()
}
async function session(page: Page, scene: Scenario = 'normal') {
  await start(page, scene)
  await button(page, s.resume).click()
}
const scenes: Record<Scenario, string> = {
  new: s.onb_disclaimer_title,
  redFlags: s.gate_blocked_title,
  needsLimits: s.gate_specialist_title,
  home: 'شروع تمرین',
  warmup: s.session_warmup_done,
  normal: s.rating_ok,
  cluster: s.session_cluster_last_hint,
  resting: s.timer_skip,
  expired: w.closeVisit,
  pain: s.session_awaiting_pain_title,
  unavailable: s.log_fail_exercise_unavailable,
  otherDevice: w.transfer,
  offline: w.syncLabels.OFFLINE,
  loginExpired: w.expired,
  neverSynced: w.first,
}
for (const [theme, scale] of [
  ['light', 100],
  ['dark', 100],
  ['light', 130],
  ['dark', 130],
] as const) {
  test('all fake states ' + theme + ' ' + scale, async ({ page }) => {
    test.setTimeout(90000)
    await page.emulateMedia({ colorScheme: theme })
    for (const scene of Object.keys(scenes) as Scenario[]) {
      await start(page, scene)
      await page.evaluate((v) => (document.documentElement.style.fontSize = v + '%'), scale)
      if ((await button(page, s.resume).count()) && scene !== 'otherDevice')
        await button(page, s.resume).click()
      await expect(
        page.getByText(scenes[scene], { exact: scene !== 'loginExpired' && scene !== 'normal' }).first(),
      ).toBeVisible()
      await expect(page.locator('html')).toHaveAttribute('dir', 'rtl')
      expect(await page.evaluate(() => document.documentElement.hasAttribute('data-dark'))).toBe(
        theme === 'dark',
      )
      expect(await page.evaluate(() => document.body.scrollWidth)).toBeLessThanOrEqual(360)
      if (scene === 'normal') {
        for (const title of [s.rating_easy, s.rating_ok, s.rating_hard]) {
          const target = button(page, title)
          await expect(target).toBeInViewport({ ratio: 1 })
          expect((await target.boundingBox())!.height).toBeGreaterThanOrEqual(56)
        }
        for (const name of [s.session_weight_header, s.session_reps_header]) {
          const field = page.getByRole('textbox', { name })
          await expect(field).toBeInViewport({ ratio: 1 })
        }
      }
      if (['normal', 'cluster', 'warmup'].includes(scene))
        await expect(page.locator('footer button').first()).toBeEnabled()
      await shot(page, scene + '-' + theme + '-' + scale)
    }
  })
}
test('one tap, delayed Saved, reload, offline restart and finish', async ({ page, context }) => {
  await start(page, 'home')
  await page.locator('.start').tap()
  await button(page, s.session_warmup_done).tap()
  await expect(button(page, s.rating_ok)).toBeEnabled()
  const input = page.getByRole('textbox', { name: s.session_weight_header })
  await expect(input).toHaveAttribute('inputmode', 'decimal')
  await input.fill('۱۲٫٥')
  await page.getByRole('textbox', { name: s.session_reps_header }).fill('٨')
  await page.evaluate(() => {
    window.delaySave = 800
  })
  const ok = button(page, s.rating_ok)
  await expect(ok).toBeEnabled()
  const before = Date.now()
  await ok.dblclick()
  await expect(page.getByRole('timer')).toHaveCount(0)
  await expect(page.getByRole('status')).toHaveText('')
  await expect(page.getByRole('timer')).toBeVisible()
  expect(Date.now() - before).toBeLessThan(3000)
  expect(await page.evaluate(() => window.commands.filter((c) => c.type === 'logSet'))).toMatchObject([
    { rating: 'OK', loadGrams: 12500, reps: 8 },
  ])
  const endsAt = await page.evaluate(() => window.snapshot!().timer)
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await context.setOffline(true)
  await page.reload()
  await button(page, s.resume).click()
  await expect(page.getByRole('timer')).toBeVisible()
  expect(await page.evaluate(() => window.snapshot!().timer)).toEqual(endsAt)
  await button(page, s.timer_edit_last).click()
  await shot(page, 'edit')
  await button(page, s.keypad_close).click()
  await button(page, s.timer_skip).click()
  await button(page, s.session_finish_btn).click()
  await button(page, s.finish_session_confirm).click()
  await expect(page.getByText(s.summary_title)).toBeVisible()
  await shot(page, 'summary')
  await button(page, 'برگشت به امروز').click()
  await button(page, s.home_nav_history).click()
  await shot(page, 'history')
  expect(await page.evaluate(async () => !!(await caches.match('/api/me')))).toBe(false)
  expect(await page.evaluate(async () => !!(await caches.match('/media/manifest.json')))).toBe(true)
  expect(await page.evaluate(async () => !!(await caches.match('/catalog.json')))).toBe(true)
})
test('standard bars, keyboard, labels, save error and retry', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 656 })
  await session(page)
  await page.evaluate(() => {
    window.failSave = true
  })
  await expect(button(page, s.rating_ok)).toBeEnabled()
  await shot(page, 'short')
  for (const el of [
    page.locator('.name'),
    ...['وزنه', 'تکرار'].map((name) => page.getByRole('textbox', { name })),
    ...[s.rating_easy, s.rating_ok, s.rating_hard].map((k) => button(page, k)),
  ]) {
    await expect(el).toBeInViewport({ ratio: 1 })
  }
  await button(page, s.cd_increase_reps).focus()
  await page.keyboard.press('Enter')
  await expect(page.getByRole('textbox', { name: s.session_reps_header })).toHaveValue('۸')
  await expect(button(page, s.rating_easy)).toBeEnabled()
  await button(page, s.rating_easy).press('Enter')
  await expect(page.getByRole('alert')).toContainText(s.backup_fail_no_space)
  await expect(page.getByRole('timer')).toHaveCount(0)
  await page.evaluate(() => {
    window.failSave = false
  })
  await button(page, s.rating_easy).click()
  await expect(page.getByRole('timer')).toBeVisible()
})
test('health wizard, forms and gate', async ({ page }) => {
  await start(page, 'new')
  await page.getByRole('checkbox').check()
  await button(page, s.onb_disclaimer_accept).click()
  await expect(page.getByText(s.onb_profile_title)).toBeVisible()
  await shot(page, 'profile')
  await button(page, s.onb_next).click()
  await expect(page.getByText(s.onb_health_title)).toBeVisible()
  await shot(page, 'health')
  await expect(page.getByRole('group')).toHaveCount(20)
  await button(page, s.health_mark_remaining_no).first().click()
  await button(page, s.health_mark_remaining_no).click()
  for (const k of [s.health_q_current_pain, s.health_q_related_surgery])
    await page.getByRole('group', { name: k }).getByText(s.health_answer_unknown).click()
  await button(page, s.onb_health_save_continue).click()
  await expect(page.getByText(s.home_gate_closed_desc)).toBeVisible()
  await expect(page.locator('.start')).toHaveCount(0)
})
test('pain never submits a rating, filtered and unavailable paths', async ({ page }) => {
  await session(page)
  await button(page, s.pain_button).click()
  await shot(page, 'pain-sheet')
  await button(page, s.pain_sheet_submit).click()
  await expect(page.getByText(s.sub_sheet_empty)).toBeVisible()
  expect(await page.evaluate(() => window.commands.map((c) => c.type))).toEqual(['reportPain'])
  await button(page, s.keypad_close).click()
  await button(page, s.session_skip_slot_after_pain).click()
  await expect(button(page, s.rating_hard)).toBeVisible()
})
test('settings, equipment and specialist', async ({ page }) => {
  await start(page, 'home')
  await button(page, s.home_nav_equipment).click()
  await shot(page, 'equipment')
  await button(page, s.preview_back).click()
  await button(page, s.home_nav_health).click()
  await shot(page, 'limits')
  await button(page, s.preview_back).click()
  await button(page, s.home_nav_settings).click()
  await shot(page, 'settings')
  await button(page, s.settings_theme_dark).click()
  await expect(page.locator('html')).toHaveAttribute('data-dark', '')
  await button(page, s.settings_item_backup_title).click()
  await shot(page, 'backup')
})
test('verified video is inert before tap, isolated after tap, offline fallback', async ({
  page,
  context,
}) => {
  const external: string[] = []
  page.on('request', (req) => {
    if (!req.url().startsWith('http://127.0.0.1:4173/')) external.push(req.url())
  })
  await context.route(/^https:/, (route) => route.fulfill({ contentType: 'text/html', body: '<p></p>' }))
  await session(page)
  await page.evaluate(async () => {
    const e = (await (await fetch('/catalog.json')).json()).exercises[0]
    const state = window.snapshot!(),
      item = state.catalog.demo
    item.exercise.youtube = { type: 'Verified', videoId: e.youtubeVideoId }
    item.media = { type: 'Animated', posterPath: '', path: '/media/' + e.id + '.webp', releaseReady: true, sourceNote: '' }
    window.stage!(state)
  })
  await page.locator('.stage').click()
  await expect(button(page, w.video)).toBeVisible()
  await page.locator('main img').evaluate(async (image) => {
    await (image as HTMLImageElement).decode()
  })
  await shot(page, 'exercise')
  expect(external).toEqual([])
  await button(page, w.video).click()
  await expect.poll(() => external.length).toBe(1)
  expect(new URL(external[0]).hostname).toBe('www.youtube-nocookie.com')
  await expect(page.locator('iframe')).toHaveAttribute('sandbox', /allow-scripts/)
  await expect(page.locator('iframe')).toHaveAttribute('referrerpolicy', 'strict-origin-when-cross-origin')
  await expect(page.getByRole('link', { name: s.youtube_open_external })).toBeVisible()
  await context.setOffline(true)
  await expect(page.getByText(s.youtube_iframe_offline_body)).toBeVisible()
})
test('a real worker waits throughout active session', async ({ page, request }) => {
  await session(page)
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await request.get('/version')
  await page.evaluate(async () => {
    await (await navigator.serviceWorker.ready).update()
  })
  await expect
    .poll(() => page.evaluate(async () => !!(await navigator.serviceWorker.ready).waiting), { timeout: 30000 })
    .toBe(true)
  await expect(page.getByText(w.apply, { exact: false })).toHaveCount(0)
  await button(page, s.session_finish_btn).click()
  await button(page, s.finish_session_confirm).click()
  await Promise.all([page.waitForEvent('load'), page.getByText(w.apply, { exact: false }).click()])
  await expect
    .poll(() => page.evaluate(async () => !!(await navigator.serviceWorker.ready).waiting))
    .toBe(false)
})

test('first login, offline warning, expired login and pending sign-out warning', async ({ page }) => {
  let logged = false
  await page.route('**/api/me', (route) =>
    route.fulfill({ status: logged ? 200 : 401, json: { authenticated: logged } }),
  )
  await page.route('**/api/login', (route) => {
    logged = true
    return route.fulfill({ json: {} })
  })
  await page.goto('/?scene=offline')
  await expect(button(page, w.login)).toBeVisible()
  await shot(page, 'login')
  await page.getByLabel(w.password).fill('fixture-password')
  await button(page, w.login).click()
  await button(page, s.home_nav_settings).click()
  for (const action of [w.logout, w.erase]) {
    await button(page, action).click()
    await expect(page.getByRole('dialog')).toContainText(w.unsent)
    if (action === w.erase) await expect(page.getByLabel(w.password)).toHaveAttribute('required', '')
    await button(page, s.keypad_close).click()
  }
  logged = false
  await page.reload()
  await expect(page.getByText(w.expired, { exact: false })).toBeVisible()
  await button(page, s.resume).click()
  await expect(button(page, s.rating_easy)).toBeEnabled()
})
test('import stays local, download and explicit confirmation required', async ({ page }) => {
  const calls: string[] = []
  page.on('request', (req) => {
    if (req.url().includes('/api/')) calls.push(new URL(req.url()).pathname)
  })
  await page.route('**/api/export', (route) => route.fulfill({ headers: { 'X-Restore-Revision': 'demo-1' }, json: { rows: [] } }))
  await start(page, 'home')
  await button(page, s.home_nav_settings).click()
  await button(page, s.settings_item_backup_title).click()
  await page
    .getByLabel(s.backup_pick_file_button)
    .setInputFiles({
      name: 'demo.bsbak',
      mimeType: 'application/octet-stream',
      buffer: Buffer.from('fixture'),
    })
  await page.getByLabel(s.backup_restore_password_label).fill('fixture')
  await button(page, s.backup_inspect_button).click()
  await expect(page.getByText(w.skipped, { exact: false })).toBeVisible()
  await expect(button(page, s.backup_confirm_restore_button)).toBeDisabled()
  const [download] = await Promise.all([page.waitForEvent('download'), button(page, w.export).click()])
  expect(await download.failure()).toBeNull()
  await page.getByRole('checkbox').check()
  await button(page, s.backup_confirm_restore_button).click()
  await expect(page.getByText(s.backup_restore_success_title, { exact: false })).toBeVisible()
  expect(calls).toEqual(['/api/me', '/api/export'])
})
test('blocked IndexedDB prevents pretend saves', async ({ page }) => {
  await page.addInitScript(() => {
    indexedDB.open = () => {
      throw new DOMException('', 'SecurityError')
    }
  })
  await page.goto('/')
  await expect(page.getByRole('alert')).toHaveText(w.storage)
  await expect(page.locator('.shell')).toHaveCount(0)
})
test('every exercise, poster, move and body figure decodes offline', async ({ page, context }) => {
  await start(page, 'home')
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await context.setOffline(true)
  await page.reload()
  await button(page, w.catalog).click()
  expect(
    await page.evaluate(async () => {
      const manifest = await (await fetch('/media/manifest.json')).json()
      const { exercises, moves } = await (await fetch('/catalog.json')).json()
      const files = ['/body/figure.svg']
      for (const { id } of exercises) {
        const item = manifest.find((m: { exerciseId: string }) => m.exerciseId === id)
        if (!item?.releaseReady || !item.posterFile) throw Error(id)
        files.push('/media/' + item.file, '/media/' + item.posterFile)
      }
      for (const { id } of moves) files.push('/media/moves/' + id + '.webp')
      const stills = await (await fetch('/media/moves/manifest.json')).json()
      for (const { file } of stills) files.push('/media/moves/' + file)
      if (!moves.length || exercises.length !== manifest.length) throw Error('Incomplete catalog')
      for (const src of files) {
        const img = new Image()
        img.src = src
        await img.decode().catch(() => { throw Error('Cannot decode ' + src) })
      }
      return manifest.length
    }),
  ).toBeGreaterThan(0)
})
test('timer derives remaining seconds from wall clock on resume, then arms ratings', async ({ page }) => {
  await session(page, 'resting')
  await expect(page.getByRole('timer')).toBeVisible()
  // The last seconds and the 400 ms lock are short. Record what was shown
  // instead of polling for the right moment, which a slow machine can miss.
  const shown = await page.evaluateHandle((name) => {
    const seen: { timer: string[]; disabled?: boolean } = { timer: [] }
    new MutationObserver((_, observer) => {
      const timer = document.querySelector('[role="timer"]')
      if (timer) seen.timer.push(timer.textContent!)
      const rating = document.querySelector<HTMLButtonElement>(`button[aria-label="${name}"]`)
      if (!rating) return
      seen.disabled = rating.disabled
      observer.disconnect()
    }).observe(document.body, { childList: true, characterData: true, subtree: true })
    const state = window.snapshot!()
    if (state.timer.type === 'Running') state.timer.endsAt = new Date(Date.now() + 1250).toISOString()
    window.stage!(state)
    document.dispatchEvent(new Event('visibilitychange'))
    return seen
  }, s.rating_ok)
  await expect(button(page, s.rating_ok)).toBeEnabled()
  const { timer, disabled } = await shown.jsonValue()
  expect(timer.some((text) => /۰۰:۰[۱۲]/.test(text))).toBe(true)
  expect(disabled).toBe(true)
})
test('skip, swap, adjustment and undo send typed commands', async ({ page }) => {
  await session(page, 'resting')
  await button(page, s.timer_plus_30).click()
  await button(page, s.timer_minus_30).click()
  await button(page, s.timer_undo_last).click()
  await button(page, s.session_swap_btn).click()
  await expect(page.getByText(s.sub_sheet_empty)).toBeVisible()
  await button(page, s.keypad_close).click()
  await button(page, s.session_skip_btn).click()
  await button(page, s.skip_slot_confirm_yes).click()
  await expect
    .poll(() => page.evaluate(() => window.commands.map((c) => c.type)))
    .toEqual(['adjust', 'adjust', 'undo', 'substitutes', 'skipSlot'])
})
test('complete imported cluster only rates the final part', async ({ page }) => {
  await session(page, 'cluster')
  await expect(page.getByRole('textbox', { name: s.session_weight_header })).toHaveAttribute('readonly', '')
  await button(page, s.rating_easy).click()
  expect(await page.evaluate(() => window.commands.map((x) => x.type))).toEqual(['finishCluster'])
})
test('takeover requires an explicit connected command', async ({ page, context }) => {
  await start(page, 'otherDevice')
  await expect(button(page, s.resume)).toHaveCount(0)
  await page.evaluate(async () => { await navigator.serviceWorker.ready })
  await context.setOffline(true)
  await expect.poll(() => page.evaluate(() => navigator.onLine)).toBe(false)
  await button(page, w.transfer).click()
  await expect(page.getByText(w.connection)).toBeInViewport()
  await context.setOffline(false)
  await expect.poll(() => page.evaluate(() => navigator.onLine)).toBe(true)
  expect(await page.evaluate(() => window.commands)).toEqual([])
  await button(page, w.transfer).click()
  await expect(button(page, s.resume)).toBeVisible()
  expect(await page.evaluate(() => window.commands.map((x) => x.type))).toEqual(['takeOver'])
})

test('three work sets and completed summary offline with scripted snapshots', async ({ page, context }) => {
  await start(page, 'home')
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await context.setOffline(true)
  await page.locator('.start').click()
  await button(page, s.session_warmup_done).click()
  await expect(button(page, s.rating_ok)).toBeEnabled()
  await page.evaluate(() => {
    const normal = window.snapshot!()
    function position(index: number) {
      const state = structuredClone(normal)
      state.active!.position!.setIndex = index
      state.active!.doneWorkSets = index
      return state
    }
    function rest(index: number) {
      const state = position(index)
      state.timer = {
        type: 'Running',
        kind: 'REST',
        startedAt: new Date().toISOString(),
        endsAt: new Date(Date.now() + 60000).toISOString(),
        totalSeconds: 60,
      }
      return state
    }
    const done = position(3)
    done.active!.position = null
    done.active!.currentSlot = null
    done.active!.hasUnfinishedWork = false
    const summary = structuredClone(done)
    summary.active = null
    summary.summary!.status = 'COMPLETED'
    summary.summary!.doneWorkSets = 3
    summary.summary!.workReps = 21
    summary.summary!.records = [0, 1, 2].map((i) => {
      const record = structuredClone(normal.summary!.records[0])
      record.id = i + 1
      record.position.setIndex = i
      return record
    })
    window.scripted = [rest(1), position(1), rest(2), position(2), done, summary]
  })
  for (const rating of [s.rating_easy, s.rating_ok]) {
    await button(page, rating).tap()
    await button(page, s.timer_skip).tap()
  }
  await button(page, s.rating_hard).tap()
  await button(page, s.session_finish_and_summary).tap()
  await expect(page.getByText(s.summary_status_completed)).toBeVisible()
  expect(
    await page.evaluate(() => window.commands.flatMap((c) => (c.type === 'logSet' ? [c.at.setIndex] : []))),
  ).toEqual([0, 1, 2])
  await shot(page, 'completed')
})
test('push permission is requested only from a tap and only the deadline is scheduled', async ({ page }) => {
  const writes: string[] = []
  const deadlines: string[] = []
  await page.addInitScript(() => {
    Object.defineProperty(Notification, 'requestPermission', {
      value: async () => {
        localStorage.setItem('asked', 'yes')
        return 'granted'
      },
    })
    Object.defineProperty(PushManager.prototype, 'getSubscription', {
      value: async () => ({
        endpoint: 'https://example.invalid',
        toJSON: () => ({ endpoint: 'https://example.invalid' }),
        unsubscribe: async () => true,
      }),
    })
  })
  await page.route('**/api/me', (route) => route.fulfill({ json: { vapidPublicKey: 'fixture' } }))
  await page.route('**/api/push/subscription', (route) => {
    writes.push(route.request().method())
    return route.fulfill({ json: {} })
  })
  await page.route('**/api/timer', (route) => {
    const req = route.request()
    if (req.method() === 'PUT') deadlines.push(req.postDataJSON().endsAt)
    writes.push(req.method() + ' ' + Object.keys(req.postDataJSON() ?? {}).join(','))
    return route.fulfill({ json: {} })
  })
  await start(page, 'resting')
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await button(page, s.home_nav_settings).click()
  expect(await page.evaluate(() => localStorage.getItem('asked'))).toBeNull()
  await page.getByRole('switch', { name: w.notifications }).click()
  await expect.poll(() => writes).toEqual(['POST', 'PUT endsAt'])
  const revised = await page.evaluate(() => {
    const state = window.snapshot!()
    if (state.timer.type !== 'Running') throw Error('No active rest')
    state.timer.endsAt = new Date(Date.parse(state.timer.startedAt) + 120000).toISOString()
    state.timer.totalSeconds = 120
    state.active!.timer = state.timer
    window.stage!(state)
    return state.timer.endsAt
  })
  await expect.poll(() => deadlines).toEqual([deadlines[0], revised])
  await button(page, s.preview_back).click()
  await button(page, s.resume).click()
  await button(page, s.timer_skip).click()
  await expect.poll(() => writes).toEqual(['POST', 'PUT endsAt', 'PUT endsAt', 'DELETE '])
})

test('resuming onboarding preserves legacy data without asking for a schedule', async ({ page }) => {
  await start(page, 'home')
  await page.evaluate(() => {
    const state = window.snapshot!()
    Object.assign(state.onboarding, { schedule: { days:['SATURDAY'], time:'12:00', canReschedule:true } })
    state.onboarding.currentStep = 'EQUIPMENT'
    window.stage!(state)
  })
  await button(page, s.equip_edit_steps).click()
  await shot(page, 'equipment-edit')
  await button(page, s.equip_save_changes).click()
  await expect(page.getByText(s.onb_style_title)).toBeVisible()
  await shot(page, 'style')
  await button(page, w.saveToday).click()
  await expect(page.getByText('روزها و ساعت معمول تمرین')).toHaveCount(0)
  expect(await page.evaluate(() => window.snapshot!().onboarding)).toMatchObject({
    schedule: { days:['SATURDAY'], time:'12:00', canReschedule:true },
  })
  await expect(page.locator('.start')).toBeVisible()
  expect(
    await page.evaluate(() => window.commands.flatMap((c) => (c.type === 'save' ? [c.step.type] : []))),
  ).toEqual(['Gym', 'TrainingStyle'])
})
test('edit sends signed grams and reps, without logging a new set', async ({ page }) => {
  await session(page, 'resting')
  await button(page, s.timer_edit_last).click()
  await page.getByRole('dialog').getByRole('textbox', { name: s.session_weight_header }).fill('٦٫۲۵')
  await page.getByRole('dialog').getByRole('textbox', { name: s.session_reps_header }).fill('۹')
  await button(page, s.edit_set_save).click()
  expect(await page.evaluate(() => window.commands)).toMatchObject([
    { type: 'editSet', loadGrams: 6250, reps: [9], setId: 1 },
  ])
})

test('the first password state is distinct from a temporary outage', async ({ page }) => {
  await page.route('**/api/me', (r) => r.fulfill({json:{authenticated:false}}))
  let error = 'not_set_up'
  await page.route('**/api/login', (r) => r.fulfill({status:503,json:{error}}))
  await page.goto('/')
  await page.getByLabel(w.password).fill('fixture')
  await button(page,w.login).tap()
  await expect(page.getByRole('alert')).toContainText(w.setup)
  await expect(page.getByLabel(w.password)).toHaveCount(0)
  await button(page,w.retry).tap()
  error='unavailable'
  await page.getByLabel(w.password).fill('fixture')
  await button(page,w.login).tap()
  await expect(page.getByRole('alert')).toHaveText(w.offline)
})

test('swap sheet shows the supplied alternatives and sends the exact selection',async({page})=>{
  await session(page)
  const id = await page.evaluate(()=>{
    const state=window.snapshot!()
    const alternative=Object.keys(state.catalog).find(id=>id!==state.active!.currentSlot!.exercise.id)!
    window.alternatives=[alternative]
    return alternative
  })
  await button(page,s.session_swap_btn).tap()
  await expect(page.locator('dialog .swap .picture')).toHaveCount(1)
  await button(page,s.sub_sheet_select).tap()
  expect(await page.evaluate(()=>window.commands.at(-1))).toMatchObject({type:'swap',exerciseId:id})
})

test('flexible onboarding finishes after training style with no weekday prompt',async({page})=>{
  await start(page,'home')
  await page.evaluate(()=>{
    const state=window.snapshot!()
    state.onboarding.currentStep='TRAINING_STYLE'
    window.stage!(state)
  })
  await button(page,w.saveToday).tap()
  await expect(page.locator('.start')).toBeVisible()
  expect(await page.evaluate(()=>window.commands.map(c=>c.type==='save'?c.step.type:c.type))).toEqual(['TrainingStyle'])
  await button(page,s.home_nav_settings).tap()
  await expect(button(page,'ویرایش برنامهٔ هفتگی')).toHaveCount(0)
})

test('optional blocks resume a running clock, send explicit ease and skip independently',async({page})=>{
  await start(page,'normal')
  await page.evaluate(()=>{
    const state=window.snapshot!()
    state.moves=[{id:'single_leg_stand',careful:null,cuesFa:[],kind:'BALANCE',nameFa:'ایستادن روی یک پا',muscles:[],tags:[]}]
    const a = state.active!
    a.records=[]
    a.extras=[{id:'first',restSeconds:null,kind:'BALANCE',moveId:state.moves[0].id,sets:2,seconds:30,reps:null,loadGrams:null,step:1,state:'OPEN',perSide:true},
      {id:'second',restSeconds:90,kind:'SPEED',moveId:'demo',sets:3,seconds:null,reps:5,loadGrams:10000,step:1,state:'OPEN',perSide:false}]
    window.stage!(state)
    const second=structuredClone(state)
    second.active!.extras[0].state='DONE'
    const work=structuredClone(second)
    work.active!.extras[1].state='SKIPPED'
    window.scripted=[second,work]
  })
  await button(page,s.resume).tap()
  await button(page,'شروع زمان').tap()
  await page.goBack()
  await button(page,s.resume).tap()
  await expect(button(page,'از اول')).toBeDisabled()
  await page.getByRole('switch',{name:'راحت بود'}).tap()
  await button(page,'انجام شد').tap()
  await expect(page.locator('.drill')).toContainText('۱۰ کیلو')
  await expect(page.locator('.drill')).toContainText('۹۰ ثانیه')
  await expect(page.locator('.drill').getByRole('timer')).toHaveText('۰۱:۳۰')
  await button(page,'امروز نه').tap()
  await expect(page.locator('.entry')).toBeVisible()
  expect(await page.evaluate(()=>window.commands)).toEqual([{type:'finishExtra',id:'first',easy:true},{type:'skipExtra',id:'second'}])
})

test('the catalog omits flagged moves even when an old record still references one', async ({ page }) => {
  await start(page, 'normal')
  await page.evaluate(() => {
    const state = window.snapshot!()
    const id = state.active!.currentSlot!.exercise.id
    const item = state.catalog[id]
    state.muscles.find(m=>m.muscle===item.exercise.muscle)!.exerciseIds.push(id,'another')
    state.catalog = {
      [id]: { ...item, exercise: Object.assign({}, item.exercise, { careful: 'LOADED_BACK', nameFa: 'حرکت قدیمی' }) },
      another: { ...item, exercise: { ...item.exercise, id: 'another', nameFa: 'حرکت دیگر' } },
    }
    window.stage!(state)
  })
  await button(page, w.catalog).click()
  await expect(page.locator('.catalog')).toContainText('حرکت دیگر')
  await expect(page.locator('.catalog')).not.toContainText('حرکت قدیمی')
})

test('a posture action during rest keeps the same deadline', async ({page})=>{
  await start(page,'resting')
  await page.evaluate(()=>{
    const state=window.snapshot!()
    state.moves=[{id:'neck',kind:'POSTURE',nameFa:'حرکت گردن',muscles:[],tags:[],cuesFa:[],careful:null}]
    state.active!.restMove={confirmOnly:false,id:'pause',restSeconds:null,kind:'POSTURE',moveId:'neck',sets:1,seconds:20,reps:null,loadGrams:null,step:1,state:'OPEN',perSide:false}
    window.stage!(state)
    const done=structuredClone(state)
    done.active!.restMove=null
    window.scripted=[done]
  })
  await button(page,s.resume).tap()
  const before=await page.evaluate(()=>window.snapshot!().timer)
  await page.locator('.posture').getByRole('button',{name:'انجام شد'}).tap()
  await expect(page.locator('.posture')).toHaveCount(0)
  await expect(page.locator('footer').getByRole('timer')).toBeVisible()
  expect(await page.evaluate(()=>window.commands.at(-1))).toEqual({type:'finishExtra',id:'pause',easy:false})
  expect(await page.evaluate(()=>window.snapshot!().timer)).toEqual(before)
})

test('a stretch timer alerts once and skipping the remaining block takes one tap', async ({ page }) => {
  await page.clock.install()
  await start(page, 'normal')
  await page.evaluate(() => {
    const state = window.snapshot!()
    const active = state.active!
    active.position = null
    active.currentSlot = null
    active.target = null
    active.extras = ['one', 'two'].map(id => ({
      id, kind: 'STRETCH', moveId: 'demo', state: 'OPEN', step: 1, sets: 2, perSide: false,
      reps: null, seconds: 30, loadGrams: null, restSeconds: null,
    }))
    window.stage!(state)
    const second = structuredClone(state)
    second.active!.extras[0].state = 'SKIPPED'
    const done = structuredClone(second)
    done.active!.extras[1].state = 'SKIPPED'
    window.scripted = [second, done]
    Object.defineProperty(navigator, 'vibrate', {
      value: () => { document.body.dataset.alerts = (document.body.dataset.alerts ?? '') + '!' },
    })
  })
  await button(page, s.resume).tap()
  await button(page, 'شروع زمان').tap()
  await page.clock.fastForward(31000)
  await expect(page.locator('body')).toHaveAttribute('data-alerts', '!')
  await page.clock.fastForward(2000)
  await expect(page.locator('body')).toHaveAttribute('data-alerts', '!')
  await button(page, 'امروز نه').tap()
  await expect(button(page, s.session_finish_and_summary)).toBeVisible()
  expect(await page.evaluate(() => window.commands)).toEqual([
    { type:'skipExtra', id:'one' }, { type:'skipExtra', id:'two' },
  ])
})

for (const theme of ['light','dark'] as const) test('cable steps at 130% '+theme, async ({page})=>{
  await page.setViewportSize({width:360,height:640})
  await page.emulateMedia({colorScheme:theme})
  await start(page,'home')
  await page.evaluate(()=>{
    document.documentElement.style.fontSize='130%'
    const state=window.snapshot!()
    state.equipment=['cable','lat_pulldown_station','seated_cable_row_station','other'].map((type,i)=>({
      ...state.equipment[0],id:type,type,nameFa:['سیم‌کش','لت','قایقی','دستگاه دیگر'][i],stepGrams:5000,
    }))
    state.onboarding.currentStep='EQUIPMENT'
    window.stage!(state)
  })
  await button(page,s.equip_edit_steps).first().click()
  const field=page.getByLabel('پلهٔ دلخواه به کیلوگرم')
  for (const bad of ['0','-1','1.0001','9999']) {
    await field.fill(bad)
    await expect(page.locator('.primary').last()).toBeDisabled()
  }
  await field.fill('۳٫۱۲۵')
  await expect(button(page,s.equip_save_changes)).toBeEnabled()
  await button(page,'۴').click()
  const apply=page.getByRole('button',{name:/برای همهٔ سیم‌کش‌ها/})
  await expect(apply).toContainText('سیم‌کش، لت، قایقی')
  await apply.scrollIntoViewIfNeeded()
  await expect(page.locator('html')).toHaveAttribute('dir','rtl')
  expect(await page.evaluate(()=>document.body.scrollWidth)).toBeLessThanOrEqual(360)
  await shot(page,'cable-'+theme)
  await apply.click()
  await button(page,s.equip_save_changes).click()
  expect(await page.evaluate(()=>window.commands.flatMap(c=>c.type==='save' && c.step.type==='Gym'
    ? c.step.items.map(i=>i.stepGrams):[]))).toEqual([4000,4000,4000,5000])
})

for (const theme of ['light','dark'] as const) test('keep and clear a swap at 130% '+theme, async ({page})=>{
  await page.setViewportSize({width:360,height:640})
  await page.emulateMedia({colorScheme:theme})
  await session(page,'warmup')
  await page.evaluate(()=>{
    document.documentElement.style.fontSize='130%'
    const state=window.snapshot!()
    state.active!.canPrefer=true
    window.scripted=[{...state,preferredLifts:{SIDE_DELT:state.active!.currentSlot!.exercise.id},active:{...state.active!,canPrefer:false}}]
    window.stage!(state)
  })
  const keep=button(page,'از این به بعد همین حرکت')
  await keep.scrollIntoViewIfNeeded()
  await expect(keep).toBeVisible()
  await shot(page,'prefer-'+theme)
  await keep.click()
  expect(await page.evaluate(()=>window.commands.at(-1)?.type)).toBe('preferSwap')
  await button(page,w.backToday).click()
  await button(page,s.home_nav_settings).click()
  const clear=button(page,'لغو انتخاب')
  await clear.scrollIntoViewIfNeeded()
  expect(await page.evaluate(()=>document.body.scrollWidth)).toBeLessThanOrEqual(360)
  await shot(page,'clear-'+theme)
  await clear.click()
  expect(await page.evaluate(()=>window.commands.at(-1))).toEqual({type:'clearPreference',part:'SIDE_DELT'})
})

for (const theme of ['light','dark'] as const) test('skip confirmation opens swaps without skipping at 130% '+theme,async({page})=>{
  await page.setViewportSize({width:360,height:640})
  await page.emulateMedia({colorScheme:theme})
  await session(page,'warmup')
  await page.evaluate(()=>{
    document.documentElement.style.fontSize='130%'
    const state=window.snapshot!()
    window.alternatives=[Object.keys(state.catalog).find(id=>id!==state.active!.currentSlot!.exercise.id)!]
  })
  await button(page,s.session_skip_btn).click()
  await expect(button(page,'با حرکت دیگری انجام دادم')).toBeVisible()
  await shot(page,'skip-'+theme)
  await button(page,'با حرکت دیگری انجام دادم').click()
  await expect(page.locator('dialog .swap')).toHaveCount(1)
  await button(page,s.sub_sheet_select).click()
  expect(await page.evaluate(()=>window.commands.map(c=>c.type))).toEqual(['substitutes','swap'])
})

for (const theme of ['light','dark'] as const) test('weekly rest remains optional at 130% '+theme,async({page})=>{
  await page.setViewportSize({width:360,height:640})
  await page.emulateMedia({colorScheme:theme})
  await start(page,'home')
  await page.evaluate(()=>{
    document.documentElement.style.fontSize='130%'
    const state=window.snapshot!()
    const day=state.day!
    day.muscles=day.muscles.slice(0,5)
    day.preview.slots=day.preview.slots.slice(0,5).map((slot,i)=>({...slot,plannedSets:i<2?3:2}))
    day.preview.durationMinutes='55..63'
    window.scripted=[{...state,freeDay:'MONDAY',day:{...day,isFreeDay:true}}]
  })
  await button(page,s.home_nav_settings).click()
  await expect(button(page,'بدون روز ثابت')).toHaveAttribute('aria-pressed','true')
  await button(page,'دوشنبه').click()
  await expect(button(page,'دوشنبه')).toHaveAttribute('aria-pressed','true')
  expect(await page.evaluate(()=>window.commands.at(-1))).toEqual({type:'setFreeDay',day:'MONDAY'})
  await shot(page,'monday-'+theme)
  await button(page,s.preview_back).click()
  await expect(page.getByText('امروز روز استراحت توست')).toBeVisible()
  await expect(page.locator('html')).toHaveAttribute('dir','rtl')
  expect(await page.evaluate(()=>document.body.scrollWidth)).toBeLessThanOrEqual(360)
  await shot(page,'free-'+theme)
  await page.locator('.start').click()
  expect(await page.evaluate(()=>window.commands.at(-1)?.type)).toBe('start')
})

for (const theme of ['light','dark'] as const) test('review 8 shows actual knee day muscles '+theme, async ({page})=>{
  await page.setViewportSize({width:360,height:640})
  await page.emulateMedia({colorScheme:theme})
  await start(page,'home')
  await page.evaluate(()=>{
    document.documentElement.style.fontSize='130%'
    const state=window.snapshot!()
    const day=state.day!
    day.focus='KNEE_AND_BACK'
    day.preview.slots=day.preview.slots.slice(0,2).map((slot,i)=>({
      ...slot,exercise:{...slot.exercise,muscle:i?'TRICEPS':'KNEE_QUADS'},
    }))
    window.stage!(state)
  })
  const heading=page.locator('.visits .focus')
  await expect(heading).not.toContainText('کمر')
  await expect(heading).toContainText('زانو')
  await expect(heading).toContainText('پشت‌بازو')
  expect(await page.evaluate(()=>document.body.scrollWidth)).toBeLessThanOrEqual(360)
  await shot(page,'actual-day-'+theme)
})

for (const historical of [false, true]) {
  test('unchanged edit closes without sending a command, legacy load ' + historical, async ({ page }) => {
    await start(page, 'resting')
    if (historical) await page.evaluate(() => {
      const state = window.snapshot!()
      const record = state.active!.records.at(-1)!
      state.catalog[record.exerciseId].repsOnly = true
      record.loadGrams = 5000
      window.stage!(state)
    })
    await button(page, s.resume).click()
    await button(page, s.timer_edit_last).click()
    const dialog = page.getByRole('dialog')
    if (historical) {
      await expect(dialog.getByText('ثبت‌شده با ۵ کیلو')).toBeVisible()
      await expect(dialog.getByRole('textbox', { name: s.session_weight_header })).toHaveCount(0)
    }
    await button(page, s.edit_set_save).click()
    await expect(dialog).toHaveCount(0)
    expect(await page.evaluate(() => window.commands)).toEqual([])
    if (historical) {
      await button(page, s.timer_edit_last).click()
      await dialog.getByRole('button', { name: s.cd_increase_reps, exact: true }).click()
      await button(page, s.edit_set_save).click()
      expect(await page.evaluate(() => window.commands)).toMatchObject([{ type: 'editSet', loadGrams: 5000 }])
    }
  })
}
