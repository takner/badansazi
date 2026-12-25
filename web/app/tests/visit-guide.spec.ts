import { expect, test, type Page } from '@playwright/test'
import { join } from 'node:path'
import s from '../src/generated/strings'
import { w } from '../src/web'
import type { Exercise } from '../src/core/contract'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const searchUrl = 'https://www.youtube.com/results?search_query=Chest%20Supported%20Dumbbell%20Row%20proper%20form'

async function visit(page: Page, scene = 'normal') {
  await page.goto('/?scene=' + scene)
  await button(page, s.resume).tap()
  await page.evaluate(async () => {
    const exercises = (await (await fetch('/catalog.json')).json()).exercises as
      (Exercise & { youtubeVideoId: string; youtubeVerifiedAt: string; webCuesFa?: string[] })[]
    const e = exercises.find((e) => e.id === 'chest_supported_row' && e.youtubeVerifiedAt)!
    const st = window.snapshot!()
    st.history = []
    const item = st.catalog.demo
    item.exercise = {
      ...item.exercise, ...e, id: 'demo', cuesFa: e.webCuesFa ?? e.cuesFa,
      youtube: { type: 'Verified', videoId: e.youtubeVideoId, seconds: 18 },
    }
    item.media = { type: 'Animated', path: '/media/' + e.id + '.webp', posterPath: '', sourceNote: '', releaseReady: true }
    const a = st.active!
    a.currentSlot!.exercise = item.exercise
    a.target!.reps = 10
    a.target!.reason.code = 'START_ESTIMATE'
    window.stage!(st)
  })
  await expect(page.locator('.video')).toContainText('۱۸ ثانیه')
  await page.locator('.stage img').evaluate((img) => (img as HTMLImageElement).decode())
  await page.evaluate(() => document.fonts.ready)
}

async function search(page: Page) {
  await page.evaluate((url) => {
    const st = window.snapshot!()
    st.catalog.demo.exercise.youtube = { type: 'Search', url }
    window.stage!(st)
  }, searchUrl)
  await expect(button(page, w.searchVideo)).toBeVisible()
}

for (const theme of ['light', 'dark'] as const)
  for (const scale of [100, 130])
    test('visit guide and starting load fit 360 × 640 ' + theme + ' ' + scale, async ({ page, context }) => {
      await page.setViewportSize({ width: 360, height: 640 })
      await page.emulateMedia({ colorScheme: theme })
      await page.addInitScript((size) =>
        document.addEventListener('DOMContentLoaded', () => (document.documentElement.style.fontSize = size + '%')), scale)
      const outside: string[] = []
      context.on('request', (req) => {
        if (new URL(req.url()).hostname !== '127.0.0.1') outside.push(req.url())
      })
      await context.route(/^https:/, (route) => route.abort())
      await visit(page)
      async function check(name: string, warmup = false) {
        const save = button(page, warmup ? s.session_warmup_done : s.rating_ok)
        await expect(save).toBeEnabled()
        await expect(page.getByText(w.estimate)).toBeVisible()
        await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
        if (process.env.VISIT_SHOTS)
          await page.screenshot({ path: join(process.env.VISIT_SHOTS, ['visit', '360x640', theme, scale, name].join('-') + '.png') })
        expect(await page.locator('.entry').evaluate((el) => [el.scrollTop, el.scrollWidth])).toEqual([0,360])
        for (const el of [
          page.locator('.stage'), page.locator('.video'), page.locator('.fields'),
          page.getByRole('textbox', { name: s.session_weight_header }),
          page.getByRole('textbox', { name: s.session_reps_header }),
          page.getByText(w.estimate), save,
        ]) await expect(el, name).toBeInViewport({ ratio: 1 })
        expect(outside).toEqual([])
      }
      await check('first-load-verified')
      await page.evaluate(async () => { await navigator.serviceWorker.ready })
      await context.setOffline(true)
      await page.evaluate(() => {
        const st = window.snapshot!()
        st.sync.status = 'OFFLINE'
        window.stage!(st)
      })
      await expect(page.locator('.video')).toBeDisabled()
      await expect(page.locator('.video')).toContainText('با اینترنت باز می‌شود')
      await check('first-load-offline')
      const toggle = button(page, 'نکته‌ها')
      if (await toggle.count()) await toggle.tap()
      await expect(page.locator('.visit-tips small')).toHaveCount(2)
      await expect(page.locator('.visit-tips')).toBeVisible()
      if (await toggle.count()) await toggle.tap()
      await context.setOffline(false)
      await page.evaluate(() => {
        const st = window.snapshot!()
        st.sync.status = 'SYNCED'
        window.stage!(st)
      })
      await search(page)
      await check('first-load-search')
      await visit(page, 'warmup')
      await check('first-load-warmup', true)
      await page.locator('.warmup-count button').tap()
      await expect(button(page, s.session_warmup_cardio_skip)).toBeVisible()
      await button(page, s.keypad_close).tap()
      await page.setViewportSize({ width: 360, height: 1050 })
      await expect(page.locator('.visit-tips')).toBeVisible()
      await expect(page.locator('.fields')).toBeInViewport({ ratio: 1 })
    })

