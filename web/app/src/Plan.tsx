import { SaveButton, useCommand } from './SaveButton'
import { alternativeAvailable, available } from './availability'
import { ExtraList, HomeCard } from './Extras'
import { Fragment, useEffect, useRef, useState } from 'react'
import type {
  BodyMuscle,
  Result,
  DayFocus,
  DayMuscle,
  DayPlan,
  Exercise,
  SessionPreview,
  SetPosition,
  WarmupPlan,
} from './core/contract'
import { s, label, fmt, assisted, loadLabel, reason, exerciseName, equipmentName, shown } from './labels'
import { clock, fa } from './input'
import { Dock, Icon, Sheet, useApp } from './ui'
import { Gate, Notices } from './Health'
import { w } from './web'
import { ago, Figure, Level, MuscleSheet, names, partNames, type PlanChange } from './Muscles'
import { Picture } from './Picture'
import { Video } from './Video'
import './plan.css'
import { ProgramHeading, ProgramPlaces } from './Weekly'

export function cardio(plan: WarmupPlan) {
  const names = {
    TREADMILL_WALK: s.warmup_activity_treadmill,
    STATIONARY_BIKE: s.warmup_activity_bike,
    ELLIPTICAL: 'الپتیکال',
    STANDING_MARCH: s.warmup_activity_march,
  }
  return plan.activities.length
    ? fa(plan.cardioMinutes) +
        ' دقیقه ' +
        plan.activities.map((a) => names[a]).join(w.or) +
        '، بعد مفصل‌ها را ایستاده حرکت بده.'
    : s.warmup_cardio_fallback_body
}
export function FinishButton({ title }: { title: string }) {
  const {
    state: { active: a },
    go,
    home,
  } = useApp()
  const [confirm, set] = useState(false)
  function finish(result: Result) {
    if (result?.type === 'Finished') {
      if (result.summary) go({ summary: result.summary })
      else home()
    }
  }
  if (!a) return null
  return (
    <>
      {a.hasUnfinishedWork ? (
        <button onClick={() => set(true)}>{title}</button>
      ) : (
        <SaveButton command={{ type: 'finish' }} done={finish}>
          {title}
        </SaveButton>
      )}
      {confirm && (
        <Sheet title={s.finish_session_title} close={() => set(false)}>
          <p>{fmt(s.finish_session_body, a.doneWorkSets, a.plannedWorkSets)}</p>
          <SaveButton className="primary" command={{ type: 'finish' }} done={finish}>
            {s.finish_session_confirm}
          </SaveButton>
          <button onClick={() => set(false)}>{s.finish_session_continue}</button>
        </Sheet>
      )}
    </>
  )
}
function Empty() {
  const { go } = useApp()
  return (
    <section className="empty">
      <Icon name="Dumbbell" />
      <h2>{s.preview_empty_title}</h2>
      <p>{s.preview_empty_body}</p>
      <button onClick={() => go('equipment')}>{s.home_open_equipment_btn}</button>
      <button onClick={() => go('health')}>{s.home_open_health_btn}</button>
    </section>
  )
}
export function Substitutes({
  current,
  items: options,
  at,
  skip,
  close,
}: {
  current: Exercise
  items: Exercise[]
  at: SetPosition
  skip?: () => void
  close: () => void
}) {
  const { state } = useApp()
  const items = options.filter((e) => !e.careful && alternativeAvailable(state, e.id))
  return (
    <Sheet title={fmt(s.sub_sheet_title_muscle, names[current.muscle])} close={close}>
      <b className="accent">{fmt(s.sub_sheet_current_label, current.nameFa)}</b>
      <small>{s.sub_sheet_subtitle}</small>
      {!items.length ? (
        <aside>{s.sub_sheet_empty}</aside>
      ) : (
        <small>{fmt(s.sub_sheet_count, items.length)}</small>
      )}
      {items.map((e) => (
        <section className="swap" key={e.id}>
          <div className="row">
            <Picture id={e.id} />
            <div className="grow">
              <h3>{e.nameFa}</h3>
              <p>
                {equipmentName(state, e.equipmentType)} · {fmt(s.session_reps_range, e.repMin, e.repMax)}
              </p>
              <small>{loadLabel(state, e.loadType, null, e)}</small>
            </div>
            <SaveButton className="primary chip" command={{ type: 'swap', at, exerciseId: e.id }} done={close}>
              {s.sub_sheet_select}
            </SaveButton>
          </div>
          <Video source={e} />
        </section>
      ))}
      {skip && <button onClick={skip}>{s.sub_sheet_skip_slot}</button>}
    </Sheet>
  )
}

