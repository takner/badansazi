// Regenerate the two checked-in PNGs from the project's Android launcher vectors.
import { chromium } from '@playwright/test'
import { readFile, writeFile } from 'node:fs/promises'
const browser = await chromium.launch({ channel: 'chrome' })
try {
  let paths = ''
  for (const layer of ['background', 'foreground']) {
    const xml = await readFile('../../app/src/main/res/drawable/ic_launcher_' + layer + '.xml', 'utf8')
    for (const [, fill, d] of xml.matchAll(/android:fillColor="([^"]+)"\s+android:pathData="([^"]+)"/g))
      paths += '<path fill="' + fill + '" d="' + d + '"/>'
  }
  for (const size of [192, 512]) {
    const page = await browser.newPage({ viewport: { width: size, height: size } })
    await page.setContent('<style>body{margin:0}</style><svg viewBox="0 0 108 108">' + paths + '</svg>')
    await writeFile('icons/launcher-' + size + '.png', await page.screenshot())
  }
} finally {
  await browser.close()
}
