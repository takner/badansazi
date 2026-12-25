import { useEffect, useState, useRef } from 'react'
import type { SettingsState, TimerState } from './core/contract'
import { api, HttpError } from './api'
import { secondsLeft } from './input'
import { w } from './web'

export type Prefs = Omit<SettingsState, 'sync' | 'importPreview'>
export function preferences(): Prefs {
  const defaults: Prefs = { theme: 'AUTO', sound: true, vibration: true, notifications: 'OFF' }
  try {
    return { ...defaults, ...JSON.parse(localStorage.getItem('prefs') ?? '{}') }
  } catch {
    return defaults
  }
}
export function useWorker(notify: (message: string) => void) {
  const [waiting, set] = useState<ServiceWorker | null>(null)
  useEffect(() => {
    if (!navigator.serviceWorker) {
      notify(w.cache)
      return
    }
    if (!import.meta.env.PROD) return
    void navigator.serviceWorker
      .register('/sw.js', { updateViaCache: 'none' })
      .then((reg) => {
        if (reg.waiting) set(reg.waiting)
        function watch() {
          const worker = reg.installing
          worker?.addEventListener('statechange', () => {
            if (worker.state === 'installed' && navigator.serviceWorker.controller) set(worker)
            if (worker.state === 'redundant' && !reg.active) notify(w.cache)
          })
        }
        watch()
        reg.addEventListener('updatefound', watch)
      })
      .catch(() => notify(w.cache))
    void navigator.storage?.persist?.().catch(() => false)
  }, [notify])
  return waiting
}
export function applyUpdate(worker: ServiceWorker, canReload = () => true) {
  navigator.serviceWorker.addEventListener(
    'controllerchange',
    () => {
      if (canReload()) location.reload()
    },
    { once: true },
  )
  worker.postMessage('apply')
}

// A cache-first worker can serve the old shell again on a plain reload.
// The outbox may also change while the replacement worker is installing.
export async function reopenApp(canReload: () => boolean) {
  if (!canReload()) return
  const reg = await navigator.serviceWorker?.getRegistration()
  if (reg?.active && !reg.waiting && !reg.installing) await reg.update()
  const installing = reg?.installing
  if (installing && installing.state === 'installing') {
    await new Promise<void>((resolve) => {
      function changed() {
        if (installing!.state === 'installing') return
        installing!.removeEventListener('statechange', changed)
        resolve()
      }
      installing.addEventListener('statechange', changed)
    })
  }
  if (!canReload()) return
  if (reg?.waiting) applyUpdate(reg.waiting, canReload)
  else location.reload()
}

export async function notifications(on: boolean): Promise<Prefs['notifications']> {
  if (!('PushManager' in window) || !('Notification' in window) || !navigator.serviceWorker)
    return 'UNSUPPORTED'
  if (on && (await Notification.requestPermission()) !== 'granted') return 'DENIED'
  const registration = await navigator.serviceWorker.getRegistration()
  if (!registration?.active) throw Error()
  const pm = registration.pushManager
  const old = await pm.getSubscription()
  if (!on) {
    if (old) {
      await api.unsubscribe(old.endpoint)
      await old.unsubscribe()
    }
    return 'OFF'
  }
  const key = (await api.me()).vapidPublicKey
  if (!key) return 'UNSUPPORTED'
  const sub = old ?? (await pm.subscribe({ userVisibleOnly: true, applicationServerKey: key }))
  try {
    await api.subscribe(sub)
  } catch (error) {
    if (!old) await sub.unsubscribe()
    throw error
  }
  return 'ON'
}

let audio: AudioContext | undefined
export function unlock() {
  if (!window.AudioContext) return
  try {
    audio ??= new AudioContext()
    if (audio.state === 'suspended') void audio.resume().catch(() => {})
  } catch {
    /* The vibration and visual timer are independent. */
  }
}
export function alarm(prefs: Prefs) {
  if (prefs.vibration) navigator.vibrate?.([180, 100, 180])
  if (!prefs.sound || audio?.state !== 'running') return
  const tone = audio.createOscillator(),
    gain = audio.createGain()
  const t = audio.currentTime
  tone.frequency.value = 880
  gain.gain.setValueAtTime(0.12, t)
  gain.gain.exponentialRampToValueAtTime(0.001, t + 0.45)
  tone.connect(gain).connect(audio.destination)
  tone.start(t)
  tone.stop(t + 0.46)
}
export function useWake(active: boolean) {
  useEffect(() => {
    if (!active || !navigator.wakeLock) return
    let lock: WakeLockSentinel | undefined,
      done = false
    async function acquire() {
      if (document.hidden || done) return
      try {
        const next = await navigator.wakeLock.request('screen')
        if (done) await next.release()
        else lock = next
      } catch {
        /* Browser or power policy can refuse. */
      }
    }
    void acquire()
    document.addEventListener('visibilitychange', acquire)
    return () => {
      done = true
      document.removeEventListener('visibilitychange', acquire)
      void lock?.release()
    }
  }, [active])
}
// Serialize writes so a late PUT cannot resurrect a cancelled alarm.
let timerQueue = Promise.resolve()
export function schedule(endsAt: string | null, notify: (message: string) => void) {
  timerQueue = timerQueue
    .then(async () => {
      try {
        await api.timer(endsAt)
      } catch (error) {
        // A new login has no server subscription. Reuse only the existing
        // browser grant, without a permission request or a new subscription.
        if (!endsAt || !(error instanceof HttpError && error.status === 409)) throw error
        const registration = await navigator.serviceWorker.getRegistration()
        const existing = await registration?.pushManager.getSubscription()
        if (!existing) throw error
        await api.subscribe(existing)
        if (secondsLeft(endsAt)) await api.timer(endsAt)
      }
    })
    .catch(() => notify(w.limit))
  return timerQueue
}
export function useTimer(
  timer: TimerState,
  prefs: Prefs,
  refresh: () => void,
  notify: (message: string) => void,
) {
  const end = timer.type === 'Running' ? timer.endsAt : null
  const [, tick] = useState(0)
  const lastAlert = useRef<string | null>(null)
  const [online, setOnline] = useState(navigator.onLine)
  useEffect(() => {
    const change = () => setOnline(navigator.onLine)
    window.addEventListener('online', change)
    window.addEventListener('offline', change)
    return () => {
      window.removeEventListener('online', change)
      window.removeEventListener('offline', change)
    }
  }, [])
  useEffect(() => {
    if (prefs.notifications === 'ON' && online) void schedule(end && secondsLeft(end) ? end : null, notify)
  }, [end, online, prefs.notifications, notify])
  useEffect(() => {
    if (!end) return
    let fired = false
    const update = () => {
      if (fired) return
      tick((x) => x + 1)
      if (secondsLeft(end) === 0) {
        fired = true
        clearInterval(id)
        if (lastAlert.current !== end) {
          lastAlert.current = end
          alarm(prefs)
          refresh()
        }
      }
    }
    const id = setInterval(update, 250)
    document.addEventListener('visibilitychange', update)
    update()
    return () => {
      clearInterval(id)
      document.removeEventListener('visibilitychange', update)
    }
  }, [end, prefs, refresh])
  return end ? secondsLeft(end) : 0
}
