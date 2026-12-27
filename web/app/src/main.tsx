import { SaveButton } from './SaveButton'
import { HomeRoundScreen } from './Extras'
import { useBack } from './back'
import { useCallback, useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import type { Command, Core } from './core/contract'
import { openCore, eraseLocal } from './core'
import { api, HttpError } from './api'
import {
  applyUpdate,
  reopenApp,
  preferences,
  unlock,
  useTimer,
  useWorker,
  useWake,
  notifications,
  schedule,
} from './browser'
import { s, failure } from './labels'
import { w } from './web'
import { Context, Icon, type Page, type UI } from './ui'
import { Login, Settings, Backup } from './Settings'
import { Setup } from './Setup'
import { Health } from './Health'
import { Home } from './Plan'
import { Muscles } from './Muscles'
import { ExpiredVisit, Session } from './Session'
import { Catalog, Detail, History, Summary } from './History'

const tabs = [
  ['root', 'Today', 'امروز'],
  ['muscles', 'Body', 'عضلات'],
  ['history', 'History', s.home_nav_history],
  ['settings', 'Sliders', s.home_nav_settings],
] as const

function Shell({
  core,
  expired,
  waiting,
  workerError,
}: {
  core: Core
  expired: boolean
  waiting: ServiceWorker | null
  workerError: string
}) {
  const [state, publish] = useState(() => core.getState())
  const [prefs, setPrefs] = useState(preferences)
  const [error, notify] = useState(''),
    [busy, setBusy] = useState(false),
    [status, announce] = useState('')
  const [refusal, showRefusal] = useState<UI['refusal']>()
  const [stack, setStack] = useState<Page[]>(['root'])
  // Lists returned by Kotlin are valid only for the inputs that produced them.
  const sessionBasis = JSON.stringify([state.screening, state.equipment, state.muscles.map((m) => m.level)])
  const [expiredLogin, setExpired] = useState(expired)
  useEffect(() => {
    setExpired(expired)
    if (expired) void core.discardDraft?.()
  }, [core, expired])
  const locked = useRef(false)
  useEffect(() => {
    if (workerError) notify(workerError)
  }, [workerError])
  const [rejectedVisit, rejectVisit] = useState<{
    id: number
    entry?: Extract<Command, { loadGrams: number; reps: number }>
  }>()
  const requested = stack.at(-1)!
  const { sync, active, gate } = state
  const ended = active && (active.expired || active.id === rejectedVisit?.id)
  // Preserve a refused dialog, including an unsaved pain note, while
  // replacing the controls behind it with the expired visit.
  const stopped = !!active && active.id === rejectedVisit?.id && requested === 'active'
  const page =
    ended && !stopped && (requested === 'active' || (typeof requested === 'object' && 'visit' in requested))
      ? 'root'
      : requested
  useEffect(() => {
    if (requested !== page) setStack(['root'])
  }, [requested, page])
  useEffect(() => {
    if (rejectedVisit?.id !== active?.id) rejectVisit(undefined)
  }, [active?.id, rejectedVisit])
  const mismatch = sync.status === 'SCHEMA_CONFLICT'
  const refused = sync.pending > 0 && (sync.status === 'ERROR' || sync.status === 'TOO_LARGE')
  const go = (next: Page) => {
    notify('')
    setStack((prev) =>
      next === 'active' || (typeof next === 'object' && 'summary' in next && prev.at(-1) !== 'history')
        ? ['root', next]
        : [...prev, next],
    )
  }
  const back = () => {
    notify('')
    setStack((prev) => (prev.length > 1 ? prev.slice(0, -1) : prev))
  }
  useBack('page', stack.length > 1, back)
  const home = () => {
    notify('')
    setStack(['root'])
  }
  useEffect(
    () =>
      core.subscribe((next) => {
        if (!locked.current) publish(next)
      }),
    [core],
  )
  useEffect(() => {
    const mq = matchMedia('(prefers-color-scheme: dark)')
    const apply = () =>
      document.documentElement.toggleAttribute(
        'data-dark',
        prefs.theme === 'DARK' || (prefs.theme === 'AUTO' && mq.matches),
      )
    apply()
    mq.addEventListener('change', apply)
    return () => mq.removeEventListener('change', apply)
  }, [prefs.theme])
  const background = useCallback(
    (type: 'refresh' | 'sync') => {
      void core
        .dispatch({ type })
        .then((result) => {
          const message = failure(result)
          if (message && !(result.type === 'Failed' && result.cause === 'SYNC_FAILED')) notify(message)
        })
        .catch(() => notify(type === 'sync' ? w.syncLabels.ERROR : w.storage))
    },
    [core],
  )
  const refresh = useCallback(() => background('refresh'), [background])
  const refreshAtMidnight = !!(state.freeDay || state.program)
  useEffect(() => {
    if (!refreshAtMidnight) return
    let id: number
    function midnight() {
      const next = new Date()
      next.setHours(24, 0, 0, 0)
      id = window.setTimeout(() => {
        refresh()
        midnight()
      }, Math.max(1, next.getTime() - Date.now()))
    }
    midnight()
    return () => clearTimeout(id)
  }, [refreshAtMidnight, refresh])
  const syncNow = useCallback(() => background('sync'), [background])
  useEffect(() => {
    function visible() {
      if (!document.hidden) {
        refresh()
        if (navigator.onLine) syncNow()
      }
    }
    function notification(e: MessageEvent) {
      if (e.data !== 'open-rest') return
      setStack((previous) => (previous.at(-1) === 'active' ? previous : ['root']))
      refresh()
    }
    navigator.serviceWorker?.addEventListener('message', notification)
    document.addEventListener('visibilitychange', visible)
    window.addEventListener('online', syncNow)
    // A visible tab may stay open while another device edits screening.
    const poll = window.setInterval(() => {
      if (!document.hidden && navigator.onLine) syncNow()
    }, 30000)
    return () => {
      navigator.serviceWorker?.removeEventListener('message', notification)
      document.removeEventListener('visibilitychange', visible)
      window.removeEventListener('online', syncNow)
      clearInterval(poll)
    }
  }, [refresh, syncNow])
  useEffect(() => {
    if (!status) return
    const id = setTimeout(() => announce(''), 1500)
    return () => clearTimeout(id)
  }, [status])
  useEffect(() => {
    if (!['ERROR', 'OFFLINE'].includes(sync.status) || !navigator.onLine) return
    const retry = setTimeout(syncNow, 10000)
    return () => clearTimeout(retry)
  }, [sync.status, syncNow])
  const training = !!active && !ended && !sync.otherDeviceActive && gate.type === 'Open'
  useWake(training && !state.restorePending)
  const left = useTimer(
    training ? state.timer : { type: 'Idle' },
    state.restorePending || sync.otherDeviceActive || sync.status === 'LOGIN_EXPIRED' ? { ...prefs, notifications: 'OFF' } : prefs,
    refresh,
    notify,
  )
  const send: UI['send'] = async (command, refuse, confirmSameDay) => {
    if (locked.current) {
      refuse(w.retry)
      return
    }
    locked.current = true
    setBusy(true)
    notify('')
    announce('')
    try {
      const result = await core.dispatch(command)
      const updated = core.getState()
      publish(updated)
      switch (result.type) {
        case 'Failed':
          if (result.cause === 'VISIT_EXPIRED' && page === 'active' && active) {
            // Expiry removes the target from the snapshot. Keep the submitted
            // numbers for display only, without reopening a path to logging.
            const entry = 'at' in command && 'loadGrams' in command ? command : undefined
            rejectVisit({ id: active.id, entry })
          }
          refuse(failure(result, command) ?? w.storage, result.cause)
          return
        case 'ConfirmSameDay':
          confirmSameDay?.()
          return
        case 'Ok':
        case 'Saved':
        case 'Started':
        case 'AlreadyActive':
        case 'Finished':
        case 'Valid':
        case 'Restored':
        case 'Substitutes':
        case 'LoadStep':
          break
        default:
          refuse(failure(result) ?? w.storage)
          return
      }
      if (['logSet', 'logWarmup', 'logClusterPart', 'finishCluster'].includes(command.type)) {
        if (result.type !== 'Saved') {
          refuse(s.log_fail_save_failed)
          return
        }
        announce(w.saved)
      }
      if (command.type === 'planDay' && command.focus && updated.day?.focus !== command.focus) {
        refuse(s.choice_failed)
        return
      }
      return result
    } catch (e) {
      refuse(
        e instanceof DOMException && e.name === 'QuotaExceededError' ? s.backup_fail_no_space : w.storage,
      )
    } finally {
      locked.current = false
      setBusy(false)
    }
  }
  async function signOut(action: 'erase' | 'logout' | 'local', password: string) {
    const erase = action !== 'logout'
    const disableNotifications = !erase && prefs.notifications === 'ON'
    if (disableNotifications) {
      if (!sync.otherDeviceActive) await schedule(null, notify)
      await notifications(false)
    }
    if (action === 'erase') await api.erase(password)
    else if (action === 'logout') await api.logout()
    else if (navigator.onLine) await api.logout().catch(() => {})
    if (disableNotifications) {
      const disabled = { ...prefs, notifications: 'OFF' as const }
      setPrefs(disabled)
      localStorage.setItem('prefs', JSON.stringify(disabled))
    }
    await core.discardDraft?.()
    localStorage.setItem('owner', 'signed-out')
    if (erase) {
      localStorage.removeItem('prefs')
      localStorage.removeItem('extra-timer')
      // A blocked deletion is pending. It resumes when the last tab closes.
      await eraseLocal(core, () => notify('برای پایان پاک‌سازی، صفحه‌های دیگر برنامه را ببند.'))
    }
    location.reload()
  }
  const [reopening, setReopening] = useState(false)
  const syncNotice = refused ? (
    <aside className="row sync-error">
      <div className="grow">
        {w.syncLabels[sync.status]}
        <small>{w.retrySync}</small>
      </div>
      <SaveButton command={{ type: 'sync' }}>{w.retry}</SaveButton>
    </aside>
  ) : null
  const version = (
    <aside className="version">
      {w.syncLabels.SCHEMA_CONFLICT}
      {sync.pending ? (
        <small>{w.kept}</small>
      ) : (
        <button
          disabled={busy || reopening}
          onClick={async () => {
            setReopening(true)
            try {
              await reopenApp(() => !locked.current && !core.getState().sync.pending)
            } catch {
              notify(w.cache)
            } finally {
              setReopening(false)
            }
          }}
        >
          {w.reopen}
        </button>
      )}
    </aside>
  )
  function render() {
    if (page === 'login')
      return (
        <Login
          done={async (fail) => {
            if (await send({ type: 'loginSync' }, fail)) {
              setExpired(false)
              home()
            }
          }}
          cancel={back}
        />
      )
    if (!sync.ready && mismatch)
      return (
        <main className="empty">
          <Icon name="Info" />
          {version}
        </main>
      )
    if (!sync.ready)
      return (
        <main className="empty">
          <Icon name="Info" />
          {syncNotice ?? (
            <>
              <aside>{w.first}</aside>
              <p>{w.syncLabels[sync.status]}</p>
              <SaveButton command={{ type: 'sync' }}>{w.retry}</SaveButton>
            </>
          )}
        </main>
      )
    if (typeof page === 'object') {
      if ('edit' in page) return <Setup edit={page.edit} />
      if ('summary' in page) return <Summary item={page.summary} history={stack.at(-2) === 'history'} />
      return <Detail id={page.exercise} visit={page.visit} />
    }
    switch (page) {
      case 'freeDay':
        return <Settings showFreeDay />
      case 'settings':
        return <Settings />
      case 'backup':
        return <Backup />
      case 'health':
      case 'questions':
      case 'specialist':
        return <Health key={page} page={page} />
      case 'equipment':
        return <Setup edit="EQUIPMENT" />
      case 'history':
        return <History />
      case 'catalog':
        return <Catalog />
      case 'muscles':
        return <Muscles />
      case 'homeRound':
        if (gate.type === 'Open' && !active && !sync.otherDeviceActive) return <HomeRoundScreen />
        break
      case 'active':
        if (active && (training || stopped))
          return (
            <Session
              key={active.id + sessionBasis}
              a={active}
              stopped={stopped}
              draft={stopped ? rejectedVisit?.entry : undefined}
            />
          )
        break
    }
    if (state.onboarding.currentStep !== 'COMPLETE') return <Setup />
    if (active && ended) return <ExpiredVisit key={active.id} a={active} />
    return <Home />
  }
  return (
    <Context.Provider
      value={{
        state,
        send,
        refusal,
        showRefusal,
        go,
        back,
        home,
        prefs,
        notify,
        error,
        left,
        status,
        busy,
        signOut,
        change: (p) => {
          const next = { ...prefs, ...p }
          try {
            localStorage.setItem('prefs', JSON.stringify(next))
            setPrefs(next)
          } catch {
            notify(w.storage)
          }
        },
      }}
    >
      <div
        className="shell"
        key={stack.length}
        onPointerDown={prefs.sound ? unlock : undefined}
        onKeyDown={prefs.sound ? unlock : undefined}
      >
        {error && (
          <button role="alert" className="banner" onClick={() => notify('')}>
            {error} ×
          </button>
        )}
        {page !== 'login' && (expiredLogin || sync.status === 'LOGIN_EXPIRED') && (
          <button className="banner" onClick={() => go('login')}>
            {w.expired} {w.login}
          </button>
        )}
        {state.restorePending && (page === 'root' || page === 'active') && (
          <aside className="row restore-notice" role="status">
            <span className="grow">{w.restorePending}</span>
            <SaveButton command={{ type: 'sync' }} disabled={sync.status === 'SYNCING'}>{w.retry}</SaveButton>
          </aside>
        )}
        {!state.restorePending && sync.otherDeviceActive && !ended && (
          <aside>
            {w.other}
            <SaveButton command={{ type: 'takeOver' }}>{w.transfer}</SaveButton>
          </aside>
        )}
        {sync.ready && state.restoreDropped && page === 'root' && (
          <aside className="row restore-notice" role="note">
            <span className="grow">{w.restoreDropped}</span>
            <SaveButton
              className="bare"
              aria-label="بستن پیام"
              disabled={busy}
              command={{ type: 'dismissRestoreNotice' }}
            >
              <Icon name="Close" />
            </SaveButton>
          </aside>
        )}
        {sync.ready && mismatch && version}
        {sync.ready && syncNotice}
        {sync.ready && !state.restorePending && !refused && ['OFFLINE', 'ERROR', 'TOO_LARGE'].includes(sync.status) && (
          <aside className="row">
            <Icon name="Info" />
            {w.syncLabels[sync.status]}
          </aside>
        )}
        {!mismatch &&
          waiting &&
          (!active ? (
            <button className="banner" onClick={() => applyUpdate(waiting)}>
              <Icon name="Bell" />
              {w.update} · {w.apply}
            </button>
          ) : (
            page !== 'active' && (
              <aside>
                {w.update} · {w.later}
              </aside>
            )
          ))}
        {render()}
        {sync.ready && state.onboarding.currentStep === 'COMPLETE' && (stopped || tabs.some(([key]) => key === page)) && (
          <nav aria-label="صفحه‌ها">
            {tabs.map(([key, icon, title]) => (
              <button
                key={key}
                aria-current={page === key ? 'page' : undefined}
                onClick={() => {
                  notify('')
                  setStack(key === 'root' ? ['root'] : ['root', key])
                }}
              >
                <span>
                  <Icon name={icon} />
                </span>
                {title}
              </button>
            ))}
          </nav>
        )}
        <span className="sr" role="status">
          {status}
        </span>
      </div>
    </Context.Provider>
  )
}

function App() {
  const [workerError, setWorkerError] = useState('')
  const waiting = useWorker(setWorkerError)
  const [core, set] = useState<Core>(),
    [error, fail] = useState(''),
    [expired, expire] = useState(false)
  const [login, ask] = useState(false)
  // An IndexedDB open can stay pending. Keep listening for success, but
  // let the owner reopen the local shell without clearing any records.
  const [slow, setSlow] = useState(false)
  useEffect(() => {
    if (core || error || login) return
    const timer = setTimeout(() => setSlow(true), 8000)
    return () => clearTimeout(timer)
  }, [core, error, login])
  useEffect(() => {
    function signedOut() {
      if (localStorage.getItem('owner') === 'signed-out') {
        if (core?.discardDraft) void core.discardDraft().finally(() => location.reload())
        else location.reload()
      }
    }
    function changed(e: StorageEvent) {
      if (e.key === 'owner' && e.newValue === 'signed-out') signedOut()
    }
    function restored(e: PageTransitionEvent) {
      if (e.persisted && core) signedOut()
    }
    window.addEventListener('storage', changed)
    window.addEventListener('pageshow', restored)
    return () => {
      window.removeEventListener('storage', changed)
      window.removeEventListener('pageshow', restored)
    }
  }, [core])
  const prepare = useCallback(async (afterLogin = false, report: (message: string) => void = fail) => {
    try {
      localStorage.setItem('owner', '1')
      set(await openCore(afterLogin))
    } catch {
      report(w.storage)
    }
  }, [])
  useEffect(() => {
    void (async () => {
      try {
        if (localStorage.getItem('owner') === 'signed-out') {
          ask(true)
          return
        }
        if (localStorage.getItem('owner')) {
          await prepare()
          void api
            .me()
            .then((me) => expire(me.authenticated === false))
            .catch((e) => expire(e instanceof HttpError && e.status === 401))
        } else {
          const me = await api.me()
          if (me.authenticated === false) ask(true)
          else await prepare()
        }
      } catch (e) {
        ask(true)
        if (!(e instanceof HttpError && e.status === 401))
          fail(e instanceof DOMException ? w.storage : w.first)
      }
    })()
  }, [prepare])
  if (core) return <Shell core={core} expired={expired} waiting={waiting} workerError={workerError} />
  if (login)
    return (
      <Login
        initial={error}
        done={(report) => prepare(true, report)}
      />
    )
  return (
    <main className="empty">
      <Icon name={error ? 'Info' : 'Dumbbell'} />
      {error ? (
        <>
          <aside role="alert">{error}</aside>
          <button onClick={() => location.reload()}>{w.retry}</button>
        </>
      ) : (
        <>
          {w.loading}
          {slow && (
            <button className="soft" onClick={() => location.reload()}>
              {w.retry}
            </button>
          )}
        </>
      )}
    </main>
  )
}
const { theme } = preferences()
document.documentElement.toggleAttribute(
  'data-dark',
  theme === 'DARK' || (theme === 'AUTO' && matchMedia('(prefers-color-scheme: dark)').matches),
)
document.title = s.app_name
createRoot(document.getElementById('root')!).render(<App />)
