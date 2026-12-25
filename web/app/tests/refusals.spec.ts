import { expect, test, type Locator, type Page } from '@playwright/test'
import { join } from 'node:path'
import type { Scenario } from '../src/core/fake'
import s from '../src/generated/strings'
import { w } from '../src/web'

const button = (root: Page | Locator, name: string) => root.getByRole('button', { name, exact: true })
async function open(page: Page, scene: Scenario = 'home') {
  await page.goto('/?scene=' + scene)
  await page.locator('.shell').waitFor()
  await page.evaluate(() => document.fonts.ready)
}
async function refuse(page: Page, action: Locator, cause: Window['nextFailure'] = 'NEEDS_CONNECTION', text = w.connection) {
  await expect(action).toBeEnabled()
  await page.evaluate((cause) => { window.nextFailure = cause }, cause)
  await action.tap()
  await expect(page.getByRole('alert')).toContainText(text)
  await expect(page.getByRole('alert')).toBeInViewport({ ratio: 1 })
  expect(await page.evaluate(() => window.nextFailure)).toBeUndefined()
  await expect(action).toBeInViewport({ ratio: 1 })
  await expect(action).toBeEnabled()
}
async function answers(page: Page) {
  await button(page, s.health_mark_remaining_no).first().tap()
  await button(page, s.health_mark_remaining_no).tap()
  await button(page.locator('#relatedSurgery'), s.health_answer_no).tap()
  const yes = button(page.locator('#currentPain'), s.health_answer_yes)
  await yes.tap()
  return yes
}

test.use({ viewport: { width: 360, height: 640 } })
test.beforeEach(async ({ page }) => {
  await page.addInitScript(() =>
    document.addEventListener('DOMContentLoaded', () => (document.documentElement.style.fontSize = '130%')),
  )
})
for (const theme of ['light', 'dark'] as const) {
  test('pain stays modal until retry succeeds in ' + theme, async ({ page }) => {
    await page.emulateMedia({ colorScheme: theme })
    await open(page, 'normal')
    await button(page, s.resume).tap()
    await button(page, s.pain_button).tap()
    await button(page, s.area_knee).tap()
    const note = page.locator('dialog textarea')
    await note.fill('نمونه')
    const stop = button(page, s.pain_sheet_submit)
    await refuse(page, stop, 'throw', w.storage)
    await refuse(page, stop)
    await expect(note).toHaveValue('نمونه')
    await expect(button(page, s.area_knee)).toHaveAttribute('aria-pressed', 'true')
    await expect(page.locator('.ratings,[role=timer]')).toHaveCount(0)
    if (process.env.SHOTS) await page.screenshot({ path: join(process.env.SHOTS, 'refused-pain-' + theme + '.png') })
    await stop.tap()
    await expect(page.getByText(s.sub_sheet_empty)).toBeVisible()
    const calls = await page.evaluate(() => window.commands)
    expect(calls[0]).toMatchObject({ type: 'reportPain', area: 'KNEE', noteFa: 'نمونه' })
    expect(calls).toEqual([calls[0], calls[0], calls[0]])
  })

  test('health answers survive refusal and retry in ' + theme, async ({ page }) => {
    await page.emulateMedia({ colorScheme: theme })
    await open(page)
    await button(page, s.home_nav_settings).tap()
    await button(page, s.settings_item_health_title).tap()
    await button(page, s.health_tab_questionnaire).tap()
    const yes = await answers(page)
    const save = button(page, s.onb_health_save_continue)
    await refuse(page, save)
    await expect(yes).toHaveAttribute('aria-pressed', 'true')
    if (process.env.SHOTS) await page.screenshot({ path: join(process.env.SHOTS, 'refused-health-' + theme + '.png') })
    await save.tap()
    await expect(page.locator('main.settings')).toBeVisible()
    const calls = await page.evaluate(() => window.commands)
    expect(calls[0]).toMatchObject({ type: 'updateHealth', answers: { currentPain: 'YES' } })
    expect(calls).toEqual([calls[0], calls[0]])
  })
}