function Preparation({ plan: p }: { plan: SessionPreview }) {
  const { state } = useApp()
  const offer = p.deloadOffer
  return (
    <>
      {offer ? (
        <section>
          <h3>{s.deload_card_title}</h3>
          {offer.cause === 'TRAINING_WEEKS' ? s.deload_weeks : s.deload_hard}
          {[true, false].map((accept) => (
            <SaveButton key={String(accept)} command={{ type: 'answerDeload', offer, accept }}>
              {accept ? s.deload_accept : s.deload_decline}
            </SaveButton>
          ))}
        </section>
      ) : (
        p.deload && (
          <aside>
            {p.deload === 'TRAINING_WEEKS' ? s.deload_active_banner_weeks : s.deload_active_banner_hard}
          </aside>
        )
      )}
      {p.healthNotices.map((k) => (
        <aside key={k}>
          {k === 'UNREVIEWED_RULES' ? s.notice_unreviewed_rules : s.notice_discuss_fasting}
        </aside>
      ))}
      {p.painFollowUps.map(({ exerciseId, kind }) => (
        <section className="danger" key={exerciseId}>
          <h3>{s.pain_followup_title}</h3>
          {kind === 'ASK_IF_STILL_IN_PAIN' ? (
            <>
              {fmt(s.pain_followup_ask, exerciseName(state, exerciseId))}
              <div className="grid cols2">
                {[true, false].map((yes) => (
                  <SaveButton
                    key={String(yes)}
                    command={{ type: 'answerStillInPain', exerciseId, yes }}
                  >
                    {yes ? s.pain_followup_yes : s.pain_followup_no}
                  </SaveButton>
                ))}
              </div>
            </>
          ) : (
            <>
              {fmt(s.pain_followup_clinician, exerciseName(state, exerciseId))}
              <SaveButton command={{ type: 'reactivateManually', exerciseId }}>
                {s.pain_followup_reactivate}
              </SaveButton>
            </>
          )}
        </section>
      ))}
      {!!p.removed.length && (
        <section>
          <h3>{s.preview_removed_title}</h3>
          {p.removed.map((r) => (
            <p key={r.order}>
              {exerciseName(state, r.exerciseId)} · {reason(r.reason, state)}
            </p>
          ))}
        </section>
      )}
    </>
  )
}

function NewEquipment() {
  const { state, go } = useApp()
  if (!state.newEquipment?.length) return null
  return (
    <button className="new-equipment" onClick={() => go('equipment')}>
      <Icon name="Dumbbell" />
      <span className="grow">دستگاه‌های تازه به فهرست اضافه شد</span>
      <Icon name="Next" />
    </button>
  )
}

