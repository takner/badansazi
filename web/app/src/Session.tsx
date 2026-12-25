import { available, upcoming } from './availability'
import { ExtraScreen, Posture } from './Extras'
import { useState, useEffect, useMemo } from 'react'
import type {
  ActiveSession,
  BodyArea,
  Command,
  Exercise,
  PlannedSlot,
  SetPosition,
  SetRating,
  SetRecord,
  SetTarget,
} from './core/contract'
import {
  s,
  label,
  fmt,
  assisted,
  loadLabel,
  shown,
  entry,
  recordText,
  caution,
  reason,
  exerciseName,
  repsText,
} from './labels'
import { clock, fa, grams, count, kg } from './input'
import { Choices, Dock, Icon, Numeric, Sheet, useApp } from './ui'
import { Cues } from './History'
import { Picture } from './Picture'
import { names } from './Muscles'
import './set.css'
import { cardio, FinishButton, Substitutes } from './Plan'
import { w } from './web'

type Panel = 'pain' | 'skip' | 'sets' | SetRecord | Exercise[] | null
const ratings: Record<SetRating, string> = { EASY: s.rating_easy, OK: s.rating_ok, HARD: s.rating_hard }
function Pain({
  close,
  submit,
  exercise,
}: {
  close: () => void
  submit: (area: BodyArea, note: string) => void
  exercise: Exercise
}) {
  const [area, set] = useState<BodyArea>('SHOULDER'),
    [note, write] = useState('')
  return (
    <Sheet close={close} title={fmt(s.pain_sheet_title, exercise.nameFa)}>
      <section className="danger">
        <b>{s.pain_sheet_warning_title}</b>
        بقیهٔ ست‌های این حرکت را متوقف می‌کنیم و وزنه را بالا نمی‌بریم. اگر حرکت جایگزین مجاز باشد، نشانت
        می‌دهیم.
      </section>
      <b>{s.pain_sheet_pick_area}</b>
      <Choices
        value={area}
        pick={set}
        items={{
          NECK: s.area_neck,
          SHOULDER: s.area_shoulder,
          ELBOW: s.area_elbow,
          WRIST: s.area_wrist,
          CHEST: s.area_chest,
          UPPER_BACK: s.area_upper_back,
          LOWER_BACK: s.area_lower_back,
          HIP: s.area_hip,
          KNEE: s.area_knee,
          ANKLE: s.area_ankle,
          OTHER: s.area_other,
        }}
      />
      <label>
        {s.pain_sheet_note_label}
        <textarea
          placeholder={s.pain_sheet_note_placeholder}
          value={note}
          onChange={(e) => write(e.target.value)}
        />
      </label>
      <button className="red" onClick={() => submit(area, note)}>
        {s.pain_sheet_submit}
      </button>
      <small>{s.pain_sheet_footer}</small>
    </Sheet>
  )
}
function useLoadStep(
  exercise: Exercise,
  equipmentId: string,
  load: string,
  setLoad: React.Dispatch<React.SetStateAction<string>>,
  locked = false,
) {
  const { state, send, notify } = useApp()
  const gear = state.equipment.find((item) => item.id === equipmentId)
  const input = grams(load)
  const conversion = input == null ? null : entry(state, exercise, input, true, gear)
  const [confirmed, confirm] = useState<string | null>(null)
  useEffect(() => confirm(null), [load])
  const high = !locked && conversion?.high && confirmed !== load
  const suggestion =
    high && assisted(exercise) ? (
      <aside>کمک از محدودهٔ دستگاه بیشتر است.</aside>
    ) : high ? (
      <button className="danger" onClick={() => confirm(load)}>
        {fmt(s.keypad_high_weight_confirm_btn, load)}
      </button>
    ) : conversion?.nearest != null ? (
      <button
        onClick={(event) => {
          // The numeric keyboard can scroll the heading offscreen. Return to
          // the exercise and both fields when the suggestion collapses.
          event.currentTarget.closest('main.entry')?.scrollTo(0, 0)
          setLoad(kg(conversion.nearest))
        }}
      >
        {assisted(exercise)
          ? 'کمک پیشنهادی دستگاه · ' + kg(conversion.nearest) + ' کیلو کمک'
          : fmt(s.keypad_nearest_suggestion, kg(conversion.nearest))}
      </button>
    ) : null
  async function step(up: boolean) {
    const fromGrams = conversion?.stored ?? gear?.minGrams
    if (fromGrams == null) return
    if (!load && gear && assisted(exercise)) {
      setLoad(kg(up ? gear.stepGrams : 0))
      return
    }
    if (!load && gear) {
      setLoad(shown(state, exercise, gear.minGrams))
      return
    }
    const r = await send({ type: 'loadStep', equipmentId, fromGrams, up: assisted(exercise) ? !up : up })
    if (r?.type === 'LoadStep') {
      if (r.grams == null) notify(w.unavailable)
      else setLoad((current) => (current === load ? shown(state, exercise, r.grams) : current))
    }
  }
  return { step, suggestion, loadGrams: high ? null : (conversion?.stored ?? null) }
}
// The web core fixes this lift's target. Keep the supplied load and
// leave only the repetition field editable.
function bodyweightOnly(e: Exercise) {
  return e.id === 'back_extension_45'
}
function weightButton(e: Exercise, up: boolean) {
  if (assisted(e)) return up ? 'کمک بیشتر، آسان‌تر' : 'کمک کمتر، سخت‌تر'
  return up ? s.cd_increase_weight : s.cd_decrease_weight
}
function Help({ exercise, load }: { exercise: Exercise; load: string }) {
  return assisted(exercise) ? (
    <small className="help center">
      <strong>{load && load + ' کیلو کمک · '}</strong>کمک بیشتر، حرکت آسان‌تر
    </small>
  ) : null
}
function Edit({ record: r, close }: { record: SetRecord; close: () => void }) {
  const { state, send } = useApp()
  const e = state.catalog[r.exerciseId].exercise
  const [load, setLoad] = useState(shown(state, e, r.loadGrams)),
    [values, setValues] = useState(r.reps.map(fa)),
    [rating, setRating] = useState(r.rating)
  const { step, suggestion, loadGrams } = useLoadStep(e, r.equipmentId, load, setLoad)
  const [deleting, set] = useState(false)
  const reps = values.map(count)
  async function save() {
    if (rating && loadGrams != null && reps.every((v) => v != null)) {
      if (await send({ type: 'editSet', setId: r.id, loadGrams, reps, rating })) close()
    }
  }
  return (
    <Sheet close={close} title={fmt(s.edit_set_title, exerciseName(state, r.exerciseId))}>
      {bodyweightOnly(e) ? (
        <b>با وزن بدن، بدون وزنه</b>
      ) : (
        <>
          <div className="row">
            <b className="grow">{s.session_weight_header}</b>
            <b className="accent">{loadLabel(state, r.loadType, loadGrams, e)}</b>
          </div>
          <div className="row">
            <button aria-label={weightButton(e, true)} onClick={() => step(true)}>
              +
            </button>
            <Numeric title={s.session_weight_header} value={load} decimal set={setLoad} />
            <button aria-label={weightButton(e, false)} onClick={() => step(false)}>
              −
            </button>
          </div>
          {suggestion}
          <Help exercise={e} load={load} />
          {r.loadType === 'BODYWEIGHT' && !assisted(e) && (
            <button onClick={() => setLoad(sign(load))}>{s.keypad_toggle_sign}</button>
          )}
        </>
      )}
      {values.map((v, i) => {
        const title = values.length === 1 ? s.session_reps_header : fmt(s.edit_set_part_label, i + 1)
        const update = (value: string) => setValues(values.map((old, j) => (i === j ? value : old)))
        return (
          <div className="row" key={i}>
            <span className="edit-label">{title}</span>
            <button aria-label={s.cd_increase_reps} onClick={() => update(fa((count(v) ?? 0) + 1))}>
              +
            </button>
            <Numeric title={title} value={v} set={update} />
            <button
              aria-label={s.cd_decrease_reps}
              onClick={() => update(fa(Math.max(0, (count(v) ?? 0) - 1)))}
            >
              −
            </button>
          </div>
        )
      })}
      <Choices items={ratings} value={rating} pick={setRating} />
      <button
        className="primary"
        disabled={!rating || loadGrams === null || reps.includes(null)}
        onClick={save}
      >
        {s.edit_set_save}
      </button>
      {deleting ? (
        <div className="grid cols2">
          <button
            className="red"
            onClick={async () => {
              if (await send({ type: 'deleteSet', setId: r.id })) close()
            }}
          >
            {s.edit_set_delete}
          </button>
          <button onClick={() => set(false)}>{s.cancel}</button>
        </div>
      ) : (
        <button onClick={() => set(true)}>{s.edit_set_delete}</button>
      )}
    </Sheet>
  )
}
function sign(raw: string) {
  return raw.startsWith('-') ? raw.slice(1) : '-' + raw
}
function Rest({ a, edit }: { a: ActiveSession; edit: (r: SetRecord) => void }) {
  const {
    left,
    status,
    state: { timer },
    send,
  } = useApp()
  const last = a.records.findLast((r) => !r.position.isWarmup && r.status === 'DONE')
  if (timer.type !== 'Running') return null
  return (
    <footer className="timer">
      <div className="row">
        <b className="grow">
          {status ? (
            <span aria-hidden="true" className="saved">
              {status}
            </span>
          ) : timer.kind === 'REST' ? (
            'استراحت بین ست‌ها'
          ) : (
            label('timer_' + timer.kind + '_label')
          )}
        </b>
        <strong role="timer" dir="ltr">
          {clock(left)}
        </strong>
      </div>
      <progress max={timer.totalSeconds} value={left} aria-label={s.timer_rest_label} />
      {a.restMove && <Posture key={a.restMove.id} item={a.restMove} />}
      <div className="row adjust-time">
        <button onClick={() => send({ type: 'adjust', seconds: -30 })}>{s.timer_minus_30}</button>
        <button onClick={() => send({ type: 'adjust', seconds: 30 })}>{s.timer_plus_30}</button>
        <button className="soft grow" aria-label={s.timer_skip} onClick={() => send({ type: 'skip' })}>
          {s.timer_skip}
        </button>
      </div>
      {(last || a.undoPosition) && (
        <div className="row">
          {a.undoPosition && (
            <button className="grow" onClick={() => send({ type: 'undo', at: a.undoPosition! })}>
              {s.timer_undo_last}
            </button>
          )}
          {last && (
            <button className="grow" onClick={() => edit(last)}>
              {s.timer_edit_last}
            </button>
          )}
        </div>
      )}
    </footer>
  )
}
type EntryProps = { a: ActiveSession; at: SetPosition; slot: PlannedSlot; target: SetTarget }
function Log({
  at,
  slot,
  loadGrams,
  reps,
}: {
  at: SetPosition
  slot: PlannedSlot
  loadGrams: number | null
  reps: number | null
}) {
  const { send, busy, state } = useApp()
  const [armed, set] = useState(false)
  useEffect(() => {
    const id = setTimeout(() => set(true), 400)
    return () => clearTimeout(id)
  }, [])
  const part = at.clusterPart,
    parts = slot.clusterPattern
  const more = part != null && parts && part < parts.length - 1
  const finished = state.timer.type === 'Finished'
  const disabled = !armed || busy || loadGrams === null || reps === null
  function log(rating?: SetRating) {
    if (disabled || loadGrams === null || reps === null) return
    const entry = { at, loadGrams, reps }
    if (rating) void send({ ...entry, type: part == null ? 'logSet' : 'finishCluster', rating })
    else void send({ ...entry, type: at.isWarmup ? 'logWarmup' : 'logClusterPart' })
  }
  return (
    <Dock>
      <small className="center">
        {at.isWarmup
          ? s.session_warmup_hint
          : more
            ? finished
              ? s.session_cluster_ready
              : s.session_cluster_part_hint
            : part != null
              ? finished
                ? s.session_cluster_last_ready
                : s.session_cluster_last_hint
              : finished
                ? s.timer_finished_banner
                : 'این ست چطور بود؟'}
      </small>
      {at.isWarmup || more ? (
        <button className="primary" disabled={disabled} onClick={() => log()}>
          {at.isWarmup ? s.session_warmup_done : fmt(s.session_cluster_part_done, part! + 1, parts!.length)}
        </button>
      ) : (
        <div className="grid cols3 ratings">
          {(Object.keys(ratings) as SetRating[]).map((k) => (
            <button key={k} aria-label={ratings[k]} className={k} disabled={disabled} onClick={() => log(k)}>
              {ratings[k]}
              <span className="effort" aria-hidden="true">
                <i />
                <i />
                <i />
              </span>
            </button>
          ))}
        </div>
      )}
    </Dock>
  )
}
function Entry({
  a,
  at,
  slot,
  target,
  actions,
  edit,
}: { actions: React.ReactNode; edit: (r: SetRecord) => void } & EntryProps) {
  const { state, go, send, left } = useApp()
  const e = slot.exercise,
    gear = state.equipment.find((item) => item.id === slot.equipmentId),
    pattern = slot.clusterPattern
  const [load, setLoad] = useState(shown(state, e, target.loadGrams)),
    [raw, setRaw] = useState(fa(target.reps))
  const [dismissed, dismiss] = useState(false)
  useEffect(() => {
    function reveal() {
      const field = document.activeElement
      if (field?.matches('.entry input')) field.scrollIntoView({ block: 'nearest' })
    }
    window.addEventListener('resize', reveal)
    return () => window.removeEventListener('resize', reveal)
  }, [])
  const reps = count(raw),
    locked = a.pendingClusterReps.length > 0
  const prior = useMemo(() => {
    for (const past of state.history) {
      if (past.id === a.id) continue
      const records = past.records.filter(
        (r) =>
          r.exerciseId === e.id &&
          r.equipmentId === slot.equipmentId &&
          !r.position.isWarmup &&
          r.status === 'DONE',
      )
      if (records.length) return records
    }
  }, [state.history, a.id, e.id, slot.equipmentId])
  const last =
    target.reason.code === 'PREVIOUS_SET_THIS_SESSION'
      ? a.records.findLast(
          (r) => !r.position.isWarmup && r.status === 'DONE' && r.position.slotOrder === at.slotOrder,
        )
      : (prior?.find((r) => r.position.setIndex === (at.isWarmup ? 0 : at.setIndex)) ?? prior?.[0])
  const part = at.clusterPart,
    warm = a.preview.warmup,
    question = target.dropQuestion
  const { step, suggestion, loadGrams } = useLoadStep(e, slot.equipmentId, load, setLoad, locked)
  const next = upcoming(a)
  const meaning = loadLabel(state, e.loadType, loadGrams, e, gear?.barWeightGrams)
  return (
    <>
      <main className="entry">
        <button
          className="bare stage"
          aria-label={'راهنمای ' + e.nameFa}
          onClick={() => go({ exercise: e.id, visit: { id: a.id, slot: slot.order, source: 'current' } })}
        >
          <span className="name">{e.nameFa}</span>
          <span className="stage-info">
            <Icon name="Info" />
          </span>
          <Picture id={e.id} motion />
        </button>
        {part != null && pattern ? (
          <div className="cluster row">
            <b className="grow">
              {fmt(s.session_cluster_strip, at.setIndex + 1, slot.plannedSets, part + 1, pattern.length)}
            </b>
            {pattern.map((n, i) => (
              <span key={i} className={i === part ? 'current' : ''}>
                {fa(a.pendingClusterReps[i] ?? n)}
              </span>
            ))}
          </div>
        ) : at.isWarmup ? (
          <b className="accent">
            گرم‌کردن {fa(at.setIndex + 1)} از {fa(warm?.ramp.length ?? slot.plannedSets)}
          </b>
        ) : (
          <div className="row set-count">
            <b className="grow">
              ست {fa(at.setIndex + 1)} از {fa(slot.plannedSets)}
            </b>
            {Array.from({ length: slot.plannedSets }, (_, i) => (
              <i key={i} className={i === at.setIndex ? 'now' : i < at.setIndex ? 'done' : ''} />
            ))}
          </div>
        )}
        {at.isWarmup && warm && at.setIndex === 0 && !dismissed && (
          <section className="row cardio">
            <div className="grow">
              <b>اول گرم کن</b>
              <p>{cardio(warm)}</p>
            </div>
            <button onClick={() => dismiss(true)}>{s.session_warmup_cardio_skip}</button>
          </section>
        )}
        {question && (
          <section>
            <h3>{s.drop_card_title}</h3>
            {s.drop_prompt}
            {(['KEEP', 'LIGHTER'] as const).map((choice) => {
              const option = choice === 'KEEP' ? question.keep : question.lighter
              return (
                <button key={choice} onClick={() => send({ type: 'answerDrop', at, question, choice })}>
                  {choice === 'KEEP' ? s.drop_keep_title : s.drop_lighter_title}
                  {option.loadGrams == null
                    ? fmt(s.drop_option_detail_no_load, option.sets, option.reps)
                    : fmt(
                        s.drop_option_detail,
                        shown(state, e, option.loadGrams) +
                          (assisted(e) ? ' کیلو کمک' : ' ' + s.unit_kg_short + ' ' + meaning),
                        option.sets,
                        option.reps,
                      )}
                </button>
              )
            })}
            <small>{s.drop_manual_hint}</small>
          </section>
        )}
        {left > 0 && <small className="center next-hint">می‌توانی ست بعد را همین حالا تغییر بدهی.</small>}
        <div className="grid cols2 fields">
          {(['weight', 'reps'] as const).map((field) => {
            const weight = field === 'weight',
              title = weight
                ? s.session_weight_header
                : part != null
                  ? fmt(s.session_reps_cluster_header, part + 1)
                  : s.session_reps_header
            if (weight && bodyweightOnly(e))
              return (
                <section key={field} className="stepper fixed">
                  <Icon name="Body" />
                  <b>با وزن بدن</b>
                  <small>بدون وزنه</small>
                </section>
              )
            const controls = (up: boolean) => (
              <button
                disabled={weight && locked}
                aria-label={weight ? weightButton(e, up) : up ? s.cd_increase_reps : s.cd_decrease_reps}
                onClick={() => (weight ? step(up) : setRaw(fa(Math.max(0, (reps ?? 0) + (up ? 1 : -1)))))}
              >
                {up ? '+' : '−'}
              </button>
            )
            return (
              <section key={field} className="stepper">
                <b>
                  {weight && assisted(e) ? 'کمک دستگاه' : title}
                  {weight && !assisted(e) && ' (کیلوگرم)'}
                </b>
                <Numeric
                  title={title}
                  decimal={weight}
                  locked={weight && locked}
                  value={weight ? load : raw}
                  set={weight ? setLoad : setRaw}
                  hint={s.load_empty_dash}
                />
                <small>
                  {weight
                    ? locked
                      ? s.cluster_load_locked
                      : meaning
                    : pattern && !at.isWarmup
                      ? repsText(pattern)
                      : fa(e.repMin) + ' تا ' + fa(e.repMax) + ' تکرار'}
                </small>
                <div className="grid cols2">
                  {controls(true)}
                  {controls(false)}
                </div>
              </section>
            )
          })}
        </div>
        {!locked && suggestion}
        <Help exercise={e} load={load} />
        {e.loadType === 'BODYWEIGHT' && !assisted(e) && !bodyweightOnly(e) && !locked && (
          <button onClick={() => setLoad(sign(load))}>{s.keypad_toggle_sign}</button>
        )}
        {!load && !locked && <small className="center">{s.load_empty_hint}</small>}
        {next === 'blocked' ? (
          <small className="next-hint">{w.nextBlocked}</small>
        ) : (
          next && (
            <button
              className="bare upcoming"
              onClick={() =>
                go({ exercise: next.exercise.id, visit: { id: a.id, slot: next.slotOrder, source: 'next' } })
              }
            >
              <Picture id={next.exercise.id} />
              <span className="grow">
                <small>بعدی · {names[next.muscle]}</small>
                {next.exercise.nameFa}
              </span>
              <Icon name="Next" />
            </button>
          )
        )}
        {actions}
        <div className="reason">
          {last ? (
            <b>{recordText(last, state, true)}</b>
          ) : !last && at.setIndex === 0 ? (
            <b>{s.session_first_log_title}</b>
          ) : null}
          <small>{reason(target.reason, state)}</small>
        </div>
        {!at.isWarmup && (
          <section>
            <Cues exercise={e} />
          </section>
        )}
        <FinishButton title={s.session_finish_btn} />
      </main>
      {left > 0 ? <Rest a={a} edit={edit} /> : <Log at={at} slot={slot} loadGrams={loadGrams} reps={reps} />}
    </>
  )
}
// Let the engine choose the first permitted replacement for a retired lift.
// The swap itself is revalidated against the saved position when tapped.
function Replacement({ a, at }: { a: ActiveSession; at: SetPosition }) {
  const { state, send, busy } = useApp()
  const [choice, setChoice] = useState<Exercise | null>()
  useEffect(() => {
    let mounted = true
    void send({ type: 'substitutes', sessionType: a.preview.type, slotOrder: at.slotOrder, swaps: {} }).then(
      (result) => {
        if (mounted && result?.type === 'Substitutes')
          setChoice(result.exercises.find((e) => !e.careful) ?? null)
      },
    )
    return () => {
      mounted = false
    }
  }, [a.id, a.preview.type, at.slotOrder])
  if (choice === undefined) return null
  if (!choice || !available(state, choice.id)) return <p>{s.sub_sheet_empty}</p>
  return (
    <section className="replacement">
      <div className="row">
        <Picture id={choice.id} />
        <div className="grow">
          <small>پیشنهاد جایگزین</small>
          <h3>{choice.nameFa}</h3>
        </div>
      </div>
      <button
        className="primary"
        disabled={busy}
        onClick={() => send({ type: 'swap', at, exerciseId: choice.id })}
      >
        <Icon name="Swap" /> جایگزین کن
      </button>
    </section>
  )
}

