import { expect, test, type Page } from '@playwright/test'
import s from '../src/generated/strings'
import { w } from '../src/web'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const weight = (page: Page) => page.getByRole('textbox', { name: s.session_weight_header })

for (const scene of ['warmup', 'normal']) {
  const warmup = scene === 'warmup'
  const save = warmup ? s.session_warmup_done : s.rating_ok
  test('first ' + scene + ' load can be logged without typing and adjusted by equipment steps', async ({ page }) => {
    await page.goto('/?scene=' + scene)
    await button(page, s.resume).tap()
    await page.evaluate(() => {
      const state = window.snapshot!()
      state.history = []
      state.active!.target!.reason.code = 'START_ESTIMATE'
      window.stage!(state)
      window.loadSteps = [6000, 5500, 5000]
      const next = structuredClone(state)
      next.active!.position!.setIndex++
      next.active!.target!.reason.code = 'PREVIOUS_SET_THIS_SESSION'
      next.active!.target!.loadGrams = 5000
      window.scripted = [next]
    })
    await expect(weight(page)).toHaveValue('۵٫۵')
    await expect(button(page, save)).toBeEnabled()
    await expect(page.getByText(w.estimate)).toBeVisible()
    await button(page, s.cd_increase_weight).tap()
    await expect(weight(page)).toHaveValue('۶')
    await button(page, s.cd_decrease_weight).tap()
    await expect(weight(page)).toHaveValue('۵٫۵')
    await button(page, s.cd_decrease_weight).tap()
    await expect(weight(page)).toHaveValue('۵')
    await button(page, save).tap()
    await expect(page.getByText(w.estimate)).toHaveCount(0)
    await expect(weight(page)).toHaveValue('۵')
    expect(await page.evaluate(() => window.commands.at(-1))).toMatchObject({
      type: warmup ? 'logWarmup' : 'logSet', loadGrams: 5000, reps: 7,
    })
  })

  test('a heavy minimum leaves the ' + scene + ' load empty until entered', async ({ page }) => {
    await page.goto('/?scene=' + scene)
    await button(page, s.resume).tap()
    await page.evaluate(() => {
      const state = window.snapshot!()
      state.active!.target!.reason.code = 'START_TOO_HEAVY'
      state.active!.target!.loadGrams = null
      window.stage!(state)
    })
    await expect(page.getByText(w.heavyMinimum)).toBeVisible()
    await expect(page.getByText(s.load_empty_hint)).toBeVisible()
    await expect(weight(page)).toHaveValue('')
    await expect(button(page, save)).toBeDisabled()
    await weight(page).fill('۵')
    await expect(button(page, save)).toBeEnabled()
  })
}
