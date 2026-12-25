const name = '__CACHE__'
const files = __FILES__
self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(name)
      .then((cache) => cache.addAll(files.map((path) => new Request(path, { cache: 'reload' })))),
  )
})
self.addEventListener('activate', (event) => {
  event.waitUntil(
    (async () => {
      await self.clients.claim()
      for (const key of await caches.keys())
        if (key.startsWith('body-shell-') && key !== name) await caches.delete(key)
    })(),
  )
})
self.addEventListener('message', (event) => {
  if (event.data === 'apply')
    event.waitUntil(
      (async () => {
        const windows = await self.clients.matchAll({ includeUncontrolled: true, type: 'window' })
        if (windows.length === 1 && windows[0].id === event.source.id) await self.skipWaiting()
      })(),
    )
})
self.addEventListener('fetch', (event) => {
  const { request } = event
  const url = new URL(request.url)
  if (request.method !== 'GET' || url.origin !== location.origin || /^\/api(?:\/|$)/.test(url.pathname))
    return
  const path = request.mode === 'navigate' && url.pathname === '/' ? '/index.html' : url.pathname
  if (files.includes(path))
    event.respondWith(caches.open(name).then(async (cache) => (await cache.match(path)) ?? fetch(request)))
})
self.addEventListener('push', (event) => {
  event.waitUntil(self.registration.showNotification(__NOTICE__, { icon: '/launcher-192.png', tag: 'rest' }))
})
self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  event.waitUntil(
    self.clients
      .matchAll({ type: 'window' })
      .then((tabs) => {
        if (!tabs.length) return self.clients.openWindow('/')
        tabs[0].postMessage('open-rest')
        return tabs[0].focus()
      }),
  )
})
