import { expect, test, type Page } from '@playwright/test'
import { join } from 'node:path'
import s from '../src/generated/strings'
import { w } from '../src/web'

const button = (p: Page, name: string) => p.getByRole('button', { name, exact: true })
const hint = 'تصویر، حالت ساده‌تر است؛ متن را دنبال کن.'
const effect = 'این حرکت تا بررسی دوباره پیشنهاد نمی‌شود.'

for (const theme of ['light', 'dark'] as const) {
  test('late pain and easier artwork at 360 px and 130% in ' + theme, async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 800 })
    await page.emulateMedia({ colorScheme: theme })
    await page.addInitScript(() =>
      document.addEventListener('DOMContentLoaded', () => (document.documentElement.style.fontSize = '130%')),
    )
    async function check(name: string) {
      await page.evaluate(() => document.fonts.ready)
      expect(
        await page
          .locator('main,dialog[open],section,button,.record')
          .evaluateAll((nodes) =>
            nodes.filter((n) => n.scrollWidth > n.clientWidth + 1).map((n) => n.className),
          ),
      ).toEqual([])
      if (process.env.SHOTS)
        await page.screenshot({ path: join(process.env.SHOTS, name + '-' + theme + '-130.png') })
    }
    await page.goto('/?scene=expired')
    await button(page, w.checkSets).tap()
    await button(page, s.edit_btn).tap()
    await expect(button(page, s.rating_ok)).toHaveAttribute('aria-pressed', 'true')
    await check('expired-edit')
    await button(page, s.pain_button).tap()
    await expect(page.getByText(effect)).toBeVisible()
    await expect(page.locator('dialog [aria-pressed=true]')).toHaveCount(0)
    await button(page, s.area_shoulder).tap()
    await check('late-area')
    await page.goBack()
    await expect(button(page, s.edit_set_save)).toBeVisible()
    expect(await page.evaluate(() => window.commands)).toEqual([])

    await page.goto('/?scene=home')
    await button(page, s.home_nav_history).tap()
    await page.evaluate(() => {
      const st = window.snapshot!()
      const visit = st.history[0]
      const r = visit.records[0]
      r.rating = 'HARD'
      visit.records.push(
        { ...r, id: 2, status: 'SKIPPED' },
        { ...r, id: 3, position: { ...r.position, isWarmup: true }, rating: null },
      )
      window.stage!(st)
      const next = structuredClone(st)
      next.history[0].records[0].correctedRating = 'PAIN'
      window.scripted = [next]
    })
    await page.locator('.history').tap()
    await expect(button(page, s.pain_button)).toHaveCount(1)
    await page.locator('.records').evaluate((e) => e.scrollIntoView())
    await check('history-edit')
    await button(page, s.pain_button).tap()
    await button(page, s.area_knee).tap()
    await page.locator('dialog textarea').fill('  نمونه  ')
    await button(page, 'ثبت درد').tap()
    await expect(page.locator('.records')).toContainText('· درد')
    await expect(page.locator('.records')).not.toContainText(s.rating_hard)
    await expect(button(page, s.pain_button)).toHaveCount(0)
    expect(await page.evaluate(() => window.commands)).toEqual([
      { type: 'editSet', setId: 1, rating: 'PAIN', area: 'KNEE', noteFa: 'نمونه' },
    ])
    await check('history-pain')

    await page.goto('/?scene=normal')
    await button(page, s.resume).tap()
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.active!.extras = [
        {
          id: 'test',
          moveId: 'single_leg_stand',
          picture: 'single_leg_stand',
          pictureEasier: true,
          kind: 'BALANCE',
          state: 'OPEN',
          step: 2,
          seconds: 30,
          perSide: true,
          sets: 2,
          reps: null,
          restSeconds: null,
          loadGrams: null,
        },
      ]
      st.moves = [
        {
          id: 'single_leg_stand',
          nameFa: 'ایستادن روی یک پا',
          kind: 'BALANCE',
          careful: null,
          cuesFa: [],
          muscles: [],
          tags: [],
        },
      ]
      window.stage!(st)
    })
    await expect(page.locator('.drill .picture + small')).toHaveText(hint)
    await expect(page.getByText(hint)).toBeInViewport()
    await expect(page.locator('.drill')).toContainText('دست‌ها را آزاد بگذار.')
    await page.locator('.drill img').evaluate((n) => (n as HTMLImageElement).decode())
    await check('balance-easier')
    await page.evaluate(() => {
      const st = window.snapshot!()
      st.active!.extras[0].pictureEasier = false
      window.stage!(st)
    })
    await expect(page.getByText(hint)).toHaveCount(0)
  })
}

test('a running set edit keeps its effort controls without a second pain action', async ({ page }) => {
  await page.goto('/?scene=resting')
  await button(page, s.resume).tap()
  await button(page, s.timer_edit_last).tap()
  const sheet = page.getByRole('dialog')
  await expect(sheet.getByText(s.rating_hard)).toBeVisible()
  await expect(sheet.getByText(s.pain_button)).toHaveCount(0)
})
