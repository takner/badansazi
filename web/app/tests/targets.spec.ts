import { expect, test, type Page } from '@playwright/test'
import s from '../src/generated/strings'
import { w } from '../src/web'
import type { Extra } from '../src/core/contract'
import type { Scenario } from '../src/core/fake'

// Measure the actual hit boxes, including controls below the fold and disabled
// choices. Closed dialogs/details have no layout until explicitly opened.
async function measure(page: Page, screen: string) {
  const result = await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise(requestAnimationFrame)
    const controls = Array.from(
      document.querySelectorAll<HTMLElement>(
        'button,a,[role=button],[role=switch],summary,label:has(input[type=checkbox]),label.file',
      ),
    ).filter((e) => e.getClientRects().length && getComputedStyle(e).visibility === 'visible')
    return {
      count: controls.length,
      small: controls.flatMap((e) => {
        const { height } = e.getBoundingClientRect()
        return height >= 48 ? [] : [{ height, control: e.outerHTML.slice(0, 140) }]
      }),
    }
  })
  expect(result.count, screen).toBeGreaterThan(0)
  expect.soft(result.small, screen).toEqual([])
}
const move: Extra = {
  id: 'test',
  kind: 'BALANCE',
  moveId: 'single_leg_stand',
  step: 1,
  seconds: 20,
  sets: 1,
  loadGrams: null,
  perSide: true,
  reps: null,
  restSeconds: null,
  state: 'OPEN',
}
for (const [width, height] of [
  [360, 800],
  [412, 915],
])
  for (const scale of [100, 130]) {
    test(
      '48 px controls across screens at ' + width + ' × ' + height + ', ' + scale + '%',
      async ({ page }) => {
        test.setTimeout(90000)
        page.setDefaultTimeout(10000)
        await page.setViewportSize({ width, height })
        await page.addInitScript(
          (scale) =>
            document.addEventListener(
              'DOMContentLoaded',
              () => (document.documentElement.style.fontSize = scale + '%'),
            ),
          scale,
        )
        const check = (name: string) => measure(page, name)
        const click = async (name: string) => page.getByRole('button', { name, exact: true }).first().tap()
        const tap = async (selector: string) => page.locator(selector).first().tap()
        const nav = async (i: number) => page.locator('nav button').nth(i).tap()
        const close = async () => tap('dialog button')
        const reset = () =>
          page.evaluate(
            () =>
              new Promise<void>((resolve) => {
                indexedDB.deleteDatabase('body-demo-v1').onsuccess = () => resolve()
              }),
          )
        async function scene(name: Scenario) {
          await page.goto('/?scene=' + name)
          await page.waitForSelector('.shell')
          await check(name)
        }
        await scene('home')
        const screened = await page.evaluate(() => window.snapshot!())
        await page.evaluate((m) => {
          const state = window.snapshot!()
          state.day!.extras = [m]
          state.home = { daysSince: null, minutes: 5, moves: [{ ...m, kind: 'HOME' }] }
          state.homeHistory = [{ date: '2026-12-01', moves: [{ ...m, kind: 'HOME', state: 'DONE' }] }]
          window.stage!(state)
        }, move)
        await tap('.extras summary')
        await check('optional plan')
        await tap('.visits .focus')
        await check('day type')
        await close()
        await tap('.home-round')
        await expect(page.locator('.drill .video')).toHaveText(w.searchVideo)
        await check('home round')
        await tap('.return')
        await tap('.add')
        await check('add muscle')
        await tap('dialog .muscle-list button')
        await check('choose exercise')
        await close()
        await close()
        await tap('.info')
        await check('instructions')
        await tap('.return')
        await click(w.catalog)
        await check('catalog')
        await tap('.return')
        await nav(1)
        await check('muscles')
        await tap('.muscle-list button')
        await check('priority and parts')
        await close()
        await tap('.segments button:last-child')
        await check('recent training')
        await tap('.atlas .subtle')
        await check('reset')
        await close()
        await nav(2)
        await tap('.journal summary')
        await check('history and home log')
        await tap('.history')
        await check('visit details')
        await click(s.pain_button)
        await check('pain correction')
        await close()
        await click(s.summary_back_history)
        await nav(3)
        await check('settings')
        for (const title of [
          s.onb_profile_title,
          s.onb_style_title,
          s.settings_item_health_title,
          s.settings_item_equipment_title,
        ]) {
          await click(title)
          await check(title)
          if (title === s.settings_item_health_title) {
            await click(s.health_tab_questionnaire)
            await check('questionnaire')
          }
          if (title === s.settings_item_equipment_title) {
            await tap('.adjust')
            await check('load steps')
          }
          await tap('.return')
        }
        for (const title of [w.logout, w.eraseLocal, w.erase]) {
          await click(title)
          await check(title)
          await close()
        }
        await click(s.settings_item_backup_title)
        await check('backup')
        await page.getByLabel(s.backup_pick_file_button).setInputFiles({
          name: 'demo.bsbak',
          mimeType: 'application/octet-stream',
          buffer: Buffer.from('fixture'),
        })
        await page.getByLabel(s.backup_restore_password_label).fill('fixture')
        await click(s.backup_inspect_button)
        await page.getByRole('checkbox').waitFor()
        await check('restore')
        await reset()
        for (const name of [
          'redFlags',
          'needsLimits',
          'neverSynced',
          'otherDevice',
          'loginExpired',
          'offline',
        ] as const)
          await scene(name)
        await page.evaluate(() => {
          const state = window.snapshot!()
          state.sync = { ...state.sync, status: 'SCHEMA_CONFLICT', pending: 0 }
          window.stage!(state)
        })
        await page.getByText(w.reopen).waitFor()
        await check('update')
        for (const name of ['pain', 'cluster', 'unavailable', 'warmup', 'normal'] as const) {
          await scene(name)
          await click(s.resume)
          await check('session ' + name)
        }
        await page.evaluate(async () => {
          const st = window.snapshot!()
          const e = (await (await fetch('/catalog.json')).json()).exercises[0]
          st.catalog.demo.exercise.youtube = { type: 'Verified', videoId: e.youtubeVideoId }
          window.stage!(st)
        })
        await page.route(/^https:/, (route) => route.fulfill({ body: '' }))
        await tap('.stage')
        await click(w.video)
        await page.getByRole('link', { name: s.youtube_open_external }).waitFor()
        await check('video and external link')
        await close()
        await tap('.return')
        await page.evaluate(() => {
          window.alternatives = ['sample_0_1']
        })
        for (const action of [s.pain_button, s.session_swap_btn, s.session_skip_btn]) {
          await click(action)
          await page.locator('dialog').waitFor()
          await check(action)
          await close()
        }
        for (const kind of ['BALANCE', 'SPEED', 'STRETCH'] as const) {
          await page.evaluate(
            ({ move, kind }) => {
              const st = window.snapshot!()
              st.active!.extras = [{ ...move, kind }]
              if (kind === 'STRETCH') st.active!.position = null
              window.stage!(st)
            },
            { move, kind },
          )
          await page.locator('.drill').waitFor()
          await expect(page.locator('.drill .video')).toHaveText(w.searchVideo)
          await check(kind)
        }
        await scene('normal')
        await click(s.resume)
        await page.evaluate(() => (window.failSave = true))
        await click(s.rating_ok)
        await page.getByRole('alert').waitFor()
        await check('save failure')
        await page.evaluate(() => (window.failSave = false))
        await click(s.rating_ok)
        await page.locator('.saved').waitFor()
        expect(
          await page.evaluate(() => {
            const a = document.querySelector('.saved')!.getBoundingClientRect()
            const b = document.querySelector('[role=timer]')!.getBoundingClientRect()
            return a.left >= b.right || b.left >= a.right || a.top >= b.bottom || b.top >= a.bottom
          }),
        ).toBe(true)
        await check('rest')
        await page.evaluate((m) => {
          const st = window.snapshot!()
          st.active!.restMove = { ...m, kind: 'POSTURE', confirmOnly: false }
          window.stage!(st)
        }, move)
        await page.locator('.posture').waitFor()
        await expect(page.locator('.posture .video')).toHaveText(w.searchVideo)
        await check('rest with posture')
        const posture = page.locator('.posture')
        const before = await posture.boundingBox()
        await page.evaluate(() => {
          const st = window.snapshot!()
          st.active!.restMove!.confirmOnly = true
          window.stage!(st)
        })
        await expect(posture).toContainText('انجامش دادی؟')
        await expect(posture.locator('.picture')).toHaveCount(0)
        expect(await posture.boundingBox()).toEqual(before)
        await check('posture confirmation')
        for (const action of [s.timer_edit_last, s.session_history_btn, s.session_finish_btn]) {
          await click(action)
          await page.locator('dialog').waitFor()
          await check(action)
          if (action !== s.session_finish_btn) await close()
        }
        await click(s.finish_session_confirm)
        await page.getByText(s.summary_details_title).waitFor()
        await check('summary')
        await reset()
        await scene('expired')
        await page.evaluate(() => window.stage!({ ...window.snapshot!(), restoreDropped: true }))
        await check('expired visit and restore notice')
        await click(w.checkSets)
        await check('expired visit sets')
        await click(s.edit_btn)
        await check('expired visit edit')
        await reset()
        await scene('new')
        await page.getByRole('checkbox').check()
        await click(s.onb_disclaimer_accept)
        await check('onboard profile')
        await click(s.onb_next)
        await check('onboard health')
        await click(s.health_mark_remaining_no)
        await click(s.health_mark_remaining_no)
        for (const key of ['relatedSurgery', 'currentPain'])
          await page
            .locator('#' + key)
            .getByText(s.health_answer_no, { exact: true })
            .tap()
        await click(s.onb_health_save_continue)
        await page.waitForSelector('.setup.equipment')
        await check('onboard equipment before screening clears')
        await page.evaluate((st) => {
          st.onboarding.currentStep = 'EQUIPMENT'
          window.stage!(st)
        }, screened)
        await page.getByText(s.equip_save_changes).waitFor()
        await check('onboard equipment')
        await click(s.equip_save_changes)
        await page.waitForSelector('.setup.training_style')
        await check('onboard style')
        await page.evaluate(() => localStorage.setItem('owner', 'signed-out'))
        await page.goto('/')
        await page.waitForSelector('.login')
        await check('login')
        await page.route('**/api/login', (r) => r.fulfill({ status: 503, json: { error: 'not_set_up' } }))
        await page.getByLabel(w.password).fill('fixture')
        await click(w.login)
        await page.getByText('اولین رمز عبور').waitFor()
        await check('first password')
      },
    )
  }
