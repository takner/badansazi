import { expect, test, type Page } from '@playwright/test'
import s from '../src/generated/strings'
import { w } from '../src/web'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
async function open(page: Page, scene = 'home') {
  await page.goto('/?scene=' + scene)
  await expect(page.locator('.shell')).toBeVisible()
}

test('only the core can waive export before restore, even without gym history', async ({ page }) => {
  await open(page)
  await button(page, s.home_nav_settings).tap()
  await button(page, s.settings_item_backup_title).tap()
  await page.evaluate(() => {
    const state = window.snapshot!()
    state.history = []
    state.summary = null
    state.homeHistory = [
      {
        date: '2026-12-01',
        moves: [
          {
            id: 'home',
            kind: 'HOME',
            moveId: 'plank',
            sets: 1,
            step: 1,
            seconds: 20,
            perSide: false,
            reps: null,
            loadGrams: null,
            restSeconds: null,
            state: 'DONE',
          },
        ],
      },
    ]
    state.importPreview = {
      createdAt: new Date().toISOString(),
      sessionCount: 0,
      setCount: 0,
      photoCount: 0,
      schemaVersion: 6,
      appVersionCode: 1,
      photosIncluded: false,
    }
    Reflect.deleteProperty(state, 'restoreNeedsExport')
    window.stage!(state)
  })
  const restore = button(page, s.backup_confirm_restore_button)
  await expect(restore).toBeDisabled()
  await expect(page.getByText(w.replace)).toBeVisible()
  for (const flag of [true, false, true]) {
    await page.evaluate(
      (value) => window.stage!({ ...window.snapshot!(), ...{ restoreNeedsExport: value } }),
      flag,
    )
    if (flag) await expect(restore).toBeDisabled()
    else await expect(restore).toBeEnabled()
    await expect(page.getByRole('checkbox')).toHaveCount(flag ? 1 : 0)
  }
})

test('version conflict protects queued sets and offers a reload only when clear', async ({ page }) => {
  await open(page)
  for (const ready of [false, true]) {
    for (const pending of [1, 0]) {
      await page.evaluate(
        ({ ready, pending }) => {
          const state = window.snapshot!()
          state.sync = { ...state.sync, ready, pending, status: 'SCHEMA_CONFLICT' }
          window.stage!(state)
        },
        { ready, pending },
      )
      await expect(page.getByText(w.syncLabels.SCHEMA_CONFLICT)).toBeVisible()
      await expect(page.getByText(w.kept)).toHaveCount(pending)
      await expect(button(page, w.reopen)).toHaveCount(pending ? 0 : 1)
    }
  }
  await Promise.all([page.waitForEvent('framenavigated'), button(page, w.reopen).tap()])
  await expect(page.locator('.start')).toBeVisible()
})

test('rest and the open guide follow only the live next slot, even if the preview stays unchanged', async ({
  page,
}) => {
  await open(page, 'resting')
  await page.evaluate(() => {
    const state = window.snapshot!(),
      a = state.active!
    a.preview.slots.push({
      ...a.currentSlot!,
      order: 1,
      exercise: { ...a.currentSlot!.exercise, nameFa: 'حرکت قدیمی' },
    })
    const item = state.catalog.sample_0_1
    item.media = {
      type: 'Animated',
      path: 'media/machine_shoulder_press.webp',
      posterPath: 'media/machine_shoulder_press.poster.webp',
      releaseReady: true,
      sourceNote: '',
    }
    const exercise = { ...item.exercise, nameFa: 'حرکت بعدی مجاز', cuesFa: ['راهنمای تازه'] }
    Object.assign(a, { next: { slotOrder: 1, exercise, muscle: exercise.muscle }, nextBlocked: false })
    window.stage!(state)
  })
  await button(page, s.resume).tap()
  await expect(page.locator('.upcoming')).toContainText('حرکت بعدی مجاز')
  await expect(page.locator('.upcoming img')).toBeVisible()
  await page.locator('.upcoming').tap()
  await expect(page.locator('.cues')).toContainText('راهنمای تازه')
  await expect(page.locator('.media img')).toBeVisible()
  await page.evaluate(() => {
    const state = window.snapshot!()
    Object.assign(state.active!, { next: null, nextBlocked: true })
    window.stage!(state)
  })
  await expect(page.getByText(w.nextBlocked)).toBeVisible()
  await expect(page.locator('img,iframe,.cues,.media')).toHaveCount(0)
  await button(page, s.preview_back).tap()
  await expect(page.getByRole('timer')).toBeVisible()
  await expect(page.getByText(w.nextBlocked)).toBeVisible()
  await expect(page.locator('.upcoming')).toHaveCount(0)
  await expect(page.locator('body')).not.toContainText('حرکت قدیمی')
  await page.evaluate(() => {
    const state = window.snapshot!()
    Object.assign(state.active!, { next: null, nextBlocked: false })
    window.stage!(state)
  })
  await expect(page.getByText(w.nextBlocked)).toHaveCount(0)
  await expect(page.locator('.upcoming')).toHaveCount(0)
})

