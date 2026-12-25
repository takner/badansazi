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
  await page.evaluate((cause) => { window.nextFailure = cause }, cause)
  await action.tap()
  await expect(page.getByRole('alert').filter({ hasText: text }).last()).toBeInViewport({ ratio: 1 })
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
