import { ExtraSettings } from './Extras'
import { useState, useEffect } from 'react'
import { api, HttpError } from './api'
import { notifications, schedule } from './browser'
import { date, fa } from './input'
import { s, fmt } from './labels'
import { Choices, Icon, Header, Sheet, Toggle, useApp } from './ui'
import chart from '../../../core/data/src/main/assets/body/figure.svg?raw'
import { w } from './web'

export function httpMessage(error: unknown) {
  if (error instanceof HttpError) {
    switch (error.status) {
      case 401:
      case 403:
        return w.invalid
      case 503:
        return error.setupRequired ? w.setup : w.offline
      case 429:
        return w.rate
    }
  }
  return w.offline
}
export function Login({
  done,
  cancel,
  initial = '',
}: {
  done: () => void
  cancel?: () => void
  initial?: string
}) {
  const [busy, set] = useState(false),
    [error, fail] = useState(initial)
  return (
    <main className="login">
      <div className="figure welcome" aria-hidden="true" dangerouslySetInnerHTML={{ __html: chart }} />
      <h1>{s.app_name}</h1>
      {error === w.setup ? (
        <section role="alert">
          <h2>اولین رمز عبور</h2>
          <p>{w.setup} وقتی رمز آماده شد، دوباره وارد شو.</p>
          <button className="primary" onClick={() => fail('')}>
            {w.retry}
          </button>
        </section>
      ) : (
        <form
          onSubmit={async (event) => {
            event.preventDefault()
            if (busy) return
            set(true)
            try {
              await api.login(String(new FormData(event.currentTarget).get('password')))
              done()
            } catch (e) {
              fail(httpMessage(e))
            } finally {
              set(false)
            }
          }}
        >
          <label>
            {w.password}
            <input dir="ltr" name="password" required type="password" autoComplete="current-password" />
          </label>
          {error && <aside role="alert">{error}</aside>}
          <button className="primary" disabled={busy}>
            {w.login}
          </button>
        </form>
      )}
      {cancel && <button onClick={cancel}>{s.cancel}</button>}
      <small>{w.privacy}</small>
    </main>
  )
}
export function Settings() {
  const {
    go,
    prefs,
    change,
    send,
    state: { sync, onboarding },
    notify,
    signOut,
  } = useApp()
  const [action, ask] = useState<'erase' | 'local' | 'logout' | null>(null)
  const [busy, set] = useState(false)
  const erase = action === 'erase'
  const title = erase ? w.erase : action === 'local' ? w.eraseLocal : w.logout
  async function toggle() {
    if (busy) return
    set(true)
    try {
      if (prefs.notifications === 'ON' && !sync.otherDeviceActive) await schedule(null, notify)
      change({ notifications: await notifications(prefs.notifications !== 'ON') })
    } catch {
      notify(w.offline)
    } finally {
      set(false)
    }
  }
  return (
    <>
      <Header title={s.settings_screen_title} />
      <main className="settings">
        <section>
          <h3>{s.settings_section_appearance}</h3>
          <Choices
            items={{
              AUTO: s.settings_theme_system,
              DARK: s.settings_theme_dark,
              LIGHT: s.settings_theme_light,
            }}
            value={prefs.theme}
            pick={(theme) => change({ theme })}
          />
        </section>
        <section>
          <h3 className="row">
            <Icon name="Bell" />
            {s.settings_section_timer}
          </h3>
          <Toggle
            title={s.settings_sound_title}
            desc={s.settings_sound_desc}
            on={prefs.sound}
            toggle={() => change({ sound: !prefs.sound })}
          />
          <Toggle
            title={s.settings_vibration_title}
            desc={s.settings_vibration_desc}
            on={prefs.vibration}
            toggle={() => change({ vibration: !prefs.vibration })}
          />
          <Toggle title={w.notifications} desc={w.limit} on={prefs.notifications === 'ON'} toggle={toggle} />
          {prefs.notifications === 'DENIED' && <aside>{w.denied}</aside>}
          {prefs.notifications === 'UNSUPPORTED' && <aside>{w.unsupported}</aside>}
        </section>
        <ExtraSettings />
        <section className="links">
          <h3 className="row">
            <Icon name="Today" />
            {s.settings_section_training}
          </h3>
          <button onClick={() => go({ edit: 'PROFILE' })}>{s.onb_profile_title}</button>
          <button onClick={() => go({ edit: 'TRAINING_STYLE' })}>{s.onb_style_title}</button>
          {'schedule' in onboarding && (
            <button onClick={() => go({ edit: 'SCHEDULE' })}>{s.settings_schedule_edit}</button>
          )}
        </section>
        <section className="links">
          <h3 className="row">
            <Icon name="Sliders" />
            {s.settings_section_manage}
          </h3>
          <button onClick={() => go('equipment')}>{s.settings_item_equipment_title}</button>
          <button onClick={() => go('health')}>{s.settings_item_health_title}</button>
          <button onClick={() => go('backup')}>{s.settings_item_backup_title}</button>
        </section>
        <section>
          <h3>{w.sync}</h3>
          <p>
            {w.syncLabels[sync.status]} · {fa(sync.pending)} {w.pending}
          </p>
          <button onClick={() => send({ type: 'sync' })}>{w.sync}</button>
          <small>{w.privacy}</small>
          <button onClick={() => ask('logout')}>{w.logout}</button>
          <button onClick={() => ask('local')}>{w.eraseLocal}</button>
          <button className="danger" onClick={() => ask('erase')}>
            {w.erase}
          </button>
        </section>
        {action && (
          <Sheet title={title} close={() => ask(null)}>
            <p>{erase ? w.eraseWarn : action === 'local' ? w.localWarn : w.logoutWarn}</p>
            {!!sync.pending && (
              <aside>
                {w.unsent} ({fa(sync.pending)})
              </aside>
            )}
            <form
              onSubmit={async (e) => {
                e.preventDefault()
                if (busy) return
                set(true)
                try {
                  await signOut(action, String(new FormData(e.currentTarget).get('password') ?? ''))
                } catch (err) {
                  notify(httpMessage(err))
                } finally {
                  set(false)
                }
              }}
            >
              {erase && (
                <label>
                  {w.password}
                  <input type="password" required name="password" autoComplete="current-password" />
                </label>
              )}
              <button className="red" disabled={busy}>
                {title}
              </button>
            </form>
          </Sheet>
        )}
      </main>
    </>
  )
}
export function Backup() {
  const { state, send, notify, home } = useApp()
  const info = state.importPreview
  const [downloaded, mark] = useState(false),
    [exported, showExport] = useState(false),
    [confirmed, check] = useState(false),
    [working, set] = useState(false)
  const needsExport = !!(state.history.length || state.active || state.summary)
  const pending = !!state.sync.pending
  useEffect(() => {
    if (pending) {
      mark(false)
      check(false)
    }
  }, [pending])
  async function download() {
    showExport(false)
    set(true)
    try {
      await api.download()
      showExport(true)
      mark(!!info)
    } catch (e) {
      notify(httpMessage(e))
    } finally {
      set(false)
    }
  }
  return (
    <>
      <Header title={s.settings_item_backup_title} />
      <main className="backup">
        <section>
          <h2>خروجی تمرین و سلامت</h2>
          <p>{w.exportWarn}</p>
          <button className="soft" onClick={download} disabled={working}>
            {w.export}
          </button>
          {exported && <small role="status">فایل آماده شد. آن را در جای امنی نگه دار.</small>}
        </section>
        <section>
          <h2>{w.import}</h2>
          <p>{w.local}</p>
          {info ? (
            <>
              <h3>{s.backup_preview_title}</h3>
              <div className="inset">
                {fmt(
                  s.backup_preview_counts,
                  date(info.createdAt),
                  info.sessionCount,
                  info.setCount,
                  info.photoCount,
                )}
              </div>
              <p>
                {fa(info.photoCount)} {w.skipped}
              </p>
              <aside>
                {s.backup_preview_warning} {needsExport && w.replace}
              </aside>
              {needsExport && (
                <label className="row">
                  <input
                    type="checkbox"
                    disabled={!downloaded || pending}
                    checked={confirmed}
                    onChange={(e) => check(e.target.checked)}
                  />
                  {w.confirm}
                </label>
              )}
              {pending && <aside>{w.waitSync}</aside>}
              <button
                className="primary"
                disabled={working || pending || (needsExport && (!confirmed || !downloaded))}
                onClick={async () => {
                  const r = await send({ type: 'restore', confirmed: true, exportDownloaded: downloaded })
                  if (r?.type === 'Restored') {
                    home()
                    notify(s.backup_restore_success_title)
                  }
                }}
              >
                {s.backup_confirm_restore_button}
              </button>
              <button onClick={() => send({ type: 'cancelImport' })}>{s.cancel}</button>
            </>
          ) : (
            <form
              onSubmit={async (e) => {
                e.preventDefault()
                if (working) return
                const form = e.currentTarget,
                  data = new FormData(form)
                set(true)
                mark(false)
                check(false)
                try {
                  const file = await (data.get('file') as File).arrayBuffer()
                  await send({ type: 'inspect', file, password: String(data.get('key')) })
                } catch {
                  notify(s.backup_fail_file_unavailable)
                } finally {
                  form.reset()
                  set(false)
                }
              }}
            >
              <label className="file">
                {s.backup_pick_file_button}
                <input type="file" name="file" required accept=".bsbak" />
              </label>
              <label>
                {s.backup_restore_password_label}
                <input type="password" name="key" required autoComplete="off" />
              </label>
              <button className="primary" disabled={working}>
                {s.backup_inspect_button}
              </button>
            </form>
          )}
        </section>
      </main>
    </>
  )
}