test('pending picks, guide and muscle sheet lose access when the direct muscle turns off', async ({
  page,
}) => {
  await open(page)
  const disable = () =>
    page.evaluate(() => {
      const st = window.snapshot!()
      st.muscles[0].level = 0
      window.stage!(st)
    })
  await page.locator('.info').first().tap()
  await expect(page.locator('.media')).toBeVisible()
  await disable()
  await expect(page.locator('.media')).toHaveCount(0)
  await button(page, s.preview_back).tap()
  await expect(page.locator('.option,.start')).toHaveCount(0)
  await open(page)
  await page.locator('.group h2').first().tap()
  await expect(page.locator('.exercise-link').first()).toBeVisible()
  await disable()
  await expect(page.locator('.exercise-link,.option')).toHaveCount(0)
})

test('short focus stays selected or the picker stays open with the core explanation', async ({ page }) => {
  await open(page)
  await page.locator('.shorter').tap()
  await page.locator('.visits .focus').tap()
  await button(page, 'زانو و کمر').tap()
  await expect(page.locator('.visits')).toContainText('امروز زانو و کمر')
  await expect(page.locator('.shorter')).toHaveAttribute('aria-checked', 'true')
  await page.evaluate(() => {
    const st = window.snapshot!()
    Object.assign(st.day!, {
      focusOptions: [
        {
          focus: 'PUSH',
          available: false,
          reason: { code: 'NO_ALLOWED_SUBSTITUTE', args: [], careful: null },
        },
      ],
    })
    window.stage!(st)
    window.scripted = [st]
  })
  await page.locator('.visits .focus').tap()
  await expect(button(page, 'سینه، سرشانه و پشت‌بازو')).toBeDisabled()
  await expect(page.locator('dialog')).toContainText(s.reason_no_allowed_substitute)
  await page.locator('dialog button[aria-pressed=false]:enabled').first().tap()
  await expect(page.locator('dialog')).toBeVisible()
  await expect(page.locator('.visits .focus')).toContainText('زانو و کمر')
})

test('pain closes the optional blocks without leaving an empty heading', async ({ page }) => {
  await open(page, 'normal')
  await page.evaluate(() => {
    const st = window.snapshot!()
    const a = st.active!
    a.position = null
    a.currentSlot = null
    a.extras = [
      {
        id: 'extra',
        kind: 'STRETCH',
        moveId: 'test',
        state: 'OPEN',
        sets: 1,
        seconds: 20,
        reps: null,
        step: 1,
        restSeconds: null,
        perSide: false,
        loadGrams: null,
      },
    ]
    window.stage!(st)
  })
  await button(page, s.resume).tap()
  await expect(page.locator('.drill')).toBeVisible()
  await page.evaluate(() => {
    const st = window.snapshot!()
    const a = st.active!
    a.painEvents = [
      {
        exerciseId: 'demo',
        area: 'WRIST',
        createdAt: a.startedAt,
        position: {
          sessionId: a.id,
          slotOrder: 0,
          isWarmup: false,
          setIndex: 0,
          clusterPart: null,
          revision: 0,
        },
        noteFa: null,
      },
    ]
    a.extras[0].state = 'SKIPPED'
    window.stage!(st)
  })
  await expect(page.getByText(w.painPause)).toHaveCount(1)
  await expect(page.getByText(s.session_all_done_title)).toBeVisible()
  await expect(page.locator('.drill,.extras,.posture')).toHaveCount(0)
})