function RecordedSets({
  a,
  close,
  edit,
  includeWarmups = false,
}: {
  a: ActiveSession
  close: () => void
  edit: (r: SetRecord) => void
  includeWarmups?: boolean
}) {
  const { state, send, busy } = useApp()
  const remote = state.sync.otherDeviceActive
  const rows = a.records.filter((r) => r.status === 'DONE' && (includeWarmups || !r.position.isWarmup))
  return (
    <Sheet title={s.edit_list_title} close={close}>
      {!rows.length && <p>{s.edit_list_empty}</p>}
      {remote && rows.some((r) => !r.position.isWarmup) && (
        <button className="soft" disabled={busy} onClick={() => send({ type: 'takeOver' })}>
          برای ویرایش به این دستگاه منتقل کن
        </button>
      )}
      {rows.map((r) => (
        <section key={r.id}>
          <b>{exerciseName(state, r.exerciseId)}</b>
          <span>
            {!r.position.isWarmup && 'ست ' + fa(r.position.setIndex + 1) + ' · '}
            {recordText(r, state)}
          </span>
          {!remote && !r.position.isWarmup && <button onClick={() => edit(r)}>{s.edit_btn}</button>}
        </section>
      ))}
    </Sheet>
  )
}

export function ExpiredVisit({ a }: { a: ActiveSession }) {
  const { send, home, busy } = useApp()
  const [panel, set] = useState<'sets' | SetRecord | null>(null)
  const day = new Intl.DateTimeFormat('fa-IR', { weekday: 'long' }).format(new Date(a.startedAt))
  const saved = a.records.some((r) => r.status === 'DONE')
  return (
    <main className="expired-visit">
      <section>
        <span className="visit-icon">
          <Icon name="History" />
        </span>
        <h1>تمرین {day} باز مانده بود.</h1>
        {saved && <p>ست‌هایی که زدی ذخیره شده‌اند.</p>}
        <button
          className="primary"
          disabled={busy}
          onClick={async () => {
            const result = await send({ type: 'finish' })
            if (result?.type === 'Finished') home()
          }}
        >
          {w.closeVisit}
        </button>
        {saved && (
          <button className="subtle accent" onClick={() => set('sets')}>
            {a.records.some((r) => r.status === 'DONE' && !r.position.isWarmup)
              ? w.checkSets
              : 'دیدن ست‌های گرم‌کردن'}
          </button>
        )}
      </section>
      {panel === 'sets' && <RecordedSets a={a} close={() => set(null)} edit={set} includeWarmups />}
      {panel && panel !== 'sets' && <Edit record={panel} close={() => set('sets')} />}
    </main>
  )
}