export function Home() {
  const { state, left, go } = useApp()
  const { gate, day, active: a, sync, screening, equipment, muscles } = state
  const visible = !sync.otherDeviceActive && !a && gate.type === 'Open'
  const stale =
    visible &&
    day &&
    (day.muscles.some((group) =>
      group.picked.some(
        (id) =>
          !available(state, id) ||
          !muscles.some((m) => m.muscle === group.muscle && m.level && m.exerciseIds.includes(id)),
      ),
    ) ||
      day.preview.slots.some((slot) => !available(state, slot.exercise.id)))
  const plan = visible && !stale ? day : null
  return (
    <>
      <main className="home">
        {gate.type !== 'Open' ? (
          <>
            <Notices />
            <Gate />
          </>
        ) : (
          !sync.otherDeviceActive &&
          a && (
            <section className="resume">
              {a.target && a.currentSlot && <Picture id={a.currentSlot.exercise.id} />}
              <div className="row">
                <h2 className="grow">
                  {a.resumeConfirmationRequired ? s.session_old_resume_title : s.home_resume_title}
                </h2>
                <span className="badge">{fmt(s.home_resume_sets_logged, a.doneWorkSets)}</span>
              </div>
              <p>
                {label('session_type_' + a.preview.type)}
                {a.target && a.currentSlot && ' · ' + a.currentSlot.exercise.nameFa}
              </p>
              {a.resumeConfirmationRequired && <p>{s.session_old_resume_body}</p>}
              {left > 0 && <b className="accent">{fmt(s.home_resume_timer_running, clock(left))}</b>}
              <button className="primary" onClick={() => go('active')}>
                <Icon name="Play" />
                {s.resume}
              </button>
              <FinishButton title={s.home_finish_as_is} />
            </section>
          )
        )}
        {stale && day && (
          <section>
            <h2>برنامهٔ امروز</h2>
            <p>با تغییر محدودیت‌ها یا اولویت‌ها، بعضی حرکت‌ها را باید عوض کنیم.</p>
            <SaveButton
              className="primary"
              command={{
                  type: 'planDay',
                  variant: day.variant,
                  focus: day.focus === 'CUSTOM' ? undefined : day.focus,
                  picks: null,
                }}
            >
              دیدن برنامهٔ تازه
            </SaveButton>
          </section>
        )}
        {plan ? <Today key={JSON.stringify([screening, equipment])} day={plan} /> : <NewEquipment />}
        {gate.type === 'Open' && !sync.otherDeviceActive && !a && plan?.advice !== 'REST_ADVISED' && (
          <HomeCard />
        )}
        <div className="home-tools">
          <button className="bare" onClick={() => go('health')}>
            <Icon name="HeartPulse" />
            {s.home_nav_health}
          </button>
          <button className="bare" onClick={() => go('equipment')}>
            <Icon name="Dumbbell" />
            {s.home_nav_equipment}
          </button>
          <button className="bare" onClick={() => go('catalog')}>
            <Icon name="Target" />
            {w.catalog}
          </button>
        </div>
      </main>
      {plan && <Start day={plan} />}
    </>
  )
}
function picks(day: DayPlan) {
  return day.muscles.map(({ muscle, picked }) => ({ muscle, exerciseIds: picked }))
}
function Start({ day }: { day: DayPlan }) {
  const { go, state: { program } } = useApp()
  const { submit, busy, note } = useCommand()
  const [confirm, setConfirm] = useState(false)
  const chosen = picks(day).filter((m) => m.exerciseIds.length)
  const sets = day.preview.slots.reduce((sum, slot) => sum + slot.plannedSets, 0)
  async function start(confirmedSameDay: boolean) {
    const r = await submit(
      { type: 'start', confirmedSameDay, variant: day.variant, picks: chosen,
        ...(program ? { programDay: program.day, timed: program.timed } : {}) },
      undefined,
      () => setConfirm(true),
    )
    if (r?.type === 'Started' || r?.type === 'AlreadyActive') go('active')
  }
  return (
    <Dock>
      <button className="primary start" onClick={() => start(false)} disabled={!sets || busy}>
        <span className="row">
          <Icon name="Play" />
          شروع تمرین
        </span>
        <span>
          {fa(chosen.length)} عضله · {fa(sets)} ست
          {!!sets &&
            day.preview.durationMinutes &&
            ' · ' + fa(day.preview.durationMinutes.replace('..', ' تا ')) + ' دقیقه'}
        </span>
      </button>
      {!confirm && note}
      {confirm && (
        <Sheet title={s.second_session_question} close={() => setConfirm(false)}>
          <button className="primary" onClick={() => start(true)}>
            {s.second_session_confirm}
          </button>
          {note}
        </Sheet>
      )}
    </Dock>
  )
}
function Headline({ days }: { days: number | null }) {
  if (days === null) return <h1>برای اولین تمرین آماده‌ای؟</h1>
  if (days === 0) return <h1>امروز تمرین کردی</h1>
  if (days === 1) return <h1>دیروز تمرین کردی</h1>
  return (
    <h1>
      <strong>{fa(days)}</strong> روز از آخرین تمرینت گذشته
    </h1>
  )
}
const focusNames: Record<DayFocus, string> = {
  FULL_UPPER: 'بالاتنهٔ کامل',
  PUSH: 'سینه، سرشانه و پشت‌بازو',
  PULL: 'پشت، سرشانهٔ پشت و جلوبازو',
  SHOULDERS_ARMS: 'سرشانه و بازو',
  KNEE_AND_BACK: 'زانو و کمر',
  CUSTOM: 'انتخاب خودت',
}
const orderNotes = {
  FIRST_WHILE_FRESH: 'اول تمرین که هنوز انرژی داری',
  AFTER_PRESSES: 'بعد از حرکت‌های پرسی',
  AFTER_PULLS: 'بعد از حرکت‌های کشیدنی',
  SMALL_AFTER_BIG: 'بعد از عضلات بزرگ‌تر',
  TRUNK_LAST: 'آخر تمرین، تا میان‌تنه زود خسته نشود',
}
// A full visit can borrow places from other splits. Keep the focus as the
// picker selection and label today's visit from its actual working lifts.
function visitTitle(day: DayPlan) {
  const groups: Partial<Record<BodyMuscle, string>> = {
    KNEE_QUADS: 'زانو', QUADS: 'زانو', HAMSTRINGS: 'زانو',
    LATS: 'کمر', UPPER_BACK: 'کمر', LOWER_BACK: 'کمر',
    SIDE_DELT: 'سرشانه', FRONT_DELT: 'سرشانه', REAR_DELT: 'سرشانه',
    UPPER_ABS: 'شکم', LOWER_ABS: 'شکم',
  }
  const labels = [...new Set(day.preview.slots.map(({exercise: {muscle}}) => groups[muscle] ?? names[muscle]))]
  if (!labels.length) return 'انتخاب تمرین'
  return labels.length === 1 ? labels[0] : labels.slice(0, -1).join('، ') + ' و ' + labels.at(-1)
}