test('reopening an old tab installs the new shell before navigating', async ({ page, request }) => {
  await open(page)
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
    const st = window.snapshot!()
    st.sync.status = 'SCHEMA_CONFLICT'
    window.stage!(st)
  })
  await request.get('/version')
  await Promise.all([page.waitForEvent('load'), button(page, w.reopen).tap()])
  await expect(page.locator('.start')).toBeVisible()
  await expect
    .poll(() => page.evaluate(async () => !!(await navigator.serviceWorker.ready).waiting))
    .toBe(false)
})

async function preview(page: Page) {
  await open(page)
  await button(page, s.home_nav_settings).tap()
  await button(page, s.settings_item_backup_title).tap()
  await page.getByLabel(s.backup_pick_file_button).setInputFiles({
    name: 'demo.bsbak',
    mimeType: 'application/octet-stream',
    buffer: Buffer.from('fixture'),
  })
  await page.getByLabel(s.backup_restore_password_label).fill('fixture')
  await button(page, s.backup_inspect_button).tap()
  await expect(page.getByRole('checkbox')).toBeDisabled()
}
async function download(page: Page) {
  const [file] = await Promise.all([page.waitForEvent('download'), button(page, w.export).tap()])
  expect(await file.failure()).toBeNull()
}

test('only a current export with no unsent changes can authorize restore', async ({ page }) => {
  await preview(page)
  const versions = ['demo-1', 'incoming']
  await page.route('**/api/export', (route) =>
    route.fulfill({ headers: { 'X-Restore-Revision': versions.shift()! }, json: { rows: [] } }),
  )
  const restore = button(page, s.backup_confirm_restore_button)
  const confirm = page.getByRole('checkbox')
  await download(page)
  await confirm.check()
  await expect(restore).toBeEnabled()
  await page.evaluate(() => window.stage!({ ...window.snapshot!(), restoreRevision: 'incoming' }))
  await expect(page.getByText(w.outdated)).toBeInViewport()
  await expect(restore).toBeDisabled()
  await expect(confirm).not.toBeChecked()
  await expect(confirm).toBeDisabled()
  await page.evaluate(() => {
    const state = window.snapshot!()
    state.sync.pending = 2
    window.stage!(state)
  })
  await expect(button(page, w.export)).toBeDisabled()
  await expect(page.getByText(w.exportScope)).toBeVisible()
  await page.evaluate(() => {
    const state = window.snapshot!()
    state.sync.pending = 0
    window.stage!(state)
  })
  await expect(restore).toBeDisabled()
  await download(page)
  await expect(page.getByText(w.outdated)).toHaveCount(0)
  await expect(confirm).not.toBeChecked()
  await confirm.check()
  await restore.tap()
  expect(await page.evaluate(() => window.commands.at(-1))).toEqual({
    type: 'restore',
    confirmed: true,
    exportedRevision: 'incoming',
  })
})

test('a new revision while exporting or on the final tap sends the owner back to export', async ({
  page,
}) => {
  await preview(page)
  const versions = ['demo-1', 'during-download']
  await page.route('**/api/export', async (route) => {
    await page.evaluate(() => window.stage!({ ...window.snapshot!(), restoreRevision: 'during-download' }))
    await route.fulfill({ headers: { 'X-Restore-Revision': versions.shift()! }, json: { rows: [] } })
  })
  await download(page)
  await expect(page.getByText(w.outdated)).toBeInViewport()
  await expect(page.getByRole('checkbox')).toBeDisabled()
  await download(page)
  await page.getByRole('checkbox').check()
  await page.evaluate(() => (window.scripted = [{ ...window.snapshot!(), restoreRevision: 'during-tap' }]))
  const restore = button(page, s.backup_confirm_restore_button)
  await restore.tap()
  await expect(page.getByText(w.outdated)).toBeInViewport()
  await expect(page.getByRole('checkbox')).not.toBeChecked()
  await expect(restore).toBeDisabled()
  await expect(page.getByText(s.backup_restore_success_title)).toHaveCount(0)
})