export function Session({ a }: { a: ActiveSession }) {
  const { state, send, home, left, prefs, go } = useApp()
  const [panel, set] = useState<Panel>(null)
  const { position: at, currentSlot: slot, target, preview } = a
  const e = slot?.exercise
  const close = () => set(null)
  async function submit(command: Command) {
    const r = await send(command)
    if (r?.type === 'Substitutes') set(r.exercises)
    else if (r) close()
  }
  const swap = () =>
    at && submit({ type: 'substitutes', sessionType: preview.type, slotOrder: at.slotOrder, swaps: {} })
  const skip = () => at && submit({ type: 'skipSlot', at })
  // The core owns eligibility, timing and order, even across reloads.
  const extra = a.extras.find((item) => item.state === 'OPEN')
  if (extra)
    return (
      <>
        <ExtraScreen key={extra.id} item={extra} duringRest={left > 0} />
        {left > 0 && <Rest a={a} edit={set} />}
        {panel && typeof panel === 'object' && !Array.isArray(panel) && <Edit record={panel} close={close} />}
      </>
    )
  const sets = <button onClick={() => set('sets')}>{s.session_history_btn}</button>
  const actions = (
    <div className="row actions">
      <button className="soft" onClick={swap}>
        <Icon name="Swap" />
        {!target && e?.careful ? 'گزینه‌های دیگر' : s.session_swap_btn}
      </button>
      <button onClick={() => set('skip')}>{s.session_skip_btn}</button>
      {target && sets}
      {target && !at?.isWarmup && prefs.notifications !== 'ON' && (
        <button aria-label="تنظیمات هشدار" onClick={() => go('settings')}>
          <Icon name="Bell" />
          تنظیمات هشدار
        </button>
      )}
    </div>
  )
  return (
    <>
      <header className="sessionBar">
        <button className="bare" aria-label={w.backToday} onClick={home}>
          <Icon name="ArrowForwardRtl" />
        </button>
        <div className="grow">
          {slot && (
            <b>
              حرکت {fa(preview.slots.findIndex((x) => x.order === slot.order) + 1)} از{' '}
              {fa(preview.slots.length)} <span className="current-muscle">{names[slot.exercise.muscle]}</span>
            </b>
          )}
        </div>
        {at && target && !a.awaitingPainDecision && (
          <button className="danger chip" onClick={() => set('pain')}>
            <Icon name="AlertTriangle" />
            {s.pain_button}
          </button>
        )}
      </header>
      <progress aria-label={w.progress} max={a.plannedWorkSets || 1} value={a.doneWorkSets} />
      {a.painEvents.length > 0 && <small className="pause-note">{w.painPause}</small>}
      {!at || !slot ? (
        <>
          <main className="empty">
            <Icon name="Check" />
            <h2>{s.session_all_done_title}</h2>
            {s.session_all_done_body}
            {sets}
            <FinishButton title={s.session_finish_and_summary} />
          </main>
          {left > 0 && <Rest a={a} edit={set} />}
        </>
      ) : a.awaitingPainDecision ? (
        <main>
          <section className="danger">
            <h2>{s.session_awaiting_pain_title}</h2>
            {s.session_awaiting_pain_body}
          </section>
          <button className="primary" onClick={swap}>
            {s.session_choose_substitute}
          </button>
          <button onClick={skip}>{s.session_skip_slot_after_pain}</button>
          <FinishButton title={s.session_finish_btn} />
        </main>
      ) : !target ? (
        <main>
          <h2>{slot.exercise.nameFa}</h2>
          <aside className={slot.exercise.careful ? 'retired' : undefined}>
            {slot.exercise.careful
              ? 'دیگر پیشنهادش نمی‌کنیم چون ' + caution[slot.exercise.careful]
              : s.log_fail_exercise_unavailable}
          </aside>
          {upcoming(a) === 'blocked' && <small className="next-hint">{w.nextBlocked}</small>}
          {slot.exercise.careful && <Replacement a={a} at={at} key={slot.order} />}
          {actions}
          <FinishButton title={s.session_finish_btn} />
        </main>
      ) : (
        <Entry
          key={JSON.stringify([at, target.loadGrams, target.reps, state.onboarding.gym?.dumbbellMode])}
          a={a}
          slot={slot}
          at={at}
          target={target}
          actions={actions}
          edit={set}
        />
      )}
      {left > 0 && at && slot && !target && <Rest a={a} edit={set} />}
      {panel === 'pain' && at && e && (
        <Pain
          exercise={e}
          close={close}
          submit={(area, note) => submit({ type: 'reportPain', at, area, noteFa: note.trim() || null })}
        />
      )}
      {panel === 'skip' && e && (
        <Sheet title={s.skip_slot_confirm_title} close={close}>
          <p>{fmt(s.skip_slot_confirm_body, e.nameFa)}</p>
          <button className="primary" onClick={skip}>
            {s.skip_slot_confirm_yes}
          </button>
        </Sheet>
      )}
      {panel === 'sets' && <RecordedSets a={a} close={close} edit={set} />}
      {panel &&
        typeof panel === 'object' &&
        (Array.isArray(panel) ? (
          at &&
          e && (
            <Substitutes
              items={panel}
              current={e}
              close={close}
              skip={() => set('skip')}
              choose={(item) => submit({ type: 'swap', at, exerciseId: item.id })}
            />
          )
        ) : (
          <Edit record={panel} close={close} />
        ))}
    </>
  )
}