function RecentVisits({ day }: { day: DayPlan }) {
  const { go, state } = useApp()
  const [choose, setChoose] = useState(false)
  const options = (
    day as DayPlan & {
      focusOptions?: { focus: DayFocus; available: boolean; reason: Parameters<typeof reason>[0] | null }[]
    }
  ).focusOptions
  const format = new Intl.DateTimeFormat('sv-SE')
  const now = new Date()
  const dates = Array.from({ length: 7 }, (_, i) =>
    format.format(new Date(now.getFullYear(), now.getMonth(), now.getDate() - 6 + i)),
  )
  return (
    <>
      <div className="row visits">
        <button
          className="bare grow focus"
          onClick={() => {
            setChoose(true)
          }}
        >
          امروز {visitTitle(day)} <Icon name="Next" />
        </button>
        {choose && (
          <Sheet title="تمرین امروز" close={() => setChoose(false)}>
            {(Object.keys(focusNames) as DayFocus[])
              .filter((k) => k !== 'CUSTOM')
              .map((focus) => {
                const option = options?.find((o) => o.focus === focus)
                const blocked = option?.available === false
                return (
                  <div className="focus-choice" key={focus}>
                    <SaveButton
                      aria-pressed={focus === day.focus}
                      disabled={blocked}
                      command={{ type: 'planDay', variant: day.variant, focus, picks: null }}
                      done={() => setChoose(false)}
                    >
                      {focusNames[focus]}
                    </SaveButton>
                    {blocked && (
                      <small>
                        {option?.reason ? reason(option.reason, state) : 'این تمرین امروز در دسترس نیست.'}
                      </small>
                    )}
                  </div>
                )
              })}
            {state.home?.moves.some((m) => m.state === 'OPEN') && (
              <button
                className="soft"
                onClick={() => {
                  setChoose(false)
                  go('homeRound')
                }}
              >
                امروز خانه‌ام: تمرین خانه <Icon name="Next" />
              </button>
            )}
          </Sheet>
        )}
        <small>۷ روز اخیر</small>
        <span
          className="marks"
          role="img"
          aria-label={fa(day.trainedDays.length) + ' روز تمرین در ۷ روز اخیر'}
        >
          {dates.map((d) => (
            <i key={d} className={day.trainedDays.includes(d) ? 'trained' : ''} />
          ))}
        </span>
      </div>
      {day.advice === 'NONE' && !!day.preview.slots.length && (
        <small>
          {day.focus === 'CUSTOM'
            ? 'این برنامه را خودت چیدی.'
            : day.daysSinceSession === null
              ? 'از اولویت‌های تو شروع می‌کنیم.'
              : 'عضله‌های آماده‌تر در اولویت‌اند.'}
        </small>
      )}
      {day.advice === 'SMALLER_DAY' && (
        <small>{fa(day.daysInRow)} روز پشت سر هم تمرین کردی، امروز کوتاه‌تر است.</small>
      )}
      {day.advice === 'WEEK_FULL' && <small>به هدف این هفته رسیدی، امروز می‌توانی استراحت کنی.</small>}
      {day.advice === 'REST_ADVISED' && (
        <small>{fa(day.daysInRow)} روز پشت سر هم تمرین کردی، امروز استراحت هم خوب است.</small>
      )}
    </>
  )
}
function Today({ day }: { day: DayPlan }) {
  const { state, go, busy } = useApp()
  const [tip, show] = useState(() => !localStorage.getItem('priorityTipSeen'))
  const [adding, setAdding] = useState(false)
  const [selected, choose] = useState<BodyMuscle>()
  const program = state.program
  const current = state.muscles.find((m) => m.muscle === selected)
  const included = (id: BodyMuscle) => day.muscles.some((m) => m.muscle === id && m.picked.length)
  const candidate = current?.exerciseIds.find(
    (id) => available(state, id) && !day.muscles.some((m) => m.picked.includes(id)),
  )
  const hasExercises = state.muscles.some((m) => m.exerciseIds.length)
  const warmup = day.preview.warmup
  const warm = warmup && available(state, warmup.slot.exercise.id) ? warmup : null
  // The core drops a group as soon as its last pick is cleared. Leave its
  // other permitted choices in place for the next tap, outside the plan.
  const [editing, keep] = useState<{ group: DayMuscle; index: number }>()
  useEffect(() => {
    if (day.focus !== 'CUSTOM') keep(undefined)
  }, [day.focus])
  const order = day.muscles.filter((g) => g.picked.length)
  const groups = [...day.muscles]
  if (editing && day.focus === 'CUSTOM' && !groups.some((m) => m.muscle === editing.group.muscle)) {
    const { group, index } = editing
    const status = state.muscles.find((m) => m.muscle === group.muscle)
    const suggestions = group.suggestions.filter(
      ({ exerciseId: id }) =>
        status?.exerciseIds.includes(id) &&
        alternativeAvailable(state, id) &&
        !groups.some((m) => m.picked.includes(id)),
    )
    if (status?.level && !status.blocked && suggestions.length)
      groups.splice(index, 0, { ...group, suggestions })
  }
  const short = day.variant === 'SHORT'
  function update(muscle: BodyMuscle, exerciseIds: string[] | null): PlanChange {
    if (program) {
      const additions = program.additions.filter(p => p.muscle !== muscle)
      if (exerciseIds?.length) additions.push({ muscle, exerciseIds: exerciseIds.slice(-1) })
      return {
        command: { type: 'programDay', day: program.day, additions },
        done: () => { choose(undefined); setAdding(false) },
      }
    }
    const next = picks(day).filter((m) => exerciseIds !== null || m.muscle !== muscle)
    if (exerciseIds) {
      const existing = next.find((m) => m.muscle === muscle)
      if (existing) existing.exerciseIds = exerciseIds
      else next.push({ muscle, exerciseIds })
    }
    return {
      command: { type: 'planDay', variant: day.variant, picks: next },
      done() {
        const index = day.muscles.findIndex((m) => m.muscle === muscle)
        keep(
          exerciseIds?.length === 0 && index >= 0
            ? { group: { ...day.muscles[index], picked: [] }, index }
            : undefined,
        )
        choose(undefined)
        setAdding(false)
      },
    }
  }
  function dismiss() {
    show(false)
    try {
      localStorage.setItem('priorityTipSeen', '1')
    } catch {
      // Dismiss for this visit if browser storage is full.
    }
  }
  // Keep the first exercise photos above the dock when a saved gym
  // already needs attention. The one-time tip follows that first group.
  const deferTip = !!state.newEquipment?.length && day.muscles.length > 0
  const priorityTip = tip && (
    <div className="row tip">
      <button
        className="bare grow"
        onClick={() => {
          dismiss()
          go('muscles')
        }}
      >
        <Icon name="Sliders" />
        اولویت‌ها را در «عضلات» تنظیم کن
      </button>
      <button className="bare" aria-label="بستن راهنما" onClick={dismiss}>
        <Icon name="Close" />
      </button>
    </div>
  )
  return (
    <>
      <div className="day-heading">
        <div className="row">
          <small className="grow">
            {new Intl.DateTimeFormat('fa-IR', {
              weekday: 'long',
              day: 'numeric',
              month: 'long',
            }).format(new Date())}
          </small>
          {!program && <SaveButton
            className="bare shorter"
            role="switch"
            aria-checked={short}
            disabled={busy}
            command={{
                type: 'planDay',
                variant: short ? 'FULL' : 'SHORT',
                focus: day.focus === 'CUSTOM' ? undefined : day.focus,
                picks: null,
              }}
          >
            تمرین کوتاه
            <i />
          </SaveButton>}
        </div>
        {program ? <ProgramHeading program={program} rest={!!day.isFreeDay} /> : day.isFreeDay ? (
          <>
            <h1>امروز روز استراحت توست</h1>
            <small>اگر دوست داری، می‌توانی تمرین کنی.</small>
          </>
        ) : <Headline days={day.daysSinceSession} />}
        {!program && <RecentVisits day={day} />}
        <Figure view="today" choose={choose} />
      </div>
      {day.advice === 'REST_ADVISED' && <HomeCard />}
      <NewEquipment />
      {!deferTip && priorityTip}
      <Preparation plan={day.preview} />
      {!hasExercises ? (
        <Empty />
      ) : (
        !day.preview.slots.length &&
        (program || groups.some((m) => m.suggestions.length) ? (
          <aside>برای شروع، یک حرکت انتخاب کن.</aside>
        ) : (
          <SaveButton command={{ type: 'planDay', variant: day.variant, picks: null }}>
            برگشت به پیشنهاد امروز
          </SaveButton>
        ))
      )}
      {program && <ProgramPlaces program={program} />}
      {!program && groups.map((m, index) => {
        const status = state.muscles.find((x) => x.muscle === m.muscle)
        return (
          <Fragment key={m.muscle}>
            <div className="group">
              <div className="row group-title">
                <button className="bare grow" onClick={() => choose(m.muscle)}>
                  {m.picked.length > 0 && <span className="ordinal">{fa(order.indexOf(m) + 1)}</span>}
                  <h2>{names[m.muscle]}</h2>
                </button>
                <small>
                  <span>اولویت {fa(status?.level ?? m.level)}</span> · <span>{ago(m.daysSince)}</span>
                  {status && !status.ready && <small>در حال استراحت</small>}
                </small>
              </div>
              {m.picked.length
                ? m.why && <small className="order-note">{orderNotes[m.why]}</small>
                : !status?.blocked && <small>می‌توانی حرکت دیگری انتخاب کنی.</small>}
              {status?.blocked ? (
                <aside>{reason(status.blocked, state)}</aside>
              ) : (
                <div className="options">
                  {m.suggestions.map((item) => (
                    <Option
                      key={item.exerciseId}
                      item={item}
                      picked={m.picked.includes(item.exerciseId)}
                      change={update(
                          m.muscle,
                          m.picked.includes(item.exerciseId)
                            ? m.picked.filter((id) => id !== item.exerciseId)
                            : [...m.picked, item.exerciseId],
                      )}
                    />
                  ))}
                </div>
              )}
            </div>
            {deferTip && index === 0 && priorityTip}
          </Fragment>
        )
      })}
      {hasExercises && (
        <button className="add" onClick={() => setAdding(true)}>
          <Icon name="Plus" />
          عضلهٔ دیگر
        </button>
      )}
      {!!day.preview.slots.length && <small>زمان برنامه با استراحت مناسب حساب شده است. بین ست‌ها بسته به سختی ست، آسان ۶۰، مناسب ۹۰ و سنگین ۱۲۰ ثانیه استراحت داری.</small>}
      {warm && (
        <section>
          <h3>
            <Icon name="Flame" /> {s.warmup_preview_title}
          </h3>
          <p>{cardio(warm)}</p>
          {!!warm.ramp.length && (
            <b className="accent">
              {fmt(s.warmup_preview_ramp, warm.ramp.length, warm.slot.exercise.nameFa)}
            </b>
          )}
        </section>
      )}
      <ExtraList
        planned
        items={day.extras.filter((x) => !state.catalog[x.moveId] || available(state, x.moveId))}
      />
      {adding && !current && (
        <Sheet title="عضلهٔ دیگر" close={() => setAdding(false)}>
          <Figure view="today" choose={choose} />
          <div className="muscle-list stack">
            {state.muscles
              .filter((m) => !included(m.muscle))
              .map((m) => (
                <button
                  key={m.muscle}
                  className="bare"
                  data-add-muscle={m.muscle}
                  onClick={() => choose(m.muscle)}
                >
                  <Level level={m.level} />
                  <span className="grow">{names[m.muscle]}</span>
                  <small>{m.level === 0 ? 'خاموش' : ago(m.daysSince)}</small>
                  <Icon name="Next" />
                </button>
              ))}
          </div>
        </Sheet>
      )}
      {current && (
        <MuscleSheet
          item={current}
          pick={program && included(current.muscle) ? undefined : (id) =>
            update(current.muscle, [
              ...(day.muscles.find((m) => m.muscle === current.muscle)?.picked ?? []),
              id,
            ])
          }
          close={() => choose(undefined)}
          remove={included(current.muscle) && (!program || program.additions.some(p=>p.muscle===current.muscle)) ? update(current.muscle, null) : undefined}
          add={!included(current.muscle) && candidate ? update(current.muscle, [candidate]) : undefined}
        />
      )}
    </>
  )
}
function Option({
  item,
  picked,
  change,
}: {
  item: DayMuscle['suggestions'][number]
  picked: boolean
  change: PlanChange
}) {
  const { state, go, busy } = useApp()
  const { exerciseId: id, helper, lastLoadGrams, startLoadGrams } = item
  const load = lastLoadGrams ?? startLoadGrams
  const e = state.catalog[id]?.exercise
  const timer = useRef<number>(undefined)
  const open = () => go({ exercise: id })
  const cancel = () => clearTimeout(timer.current)
  useEffect(() => cancel, [])
  if (!(picked ? available : alternativeAvailable)(state, id)) return null
  const part = item.parts?.[0] ?? e.parts?.[0]
  const sets = picked && state.day?.preview.slots.find(slot => slot.exercise.id === id)?.plannedSets
  return (
    <div className="option">
      <SaveButton
        className="pick"
        data-exercise={e.id}
        aria-pressed={picked}
        disabled={busy}
        {...change}
        onPointerDown={(event) => {
          if (event.isPrimary) timer.current = window.setTimeout(open, 550)
        }}
        onPointerUp={cancel}
        onPointerLeave={cancel}
        onPointerCancel={cancel}
        onContextMenu={(event) => event.preventDefault()}
      >
        <span className="tick">{picked && <Icon name="Check" />}</span>
        <Picture id={id} />
        <span>{e.nameFa}</span>
        {sets && <small>{fa(sets)} ست</small>}
        {part && <small>بیشتر روی {partNames[part]}</small>}
        {helper && <small>عضلهٔ کمکی</small>}
        {load != null && (
          <small>
            {lastLoadGrams === null && 'شروع پیشنهادی '}
            {load === 0 && e.loadType === 'BODYWEIGHT' && !assisted(e)
              ? s.load_bodyweight
              : <>{shown(state, e, load)} {assisted(e) ? 'کیلو کمک' : 'کیلو'}</>}
            {lastLoadGrams === null && e.loadType === 'PER_HAND' && ' ' + loadLabel(state, e.loadType, load, e)}
            {lastLoadGrams === null && e.loadType === 'PLATES_ADDED' && ' ' + s.load_plates_added_short}
          </small>
        )}
      </SaveButton>
      <button className="info bare" aria-label={'راهنمای ' + e.nameFa} onClick={open}>
        <Icon name="Info" />
      </button>
    </div>
  )
}