test('the first open block comes from the core even when earlier work is recorded', async ({ page }) => {
  await open(page, 'resting')
  await page.evaluate(() => {
    const st = window.snapshot!()
    const a = st.active!
    st.timer = a.timer = { type: 'Idle' }
    const block = {
      id: 'speed',
      kind: 'SPEED',
      moveId: 'demo',
      state: 'OPEN',
      step: 1,
      sets: 3,
      reps: 5,
      seconds: null,
      restSeconds: 90,
      perSide: false,
      loadGrams: 15000,
    } as const
    a.extras = [
      { ...block, id: 'old', kind: 'BALANCE', state: 'DONE' },
      { ...block, id: 'skip', state: 'SKIPPED' },
      block,
    ]
    window.stage!(st)
    const done = structuredClone(st)
    done.active!.extras[2].state = 'DONE'
    window.scripted = [done]
  })
  await button(page, s.resume).tap()
  await expect(page.locator('.drill')).toContainText('۱۵ کیلو')
  await button(page, 'انجام شد').tap()
  await expect(page.locator('.entry')).toBeVisible()
  expect(await page.evaluate(() => window.commands)).toEqual([
    { type: 'finishExtra', id: 'speed', easy: false },
  ])
})

for (const done of [true, false])
  test(
    'late posture confirmation ' + (done ? 'finishes' : 'closes') + ' without restarting rest',
    async ({ page }) => {
      await open(page, 'resting')
      const deadline = await page.evaluate(() => {
        const st = window.snapshot!()
        st.moves = [
          {
            id: 'chin_tuck',
            kind: 'POSTURE',
            nameFa: 'چانه عقب، گردن بلند',
            muscles: [],
            tags: [],
            cuesFa: [],
            careful: null,
          },
        ]
        st.active!.restMove = {
          id: 'posture',
          kind: 'POSTURE',
          moveId: 'chin_tuck',
          state: 'OPEN',
          step: 1,
          sets: 1,
          reps: 8,
          seconds: 3,
          restSeconds: null,
          perSide: false,
          loadGrams: null,
          confirmOnly: true,
        }
        window.stage!(st)
        const closed = structuredClone(st)
        closed.active!.restMove = null
        window.scripted = [closed]
        return st.timer
      })
      await button(page, s.resume).tap()
      const strip = page.locator('.posture')
      await expect(strip).toContainText('چانه عقب، گردن بلند')
      await expect(strip).toContainText('انجامش دادی؟')
      await expect(strip).not.toContainText('تکرار')
      await expect(strip.locator('.picture')).toHaveCount(0)
      await strip.getByRole('button', { name: done ? 'انجام شد' : 'امروز نه' }).tap()
      await expect(strip).toHaveCount(0)
      await expect(page.getByRole('timer')).toBeVisible()
      expect(await page.evaluate(() => window.snapshot!().timer)).toEqual(deadline)
      expect(await page.evaluate(() => window.commands)).toEqual([
        done ? { type: 'finishExtra', id: 'posture', easy: false } : { type: 'skipExtra', id: 'posture' },
      ])
    },
  )

test('a refused upload keeps the queue, names the safe copy and offers a retry', async ({ page }) => {
  await open(page, 'offline')
  for (const ready of [false, true]) {
    for (const status of ['ERROR', 'TOO_LARGE'] as const) {
      await page.evaluate(
        ({ status, ready }) => {
          const st = window.snapshot!()
          st.sync = { ...st.sync, ready, status, pending: 6 }
          window.stage!(st)
        },
        { status, ready },
      )
      await expect(page.getByText(w.retrySync)).toBeVisible()
      await button(page, w.retry).tap()
      expect(await page.evaluate(() => window.snapshot!().sync.pending)).toBe(6)
    }
  }
  await page.evaluate(() => {
    const st = window.snapshot!()
    st.sync = { ...st.sync, status: 'SYNCED', pending: 0 }
    window.stage!(st)
  })
  await expect(page.getByText(w.retrySync)).toHaveCount(0)
})