test('a tap opens the player over the set and leaves both edits and the rest deadline intact', async ({
  page, context,
}) => {
  const external: string[] = []
  await context.route(/^https:/, (route) => {
    external.push(route.request().url())
    return route.fulfill({ contentType: 'text/html', body: '<p></p>' })
  })
  await visit(page, 'resting')
  const weight = page.getByRole('textbox', { name: s.session_weight_header })
  const reps = page.getByRole('textbox', { name: s.session_reps_header })
  await weight.fill('۶')
  await reps.fill('۹')
  const before = await page.evaluate(() => window.snapshot!().timer)
  await expect(page.getByRole('timer')).toBeVisible()
  await expect(page.locator('iframe')).toHaveCount(0)
  expect(external).toEqual([])
  await page.locator('.entry .video').tap()
  await expect.poll(() => external.length).toBe(1)
  const src = await page.locator('dialog iframe').getAttribute('src')
  expect(src).toMatch(/^https:\/\/www\.youtube-nocookie\.com\/embed\//)
  expect(external).toEqual([src])
  await button(page, s.keypad_close).tap()
  await expect(page.locator('iframe')).toHaveCount(0)
  await expect(weight).toHaveValue('۶')
  await expect(reps).toHaveValue('۹')
  await expect(page.getByRole('timer')).toBeVisible()
  expect(await page.evaluate(() => window.snapshot!().timer)).toEqual(before)
  expect(await page.evaluate(() => window.commands)).toEqual([])
})

test('back closes a video without picking or dismissing the alternative', async ({ page, context }) => {
  await context.route(/^https:/, (route) => route.fulfill({ body: '' }))
  await visit(page)
  await page.evaluate(() => {
    const st = window.snapshot!()
    st.catalog.sample_0_1.exercise.youtube = st.catalog.demo.exercise.youtube
    window.stage!(st)
    window.alternatives = ['sample_0_1']
  })
  await button(page, s.session_swap_btn).tap()
  await page.locator('.swap .video').tap()
  await expect(page.locator('dialog iframe')).toBeVisible()
  await page.goBack()
  await expect(page.locator('iframe')).toHaveCount(0)
  await expect(button(page, s.sub_sheet_select)).toBeVisible()
  await page.goBack()
  await expect(page.locator('dialog')).toHaveCount(0)
  expect(await page.evaluate(() => window.commands.map((x) => x.type))).toEqual(['substitutes'])
})

test('search opens the supplied URL only after a tap, without exposing the visit', async ({ page, context }) => {
  const requests: string[] = []
  await context.route(/^https:/, (route) => {
    requests.push(route.request().url())
    expect(route.request().headers().referer).toBeUndefined()
    return route.fulfill({ contentType: 'text/html', body: '<p></p>' })
  })
  await visit(page)
  await search(page)
  expect(requests).toEqual([])
  const [tab] = await Promise.all([context.waitForEvent('page'), button(page, w.searchVideo).tap()])
  await tab.waitForLoadState()
  expect(requests).toEqual([searchUrl])
  expect(await tab.evaluate(() => window.opener === null)).toBe(true)
  await tab.close()
  await expect(button(page, s.rating_ok)).toBeEnabled()
})

test('a focused load remains visible as cues fold for the keyboard and rotation', async ({ page }) => {
  await page.setViewportSize({ width: 412, height: 915 })
  await visit(page)
  const input = page.getByRole('textbox', { name: s.session_weight_header })
  await expect(page.locator('.visit-tips')).toBeVisible()
  await input.tap()
  await input.fill('۶')
  for (const [width, height] of [[412, 480], [915, 412], [412, 915]]) {
    await page.setViewportSize({ width, height })
    await expect(page.locator('.visit-tips')).toBeVisible({ visible: height === 915 })
    await expect(page.locator('.fields')).toBeInViewport({ ratio: 1 })
    await expect(input).toBeInViewport({ ratio: 1 })
    await expect(input).toHaveValue('۶')
    await expect(button(page, s.rating_ok)).toBeInViewport({ ratio: 1 })
  }
})

test('the video close target stays put when the frame loads', async ({ page, context }) => {
  let deliver!: () => void
  const frame = new Promise<void>((resolve) => { deliver = resolve })
  await context.route(/^https:/, async (route) => {
    await frame
    await route.fulfill({ contentType: 'text/html', body: '<p></p>' })
  })
  await visit(page)
  await page.locator('.entry .video').tap()
  const status = page.locator('dialog [role=status]')
  const close = button(page, s.keypad_close)
  await expect(status).toBeVisible()
  await page.evaluate(() => document.fonts.ready)
  const before = await close.boundingBox()
  deliver()
  await expect(status).toBeHidden()
  expect(await close.boundingBox()).toEqual(before)
  await close.tap()
  await expect(page.locator('dialog')).toHaveCount(0)
})