for (const colorScheme of ['light', 'dark'] as const) test.describe(colorScheme, () => {
  test.use({ colorScheme })

  test('each setup step keeps its own inputs', async ({ page }) => {
    await open(page)
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.onboarding.currentStep = 'DISCLAIMER'
      st.onboarding.disclaimer = null
      window.stage!(st)
    })
    await page.getByRole('checkbox').check()
    await refuse(page, button(page, s.onb_disclaimer_accept))
    await expect(page.getByRole('checkbox')).toBeChecked()
    await button(page, s.onb_disclaimer_accept).tap()
    const age = page.getByRole('textbox', { name: s.onb_age_label })
    await age.fill('۳۳')
    await refuse(page, button(page, s.onb_next))
    await expect(age).toHaveValue('۳۳')
    await button(page, s.onb_next).tap()
    const yes = await answers(page)
    await refuse(page, button(page, s.onb_health_save_continue))
    await expect(yes).toHaveAttribute('aria-pressed', 'true')
    await button(page, s.onb_health_save_continue).tap()
    await button(page, s.load_both_hands).tap()
    await refuse(page, button(page, s.equip_save_changes))
    await expect(button(page, s.load_both_hands)).toHaveAttribute('aria-pressed', 'true')
    await button(page, s.equip_save_changes).tap()
    await page.getByRole('switch').tap()
    await refuse(page, button(page, w.saveToday))
    await expect(page.getByRole('switch')).toHaveAttribute('aria-checked', 'false')
    await button(page, w.saveToday).tap()
    await expect(page.locator('.start')).toBeVisible()
  })

  test('profile, style and an existing gym do not return to settings on refusal', async ({ page }) => {
    await open(page, 'normal')
    await button(page, s.home_nav_settings).tap()
    const save = button(page, 'ذخیرهٔ تغییرات')
    await button(page, s.onb_profile_title).tap()
    const age = page.getByRole('textbox', { name: s.onb_age_label })
    await age.fill('۳۳')
    await refuse(page, save)
    await expect(age).toHaveValue('۳۳')
    await save.tap()
    await button(page, s.onb_style_title).tap()
    await page.getByRole('switch').tap()
    await refuse(page, save)
    await expect(page.getByRole('switch')).toHaveAttribute('aria-checked', 'false')
    await save.tap()
    await button(page, s.settings_item_equipment_title).tap()
    await button(page, s.load_both_hands).tap()
    await refuse(page, button(page, s.equip_save_changes))
    await expect(button(page, s.load_both_hands)).toHaveAttribute('aria-pressed', 'true')
  })

  test('new equipment, limits and specialist note remain editable', async ({ page }) => {
    await open(page)
    await button(page, s.home_nav_equipment).tap()
    const station = page.getByRole('switch', { name: 'الپتیکال' })
    await station.tap()
    await refuse(page, button(page, s.equip_save_changes), 'throw', w.storage)
    await expect(station).toHaveAttribute('aria-checked', 'false')
    await button(page, s.equip_save_changes).tap()
    await button(page, s.home_nav_health).tap()
    await button(page, s.limits_source_specialist).tap()
    await page.locator('.limit').first().tap()
    await page.locator('textarea').fill('نمونه')
    await refuse(page, button(page, s.limits_save), 'SAVE_FAILED', s.storage_fail_health)
    await expect(page.locator('textarea')).toHaveValue('نمونه')
    await expect(page.locator('.limit').first()).toHaveAttribute('aria-pressed', 'true')
    await button(page, s.limits_save).tap()
    await expect(page.locator('.home')).toBeVisible()
  })

  test('clearance, takeover and restore notice do not clear on refusal', async ({ page }) => {
    await open(page, 'redFlags')
    await refuse(page, button(page, s.gate_blocked_confirm_clearance))
    await expect(page.locator('.start')).toHaveCount(0)
    await open(page, 'otherDevice')
    await refuse(page, button(page, w.transfer))
    await expect(button(page, s.resume)).toHaveCount(0)
    await page.evaluate(() => window.stage!({ ...window.snapshot!(), restoreDropped: true }))
    await refuse(page, button(page, 'بستن پیام'))
    await expect(page.getByText(w.restoreDropped)).toBeVisible()
  })

  test('start, same-day confirmation and focus picker retain their actions', async ({ page }) => {
    await open(page)
    await refuse(page, page.locator('.start'))
    await refuse(page, page.locator('.shorter'))
    await expect(page.locator('.shorter')).toHaveAttribute('aria-checked', 'false')
    await page.locator('.focus').tap()
    const focus = button(page, 'زانو و کمر')
    await refuse(page, focus, 'INVALID_INPUT', 'این انتخاب جا نشد')
    await focus.tap()
    await expect(page.locator('.focus')).toContainText('زانو و کمر')
    await page.evaluate(() => { window.confirmSameDay = true })
    await page.locator('.start').tap()
    await refuse(page, button(page, s.second_session_confirm))
    await button(page, s.second_session_confirm).tap()
    await expect(page.locator('.entry')).toBeVisible()
  })

  test('muscle edits, reset and day picks keep the committed selection', async ({ page }) => {
    await open(page)
    const pick = page.locator('.pick').first()
    await refuse(page, pick)
    await expect(pick).toHaveAttribute('aria-pressed', 'true')
    await page.locator('.group-title button').first().tap()
    await refuse(page, button(page, 'از تمرین امروز بردار'))
    await refuse(page, page.locator('[data-add]').first())
    await refuse(page, button(page, 'اولویت ۲'))
    await expect(button(page, 'اولویت ۱')).toHaveAttribute('aria-pressed', 'true')
    await refuse(page, button(page, 'خاموش'))
    await button(page, s.keypad_close).tap()
    await button(page, 'عضلات').tap()
    await button(page, 'برگشت به پیش‌فرض').tap()
    await refuse(page, button(page.locator('dialog'), 'برگشت به پیش‌فرض'))
  })

  test('deload and both pain follow-ups stay unanswered', async ({ page }) => {
    await open(page)
    await page.evaluate(() => {
      const state = window.snapshot!()
      const plan = state.day!.preview
      plan.deloadOffer = { afterSessionId: 1, cause: 'TRAINING_WEEKS' }
      plan.painFollowUps = [
        { slotOrder: 0, exerciseId: 'demo', kind: 'ASK_IF_STILL_IN_PAIN' },
        { slotOrder: 1, exerciseId: 'sample_0_1', kind: 'DISCUSS_REPEATED_PAIN_WITH_CLINICIAN' },
      ]
      window.stage!(state)
    })
    await refuse(page, button(page, s.deload_accept), 'STALE_OFFER', s.choice_failed)
    await refuse(page, button(page, s.pain_followup_yes))
    await refuse(page, button(page, s.pain_followup_reactivate))
  })

  for (const scene of ['warmup', 'normal', 'cluster'] as const) {
    test(scene + ' refusal preserves reps and does not start rest', async ({ page }) => {
      await open(page, scene)
      await button(page, s.resume).tap()
      const reps = page.locator('.fields input').last()
      await reps.fill('۳')
      await refuse(page, button(page, scene === 'warmup' ? s.session_warmup_done : s.rating_ok))
      await expect(reps).toHaveValue('۳')
      await expect(page.getByRole('timer')).toHaveCount(0)
      await expect(page.getByText(w.saved)).toHaveCount(0)
    })
  }

  test('rest, undo, load step, edit, delete and finish can be retried', async ({ page }) => {
    await open(page, 'resting')
    await button(page, s.resume).tap()
    await refuse(page, button(page, s.timer_plus_30))
    await refuse(page, button(page, s.timer_skip))
    await refuse(page, button(page, s.timer_undo_last))
    await button(page, s.timer_edit_last).tap()
    const dialog = page.locator('dialog')
    const load = dialog.getByRole('textbox', { name: s.session_weight_header })
    await load.fill('۶')
    await refuse(page, button(dialog, s.cd_increase_weight))
    await button(dialog, s.rating_hard).tap()
    await refuse(page, button(dialog, s.edit_set_save), 'INVALID_LOAD', s.log_fail_invalid_load)
    await expect(load).toHaveValue('۶')
    await button(dialog, s.edit_set_delete).tap()
    await refuse(page, button(dialog, s.edit_set_delete))
    await expect(load).toHaveValue('۶')
    await expect(button(dialog, s.rating_hard)).toHaveAttribute('aria-pressed', 'true')
    await button(dialog, s.keypad_close).tap()
    await button(page, s.session_finish_btn).tap()
    await refuse(page, button(page, s.finish_session_confirm), 'SAVE_FAILED', s.storage_fail_finish)
  })

  test('drop choice, substitutes, swap and skip keep the current lift', async ({ page }) => {
    await open(page, 'normal')
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.active!.target!.dropQuestion = {
        keep: { loadGrams: 5000, reps: 5, sets: 2 },
        lighter: { loadGrams: 4000, reps: 6, sets: 2 },
      }
      window.alternatives = ['sample_0_1']
      window.stage!(st)
    })
    await button(page, s.resume).tap()
    await refuse(page, page.getByRole('button', { name: new RegExp(s.drop_keep_title) }))
    await refuse(page, button(page, s.session_swap_btn))
    await button(page, s.session_swap_btn).tap()
    await refuse(page, button(page, s.sub_sheet_select))
    await button(page, s.sub_sheet_skip_slot).tap()
    await refuse(page, button(page, s.skip_slot_confirm_yes))
    await expect(page.locator('.name')).toHaveText('حرکت نمونه')
  })

  test('expired and historical pain corrections keep the area and note', async ({ page }) => {
    await open(page, 'expired')
    await refuse(page, button(page, w.closeVisit))
    await button(page, w.checkSets).tap()
    await button(page, s.edit_btn).tap()
    for (const history of [false, true]) {
      if (history) {
        await open(page)
        await button(page, s.home_nav_history).tap()
        await page.locator('.history').tap()
      }
      await button(page, s.pain_button).tap()
      await button(page, s.area_elbow).tap()
      await page.locator('dialog textarea').fill('نمونه')
      await refuse(page, button(page, 'ثبت درد'), 'SAVE_FAILED', s.storage_fail_pain)
      await expect(page.locator('dialog textarea')).toHaveValue('نمونه')
      await expect(button(page, s.area_elbow)).toHaveAttribute('aria-pressed', 'true')
    }
  })

  test('expiry keeps rejected set values visible even after the target disappears', async ({ page }) => {
    await open(page, 'normal')
    await button(page, s.resume).tap()
    await page.locator('.fields input').first().fill('۶')
    await page.locator('.fields input').last().fill('۸')
    await page.evaluate(() => { window.expireOnSave = true })
    await button(page, s.rating_ok).tap()
    const notice = page.locator('.expired-visit [role=status]')
    await expect(notice).toContainText(w.visitExpired)
    await expect(notice).toContainText(/ست ثبت نشد.*۶.*۸ تکرار.*مناسب/)
    await expect(page.locator('.ratings,.entry,.resume')).toHaveCount(0)
  })

  test('expiry during pain entry retains the note and locks lifting', async ({ page }) => {
    await open(page, 'normal')
    await button(page, s.resume).tap()
    await button(page, s.pain_button).tap()
    await page.locator('dialog textarea').fill('نمونه')
    await refuse(page, button(page, s.pain_sheet_submit), 'VISIT_EXPIRED', w.visitExpired)
    await expect(page.locator('dialog textarea')).toHaveValue('نمونه')
    await button(page, s.keypad_close).tap()
    await expect(page.locator('.ratings,.entry,.resume')).toHaveCount(0)
    await expect(button(page, w.closeVisit)).toBeVisible()
  })

  test('backup retains the file, password, preview and valid confirmation', async ({ page }) => {
    await open(page)
    await button(page, s.home_nav_settings).tap()
    await button(page, s.settings_item_backup_title).tap()
    const file = page.getByLabel(s.backup_pick_file_button)
    await file.setInputFiles({ name: 'demo.bsbak', mimeType: 'application/octet-stream', buffer: Buffer.from('fixture') })
    const password = page.getByLabel(s.backup_restore_password_label)
    await password.fill('fixture')
    const inspect = button(page, s.backup_inspect_button)
    await refuse(page, inspect, 'WRONG_PASSWORD', s.backup_fail_wrong_password)
    await expect(password).toHaveValue('fixture')
    await expect(file).toHaveValue(/demo\.bsbak$/)
    await inspect.tap()
    await refuse(page, button(page, s.cancel))
    await page.route('**/api/export', r => r.fulfill({ headers: { 'X-Restore-Revision': 'demo-1' }, json: {} }))
    await Promise.all([page.waitForEvent('download'), button(page, w.export).tap()])
    await page.getByRole('checkbox').check()
    await refuse(page, button(page, s.backup_confirm_restore_button), 'throw', w.storage)
    await expect(page.getByRole('checkbox')).toBeChecked()
    await expect(page.getByText(s.backup_restore_success_title)).toHaveCount(0)
    await page.evaluate(() => window.stage!({
      ...window.snapshot!(), restorePending: true, importPreview: null,
    }))
    await expect(page.getByText(s.backup_preview_title)).toBeVisible()
    await expect(page.getByRole('checkbox')).toBeChecked()
    await refuse(page, button(page, w.retry), 'SYNC_FAILED', w.syncLabels.ERROR)
    expect(await page.evaluate(() => window.commands.at(-1))).toEqual({ type: 'sync' })
  })

  test('home ease, extras preference and sync retry stay on their screen', async ({ page }) => {
    await open(page)
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.home = { minutes: 5, daysSince: null, moves: [{
        id: 'first', kind: 'HOME', moveId: 'demo', state: 'OPEN', step: 1, sets: 1, perSide: false,
        reps: 2, seconds: null, loadGrams: null, restSeconds: null,
      }] }
      window.stage!(st)
    })
    await page.locator('.home-round').tap()
    const easy = page.getByRole('switch', { name: 'راحت بود' })
    await easy.tap()
    await refuse(page, button(page, 'انجام شد'))
    await refuse(page, button(page, 'امروز نه'))
    await expect(easy).toHaveAttribute('aria-checked', 'true')
    await button(page, s.preview_back).tap()
    await button(page, s.home_nav_settings).tap()
    const balance = page.getByRole('switch', { name: 'تعادل' })
    await refuse(page, balance)
    await expect(balance).toHaveAttribute('aria-checked', 'true')
    await refuse(page, button(page, w.sync), 'SYNC_FAILED', w.syncLabels.ERROR)
  })

  test('refusal midway through a block stops at that move', async ({ page }) => {
    await open(page, 'normal')
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.active!.extras = ['first', 'second', 'third'].map(id => ({
        id, kind: 'STRETCH', moveId: 'demo', state: 'OPEN', step: 1, sets: 1, perSide: false,
        reps: 2, seconds: null, loadGrams: null, restSeconds: null,
      }))
      window.stage!(st)
      const next = structuredClone(st)
      next.active!.extras[0].state = 'SKIPPED'
      window.scripted = [next]
      window.refuseExtra = 'second'
    })
    await button(page, s.resume).tap()
    const skip = button(page, 'امروز نه')
    await skip.tap()
    await expect(page.getByText(w.connection)).toBeInViewport({ ratio: 1 })
    await expect(skip).toBeInViewport({ ratio: 1 })
    expect(await page.evaluate(() => window.commands)).toEqual([
      { type: 'skipExtra', id: 'first' }, { type: 'skipExtra', id: 'second' },
    ])
  })

  test('account errors retain credentials in the same form', async ({ page }) => {
    await page.route('**/api/me', r => r.fulfill({ json: { authenticated: false } }))
    await page.route('**/api/login', r => r.fulfill({ status: 401 }))
    await page.goto('/')
    await page.getByLabel(w.password).fill('fixture')
    await button(page, w.login).tap()
    await expect(page.getByText(w.invalid)).toBeInViewport({ ratio: 1 })
    await expect(page.getByLabel(w.password)).toHaveValue('fixture')
    await page.route('**/api/login', r => r.fulfill({ json: {} }))
    await page.evaluate(() => {
      const original = IDBFactory.prototype.open
      IDBFactory.prototype.open = () => {
        IDBFactory.prototype.open = original
        throw new DOMException('', 'SecurityError')
      }
    })
    await button(page, w.login).tap()
    await expect(page.getByText(w.storage)).toBeInViewport({ ratio: 1 })
    await expect(button(page, w.login)).toBeInViewport({ ratio: 1 })
    await expect(page.getByLabel(w.password)).toHaveValue('fixture')
    await button(page, w.login).tap()
    await button(page, s.home_nav_settings).tap()
    await page.route('**/api/erase', r => r.fulfill({ status: 403 }))
    await page.route('**/api/logout', r => r.abort())
    for (const action of [w.erase, w.logout]) {
      await button(page, action).tap()
      const dialog = page.locator('dialog')
      if (action === w.erase) await dialog.getByLabel(w.password).fill('fixture')
      const submit = button(dialog, action)
      await submit.tap()
      await expect(dialog.getByRole('alert')).toBeInViewport({ ratio: 1 })
      await expect(submit).toBeInViewport({ ratio: 1 })
      if (action === w.erase) await expect(dialog.getByLabel(w.password)).toHaveValue('fixture')
      await button(dialog, s.keypad_close).tap()
    }
  })

  test('renewal stays at login until the authenticated sync succeeds', async ({ page }) => {
    await open(page, 'loginExpired')
    await page.route('**/api/login', r => r.fulfill({ json: {} }))
    await page.getByText(w.expired, { exact: false }).tap()
    await page.getByLabel(w.password).fill('fixture')
    await refuse(page, button(page, w.login), 'SYNC_FAILED', w.syncLabels.ERROR)
    await expect(page.getByLabel(w.password)).toHaveValue('fixture')
    await button(page, w.login).tap()
    await expect(button(page, s.resume)).toBeVisible()
  })

  test('a cluster part and a posture choice keep the same position', async ({ page }) => {
    await open(page, 'cluster')
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.active!.position!.clusterPart = 0
      st.active!.pendingClusterReps = []
      window.stage!(st)
    })
    await button(page, s.resume).tap()
    await refuse(page, page.locator('footer .primary'))
    expect(await page.evaluate(() => window.commands.at(-1)?.type)).toBe('logClusterPart')
    await open(page, 'resting')
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.active!.restMove = {
        confirmOnly: true, id: 'pause', kind: 'POSTURE', moveId: 'demo', state: 'OPEN', step: 1,
        sets: 1, perSide: false, seconds: 20, reps: null, restSeconds: null, loadGrams: null,
      }
      window.stage!(st)
    })
    await button(page, s.resume).tap()
    await refuse(page, button(page, 'انجام شد'))
    await expect(page.getByRole('timer')).toBeVisible()
  })

  test('automatic replacement lookup has an explicit retry', async ({ page }) => {
    await open(page, 'unavailable')
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.active!.currentSlot!.exercise.careful = 'LOADED_BACK'
      window.stage!(st)
      window.alternatives = ['sample_0_1']
      window.nextFailure = 'NEEDS_CONNECTION'
    })
    await button(page, s.resume).tap()
    await expect(page.getByRole('alert')).toHaveText(w.connection)
    await expect(button(page, w.retry)).toBeInViewport({ ratio: 1 })
    await button(page, w.retry).tap()
    await refuse(page, button(page, 'جایگزین کن'))
    await expect(page.locator('.replacement')).toBeVisible()
  })
})