test('a file from an older server or a different snapshot never enables restore', async ({ page }) => {
  await preview(page)
  for (const revision of [null, 'other']) {
    await page.route(
      '**/api/export',
      (route) =>
        route.fulfill({ headers: revision ? { 'X-Restore-Revision': revision } : {}, json: { rows: [] } }),
      { times: 1 },
    )
    await download(page)
    await expect(page.getByText(revision ? w.outdated : w.unverified)).toBeInViewport()
    await expect(page.getByRole('checkbox')).toBeDisabled()
    await expect(button(page, s.backup_confirm_restore_button)).toBeDisabled()
  }
})

test('an expired visit only offers saved sets and a direct return to Today', async ({ page }) => {
  await open(page, 'expired')
  await page.reload()
  await expect(button(page, w.closeVisit)).toBeVisible()
  await page.evaluate(() => {
    const st = window.snapshot!()
    st.active!.startedAt = '2026-12-20T12:00:00Z'
    window.stage!(st)
  })
  await expect(page.getByText('تمرین یکشنبه باز مانده بود.')).toBeVisible()
  await expect(page.locator('.resume,.entry,.posture,[role=timer],.drill')).toHaveCount(0)
  await button(page, w.checkSets).tap()
  await button(page, s.edit_btn).tap()
  await page.getByRole('textbox', { name: s.session_weight_header }).fill('۶')
  await page.evaluate(() => {
    window.scripted = [window.snapshot!()]
  })
  await button(page, s.edit_set_save).tap()
  await expect(page.getByText(s.edit_list_title)).toBeVisible()
  await page.goBack()
  await button(page, w.closeVisit).tap()
  await expect(page.locator('.start')).toBeVisible()
  await expect(page.getByText(s.summary_title)).toHaveCount(0)
  expect(await page.evaluate(() => window.commands)).toEqual([
    expect.objectContaining({ type: 'editSet', loadGrams: 6000 }),
    { type: 'finish' },
  ])
})

test('expiry in a command or a rest notification leaves no path back to lifting', async ({ page }) => {
  await open(page, 'normal')
  await button(page, s.resume).tap()
  await page.evaluate(() => (window.expireOnSave = true))
  await button(page, s.rating_ok).tap()
  await expect(button(page, w.closeVisit)).toBeVisible()
  await expect(page.locator('.entry,.resume,[role=alert]')).toHaveCount(0)
  await button(page, s.home_nav_settings).tap()
  await page.evaluate(() =>
    navigator.serviceWorker.dispatchEvent(new MessageEvent('message', { data: 'open-rest' })),
  )
  await expect(button(page, w.closeVisit)).toBeVisible()
  await expect(button(page, w.checkSets)).toHaveCount(0)
})

test('a dropped restore is explained until dismissed without attempting another restore', async ({
  page,
}) => {
  await open(page)
  await page.evaluate(() => window.stage!({ ...window.snapshot!(), restoreDropped: true }))
  await expect(page.getByText(w.restoreDropped)).toBeVisible()
  await button(page, 'بستن پیام').tap()
  await expect(page.getByText(w.restoreDropped)).toHaveCount(0)
  expect(await page.evaluate(() => window.commands)).toEqual([{ type: 'dismissRestoreNotice' }])
})

