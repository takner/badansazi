import { Refusal, SaveButton, useCommand } from './SaveButton'
import { partNames } from './Muscles'
import type { MusclePart, Weekday } from './core/contract'
import { ExtraSettings } from './Extras'
import { useState, useEffect, useRef } from 'react'
import { api, HttpError } from './api'
import { notifications, schedule } from './browser'
import { date, fa } from './input'
import { s, fmt, weekdays } from './labels'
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
  done: (fail: (message: string) => void) => void | Promise<void>
  cancel?: () => void
  initial?: string
}) {
  const [password, setPassword] = useState('')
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
              await api.login(password)
              await done(fail)
            } catch (e) {
              fail(httpMessage(e))
            } finally {
              set(false)
            }
          }}
        >
          <label>
            {w.password}
            <input dir="ltr" name="password" required type="password" autoComplete="current-password"
              value={password} onChange={(event) => setPassword(event.target.value)} />
          </label>
          <button className="primary" disabled={busy}>
            {w.login}
          </button>
          <Refusal message={error} />
        </form>
      )}
      {cancel && <button onClick={cancel}>{s.cancel}</button>}
      <small>{w.privacy}</small>
    </main>
  )
}
export function Settings({showFreeDay=false}: {showFreeDay?:boolean}) {
  const freeDaySection=useRef<HTMLElement>(null)
  useEffect(()=>{
    if (showFreeDay) freeDaySection.current?.scrollIntoView({block:'start'})
  },[showFreeDay])
  const {
    go,
    prefs,
    change,
    state: { sync, automatic, freeDay, preferredLifts = {}, catalog },
    notify,
    signOut,
  } = useApp()
  const [action, ask] = useState<'erase' | 'local' | 'logout' | null>(null)
  const [busy, set] = useState(false)
  const [accountError, accountFail] = useState('')
  const [notificationError, notificationFail] = useState('')
  const erase = action === 'erase'
  const title = erase ? w.erase : action === 'local' ? w.eraseLocal : w.logout
  async function toggle() {
    if (busy) return
    set(true)
    notificationFail('')
    try {
      if (prefs.notifications === 'ON' && !sync.otherDeviceActive) await schedule(null, notify)
      change({ notifications: await notifications(prefs.notifications !== 'ON') })
    } catch {
      notificationFail(w.offline)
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
          <Refusal message={notificationError} />
          {prefs.notifications === 'DENIED' && <aside>{w.denied}</aside>}
          {prefs.notifications === 'UNSUPPORTED' && <aside>{w.unsupported}</aside>}
        </section>
        <section>
          <h3>برنامهٔ تمرین</h3>
          <div className="grid cols2">
            <SaveButton aria-pressed={!automatic} command={{ type: 'setAutomatic', on: false }}>هفتگی بر اساس عضله</SaveButton>
            <SaveButton aria-pressed={!!automatic} command={{ type: 'setAutomatic', on: true }}>پیشنهاد خودکار</SaveButton>
          </div>
        </section>
        <section ref={freeDaySection}>
          <h3>روز استراحت هفتگی</h3>
          <small>در این روز هم می‌توانی تمرین کنی.</small>
          <div className="grid cols2">
            {(Object.keys(weekdays) as Weekday[]).map(day => (
              <SaveButton key={day} aria-pressed={freeDay === day} command={{ type: 'setFreeDay', day }}>
                {weekdays[day]}
              </SaveButton>
            ))}
            <SaveButton aria-pressed={freeDay == null} command={{ type: 'setFreeDay', day: null }}>بدون روز ثابت</SaveButton>
          </div>
        </section>
        {!!Object.keys(preferredLifts).length && (
          <section>
            <h2>حرکت‌های دلخواه</h2>
            {(Object.keys(preferredLifts) as MusclePart[]).map(part => (
              <div className="row" key={part}>
                <div className="grow">{partNames[part]}
                  <small>{catalog[preferredLifts[part]!]?.exercise.nameFa}</small>
                </div>
                <SaveButton command={{ type: 'clearPreference', part }}>لغو انتخاب</SaveButton>
              </div>
            ))}
          </section>
        )}
        <ExtraSettings />
        <section className="links">
          <h3 className="row">
            <Icon name="Today" />
            {s.settings_section_training}
          </h3>
          <button onClick={() => go({ edit: 'PROFILE' })}>{s.onb_profile_title}</button>
          <button onClick={() => go({ edit: 'TRAINING_STYLE' })}>{s.onb_style_title}</button>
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
            {sync.status !== 'SCHEMA_CONFLICT' && w.syncLabels[sync.status] + ' ·'} {fa(sync.pending)}{' '}
            {w.pending}
          </p>
          <SaveButton command={{ type: 'sync' }}>{w.sync}</SaveButton>
          <small>{w.privacy}</small>
          <button onClick={() => ask('logout')}>{w.logout}</button>
          <button onClick={() => ask('local')}>{w.eraseLocal}</button>
          <button className="danger" onClick={() => ask('erase')}>
            {w.erase}
          </button>
        </section>
        {action && (
          <Sheet title={title} close={() => { accountFail(''); ask(null) }}>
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
                accountFail('')
                try {
                  await signOut(action, String(new FormData(e.currentTarget).get('password') ?? ''))
                } catch (err) {
                  accountFail(httpMessage(err))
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
              <Refusal message={accountError} />
            </form>
          </Sheet>
        )}
      </main>
    </>
  )
}
export function Backup() {
  const { state, notify, home, busy } = useApp()
  const { submit, report, note } = useCommand()
  const { importPreview, restorePending, restoreRevision } = state
  // The server can accept the upload but refuse the follow-up read. Keep
  // the counts in view and retry only the receipt, never a second upload.
  const [preview, remember] = useState(importPreview)
  const info = importPreview ?? (restorePending ? preview : null)
  const [file, setFile] = useState<{ revision: string | null; confirmed: boolean } | 'outdated' | null>(null)
  const [working, setWorking] = useState(false)
  const [downloadError, downloadFail] = useState('')
  const exportStep = useRef<HTMLElement>(null)
  // A server race also invalidates the empty-account exemption until the new
  // export is confirmed, even if the next pull has not updated the flag yet.
  const [reconfirm, setReconfirm] = useState(false)
  const needsExport = state.restoreNeedsExport !== false || reconfirm
  const pending = state.sync.pending > 0
  const unverified = !!file && file !== 'outdated' && !file.revision
  const outdated =
    file === 'outdated' || (!!file && !unverified && (pending || file.revision !== restoreRevision))
  const current = file && file !== 'outdated' && !outdated && !unverified ? file : null
  useEffect(() => {
    if (!outdated && !unverified) return
    if (outdated) {
      setReconfirm(true)
      setFile('outdated')
    }
    exportStep.current?.scrollIntoView({ block: 'start' })
  }, [outdated, unverified])
  async function download() {
    if (pending || working || busy) return
    setWorking(true)
    downloadFail('')
    try {
      // Only the server knows which snapshot was streamed into this file.
      const revision = await api.download()
      setFile({ revision, confirmed: false })
    } catch (e) {
      downloadFail(httpMessage(e))
    } finally {
      setWorking(false)
    }
  }
  return (
    <>
      <Header title={s.settings_item_backup_title} />
      <main className="backup">
        <section ref={exportStep}>
          <h2>خروجی تمرین و سلامت</h2>
          {outdated && <aside role="alert">{w.outdated}</aside>}
          {unverified && <aside role="alert">{w.unverified}</aside>}
          <p>{w.exportScope}</p>
          <small>{w.exportWarn}</small>
          <button className="soft" onClick={download} disabled={working || busy || pending}>
            {w.export}
          </button>
          <Refusal message={downloadError} />
          {current && !downloadError && <small role="status">فایل آماده شد. آن را در جای امنی نگه دار.</small>}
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
              <aside>{needsExport ? w.replace : s.backup_preview_warning}</aside>
              {needsExport && (
                <label className="row">
                  <input
                    type="checkbox"
                    disabled={!current || working || busy || restorePending}
                    checked={current?.confirmed ?? false}
                    onChange={(e) => current && setFile({ ...current, confirmed: e.target.checked })}
                  />
                  {w.confirm}
                </label>
              )}
              <SaveButton
                key={String(outdated)}
                className="primary"
                disabled={
                  working || (!restorePending && (pending || outdated || unverified || (needsExport && !current?.confirmed)))
                }
                command={restorePending
                  ? { type: 'sync' }
                  : { type: 'restore', confirmed: true, exportedRevision: current?.revision ?? null }}
                refused={(cause) => {
                  if (cause === 'EXPORT_OUTDATED') setFile('outdated')
                }}
                done={(r) => {
                  if (r?.type === 'Restored') {
                    home()
                    notify(s.backup_restore_success_title)
                  }
                }}
              >
                {restorePending ? w.retry : s.backup_confirm_restore_button}
              </SaveButton>
              <small>{restorePending ? w.restorePending : 'برگرداندن پشتیبان فقط با اینترنت انجام می‌شود.'}</small>
              {!restorePending && (
                <SaveButton command={{ type: 'cancelImport' }} done={() => remember(null)}>
                  {s.cancel}
                </SaveButton>
              )}
            </>
          ) : (
            <form
              onSubmit={async (e) => {
                e.preventDefault()
                if (working) return
                const form = e.currentTarget,
                  data = new FormData(form)
                setWorking(true)
                if (current) setFile({ ...current, confirmed: false })
                try {
                  const file = await (data.get('file') as File).arrayBuffer()
                  const result = await submit({ type: 'inspect', file, password: String(data.get('key')) })
                  if (result?.type === 'Valid') remember(result.info)
                } catch {
                  report(s.backup_fail_file_unavailable)
                } finally {
                  setWorking(false)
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
              {note}
            </form>
          )}
        </section>
      </main>
    </>
  )
}
