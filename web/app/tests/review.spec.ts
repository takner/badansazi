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