test('the supplied picture follows a move through Today, home, history and the rest strip', async ({
  page,
}) => {
  await open(page)
  await page.evaluate(() => {
    const st = window.snapshot!()
    // The picture is deliberately independent of both the name and the step.
    const move = {
      id: 'step',
      kind: 'HOME',
      moveId: 'plank',
      picture: 'side_plank',
      step: 2,
      state: 'OPEN',
      perSide: false,
      sets: 1,
      reps: null,
      seconds: 20,
      restSeconds: null,
      loadGrams: null,
    } as const
    st.moves = [
      { id: 'plank', kind: 'HOME', nameFa: 'پلانک', muscles: [], tags: [], cuesFa: [], careful: null },
    ]
    st.home = { moves: [move], minutes: 2, daysSince: null }
    st.homeHistory = [{ date: '2026-12-19', moves: [{ ...move, state: 'DONE' }] }]
    st.day!.extras = [{ ...move, kind: 'BALANCE' }]
    window.stage!(st)
  })
  const check = async (parent: string) => {
    const img = page.locator(parent + ' img').first()
    await expect(img).toHaveAttribute('src', '/media/moves/side_plank.webp')
    await img.evaluate((node) => (node as HTMLImageElement).decode())
  }
  await check('.home-round')
  await page.locator('.extras summary').tap()
  await check('.extras')
  await page.locator('.home-round').tap()
  await check('.drill')
  await button(page, s.preview_back).tap()
  await button(page, s.home_nav_history).tap()
  await page.locator('.journal details summary').first().tap()
  await check('.journal details')
  await open(page, 'resting')
  await page.evaluate(() => {
    const st = window.snapshot!()
    st.active!.restMove = {
      id: 'pause',
      moveId: 'chin_tuck',
      picture: 'side_plank',
      confirmOnly: false,
      kind: 'POSTURE',
      step: 1,
      state: 'OPEN',
      perSide: false,
      sets: 1,
      reps: 8,
      seconds: 3,
      restSeconds: null,
      loadGrams: null,
    }
    window.stage!(st)
  })
  await button(page, s.resume).tap()
  await check('.posture')
})

test('an expired visit on another device closes without a takeover', async ({ page }) => {
  await open(page, 'expired')
  await page.evaluate(() => {
    const state = window.snapshot!()
    state.sync.otherDeviceActive = true
    window.stage!(state)
  })
  await expect(button(page, w.transfer)).toHaveCount(0)
  await button(page, w.checkSets).tap()
  await button(page, s.edit_btn).tap()
  await expect(button(page, s.edit_set_save)).toBeVisible()
  await page.goBack()
  await expect(page.getByText(s.edit_list_title)).toBeVisible()
  await page.goBack()
  await button(page, w.closeVisit).tap()
  await expect(page.locator('.start')).toBeVisible()
  expect(await page.evaluate(() => window.commands)).toEqual([{ type: 'finish' }])
})

test('a stalled local open offers a retry without erasing saved training', async ({ page }) => {
  await open(page, 'home')
  await page.locator('.start').tap()
  await expect(button(page, s.session_warmup_done)).toBeVisible()
  await page.addInitScript(() => {
    if (sessionStorage.getItem('stalled')) return
    sessionStorage.setItem('stalled', 'yes')
    indexedDB.open = () => new EventTarget() as IDBOpenDBRequest
  })
  await page.clock.install()
  await page.reload()
  await expect(page.getByText(w.loading)).toBeVisible()
  await page.clock.fastForward(8100)
  await button(page, w.retry).tap()
  await expect(button(page, s.resume)).toBeVisible()
})

test('restore waits for a connected tap, then requires a fresh export on a server race', async ({ page, context }) => {
  await preview(page)
  await page.route('**/api/export', (route) =>
    route.fulfill({ headers: { 'X-Restore-Revision': 'demo-1' }, json: { rows: [] } }),
  )
  await download(page)
  const confirm = page.getByRole('checkbox')
  await confirm.check()
  const restore = button(page, s.backup_confirm_restore_button)
  await page.evaluate(async () => { await navigator.serviceWorker.ready })
  await context.setOffline(true)
  await expect.poll(() => page.evaluate(() => navigator.onLine)).toBe(false)
  await restore.tap()
  await expect(page.getByText(w.connection)).toBeInViewport()
  await expect(confirm).toBeChecked()
  await context.setOffline(false)
  await expect.poll(() => page.evaluate(() => navigator.onLine)).toBe(true)
  await page.evaluate(() => {
    window.holdWrite = true
    window.nextFailure = 'NEEDS_CONNECTION'
  })
  expect(await page.evaluate(() => window.commands)).toEqual([])
  await restore.dblclick()
  const waiting = page.locator('button[aria-busy=true]')
  await expect(waiting).toBeDisabled()
  await expect(waiting).toHaveText('در حال انجام…')
  await page.evaluate(() => window.completeWrite!())
  await expect(page.getByText(w.connection)).toBeInViewport()
  await expect(confirm).toBeChecked()
  expect(await page.evaluate(() => window.commands)).toEqual([
    { type: 'restore', confirmed: true, exportedRevision: 'demo-1' },
  ])
  await page.evaluate(() => (window.nextFailure = 'EXPORT_OUTDATED'))
  await restore.tap()
  await expect(page.getByText(w.outdated)).toBeInViewport()
  await expect(restore).toBeDisabled()
  await expect(confirm).not.toBeChecked()
  await page.evaluate(() => window.stage!({ ...window.snapshot!(), restoreNeedsExport: false }))
  await download(page)
  await expect(restore).toBeDisabled()
  await confirm.check()
  await restore.tap()
  await expect(page.getByText(s.backup_restore_success_title, { exact: false })).toBeVisible()
})

test('a remote expired visit dispatches only the local pain stop offline and keeps both drafts', async ({
  page, context,
}) => {
  await open(page, 'expired')
  await page.evaluate(() => {
    const st = window.snapshot!()
    st.sync.otherDeviceActive = true
    window.stage!(st)
  })
  await page.evaluate(async () => { await navigator.serviceWorker.ready })
  await context.setOffline(true)
  await expect.poll(() => page.evaluate(() => navigator.onLine)).toBe(false)
  const note = page.getByText(w.connection)
  await button(page, w.closeVisit).tap()
  await expect(note).toBeInViewport()
  await button(page, w.checkSets).tap()
  await button(page, s.edit_btn).tap()
  const dialog = page.getByRole('dialog')
  const load = dialog.getByRole('textbox', { name: s.session_weight_header })
  await load.fill('۶')
  await button(page, s.edit_set_save).tap()
  await expect(dialog.locator('.primary + .connection-note')).toBeInViewport()
  await expect(load).toHaveValue('۶')
  await button(page, s.edit_set_delete).tap()
  await button(page, s.edit_set_delete).tap()
  await expect(dialog.locator('.red + .connection-note')).toBeInViewport()
  await button(page, s.pain_button).tap()
  await button(page, s.area_knee).tap()
  await dialog.locator('textarea').fill('نمونه')
  expect(await page.evaluate(() => window.commands)).toEqual([])
  await page.evaluate(() => (window.nextFailure = 'PAIN_UNCONFIRMED'))
  await button(page, 'ثبت درد').tap()
  await expect(dialog.getByRole('alert')).toHaveText(w.painUnconfirmed)
  await expect(dialog.getByText(w.painUnconfirmed)).toBeInViewport()
  await context.setOffline(false)
  await expect.poll(() => page.evaluate(() => navigator.onLine)).toBe(true)
  await expect(dialog.locator('textarea')).toHaveValue('نمونه')
  await expect(button(page, s.area_knee)).toHaveAttribute('aria-pressed', 'true')
  const correction = { type: 'editSet', setId: 1, rating: 'PAIN', area: 'KNEE', noteFa: 'نمونه' }
  expect(await page.evaluate(() => window.commands)).toEqual([correction])
  await page.evaluate(() => (window.nextFailure = 'NEEDS_CONNECTION'))
  await button(page, 'ثبت درد').tap()
  await expect(dialog.getByText(w.connection)).toBeInViewport()
  await expect(dialog.locator('textarea')).toHaveValue('نمونه')
  expect(await page.evaluate(() => window.commands)).toEqual([correction, correction])
})
