import { BestSet } from './Weekly'
import { SaveButton, useCommand } from './SaveButton'
import { alternativeAvailable, upcoming } from './availability'
import { ExtraScreen, Posture } from './Extras'
import { useState, useEffect, useMemo } from 'react'
import type {
  ActiveSession,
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
import { Video, VisitGuide } from './Video'
import { canReportPain, Pain } from './Pain'
import { Picture } from './Picture'
import { names } from './Muscles'
import './set.css'
import { cardio, FinishButton, Substitutes } from './Plan'
import { w } from './web'

type Panel = 'pain' | 'skip' | 'sets' | SetRecord | Exercise[] | null
const ratings: Record<SetRating, string> = { EASY: s.rating_easy, OK: s.rating_ok, HARD: s.rating_hard }
function useLoadStep(
  exercise: Exercise,
  equipmentId: string,
  load: string,
  setLoad: React.Dispatch<React.SetStateAction<string>>,
  locked = false,
) {
  const { state } = useApp()
  const { submit, report, note } = useCommand()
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
    const r = await submit({ type: 'loadStep', equipmentId, fromGrams, up: assisted(exercise) ? !up : up })
    if (r?.type === 'LoadStep') {
      if (r.grams == null) report(w.unavailable)
      else setLoad((current) => (current === load ? shown(state, exercise, r.grams) : current))
    }
  }
  return { step, suggestion, note, loadGrams: high ? null : (conversion?.stored ?? null) }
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
function Edit({
  record: r,
  close,
  expired = false,
}: {
  record: SetRecord
  close: () => void
  expired?: boolean
}) {
  const [pain, showPain] = useState(false)
  const { state, busy } = useApp()
  const e = state.catalog[r.exerciseId].exercise
  const repsOnly = state.catalog[e.id].repsOnly
  const initial = shown(state, e, r.loadGrams)
  const [load, setLoad] = useState(initial),
    [values, setValues] = useState(r.reps.map(fa)),
    [rating, setRating] = useState(r.rating)
  const { step, suggestion, note, loadGrams: entered } = useLoadStep(e, r.equipmentId, load, setLoad)
  const loadGrams = repsOnly ? (r.loadGrams ?? 0) : load === initial ? r.loadGrams : entered
  const [deleting, set] = useState(false)
  const reps = values.map(count)
  const unchanged = (repsOnly || loadGrams === r.loadGrams) && rating === r.rating &&
    reps.every((value, i) => value === r.reps[i])
  if (pain || (expired && r.correctedRating))
    return <Pain record={r} saved={close} close={r.correctedRating ? close : () => showPain(false)} />
  return (
    <Sheet close={close} title={fmt(s.edit_set_title, exerciseName(state, r.exerciseId))}>
      {repsOnly ? (
        <b>{r.loadGrams ? `ثبت‌شده با ${kg(r.loadGrams)} کیلو` : 'با وزن بدن، بدون وزنه'}</b>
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
          {note}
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
      {expired && (
        <button className="danger" onClick={() => showPain(true)}>
          <Icon name="AlertTriangle" />
          {s.pain_button}
        </button>
      )}
      {unchanged ? (
        <button className="primary" disabled={busy} onClick={close}>
          {s.edit_set_save}
        </button>
      ) : (
        <SaveButton
          className="primary"
          command={
            rating && loadGrams != null && reps.every((v) => v != null)
              ? { type: 'editSet', setId: r.id, loadGrams, reps, rating }
              : null
          }
          done={close}
        >
          {s.edit_set_save}
        </SaveButton>
      )}
      {deleting ? (
        <div className="grid cols2">
          <SaveButton className="red" command={{ type: 'deleteSet', setId: r.id }} done={close}>
            {s.edit_set_delete}
          </SaveButton>
          <button disabled={busy} onClick={() => set(false)}>
            {s.cancel}
          </button>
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
  } = useApp()
  const { submit, note } = useCommand()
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
        <button onClick={() => submit({ type: 'adjust', seconds: -30 })}>{s.timer_minus_30}</button>
        <button onClick={() => submit({ type: 'adjust', seconds: 30 })}>{s.timer_plus_30}</button>
        <button className="soft grow" aria-label={s.timer_skip} onClick={() => submit({ type: 'skip' })}>
          {s.timer_skip}
        </button>
      </div>
      {note}
      {(last || a.undoPosition) && (
        <div className="row">
          {a.undoPosition && (
            <button className="grow" onClick={() => submit({ type: 'undo', at: a.undoPosition! })}>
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
  const { state } = useApp()
  const { submit, busy, note } = useCommand()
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
    if (rating) void submit({ ...entry, type: part == null ? 'logSet' : 'finishCluster', rating })
    else void submit({ ...entry, type: at.isWarmup ? 'logWarmup' : 'logClusterPart' })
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
      {note}
    </Dock>
  )
}
function Entry({
  a,
  at,
  slot,
  target,
  actions,
  reportingPain,
  edit,
}: { actions: React.ReactNode; reportingPain: boolean; edit: (r: SetRecord) => void } & EntryProps) {
  const { state, go, left } = useApp()
  const e = slot.exercise,
    gear = state.equipment.find((item) => item.id === slot.equipmentId),
    pattern = slot.clusterPattern
  const repsOnly = state.catalog[e.id].repsOnly
  const [load, setLoad] = useState(shown(state, e, target.loadGrams)),
    [raw, setRaw] = useState(fa(target.reps))
  const [dismissed, dismiss] = useState(false)
  const [showCardio, setShowCardio] = useState(false)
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
  const { step, suggestion, note, loadGrams } = useLoadStep(e, slot.equipmentId, load, setLoad, locked)
  const first = target.reason.code === 'FIRST_LOG' && !last && !repsOnly
  const start = !repsOnly && (first || target.reason.code === 'START_ESTIMATE' || target.reason.code === 'START_TOO_HEAVY')
  const cardioPlan = at.isWarmup && at.setIndex === 0 && !dismissed && warm && (
    <section className="row cardio">
      <div className="grow">
        <b>اول گرم کن</b>
        <p>{cardio(warm)}</p>
      </div>
      <button onClick={() => dismiss(true)}>{s.session_warmup_cardio_skip}</button>
    </section>
  )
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
        <VisitGuide exercise={state.catalog[e.id]?.exercise ?? e} />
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
          <div className="row warmup-count">
            <b className="accent grow">
              گرم‌کردن {fa(at.setIndex + 1)} از {fa(warm?.ramp.length ?? slot.plannedSets)}
            </b>
            {cardioPlan && (
              <button className="soft" onClick={() => setShowCardio(true)}>
                اول {fa(warm.cardioMinutes)} دقیقه هوازی
                <Icon name="Info" />
              </button>
            )}
          </div>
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
        {!at.isWarmup && <BestSet item={state.best?.[e.id]} />}
        {cardioPlan}
        {cardioPlan && showCardio && (
          <Sheet title={s.session_warmup_cardio_title} close={() => setShowCardio(false)}>
            {cardioPlan}
          </Sheet>
        )}
        {question && (
          <section>
            <h3>{s.drop_card_title}</h3>
            {s.drop_prompt}
            {(['KEEP', 'LIGHTER'] as const).map((choice) => {
              const option = choice === 'KEEP' ? question.keep : question.lighter
              return (
                <SaveButton key={choice} command={{ type: 'answerDrop', at, question, choice }}>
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
                </SaveButton>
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
            if (weight && repsOnly)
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
        {note}
        {start && (
          <small className="center first-load">
            {first ? w.firstLoad : reason(target.reason, state)}
          </small>
        )}
        {!repsOnly && !locked && suggestion}
        <Help exercise={e} load={load} />
        {e.loadType === 'BODYWEIGHT' && !assisted(e) && !repsOnly && !locked && (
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
        {a.canPrefer && (
          <SaveButton command={{ type: 'preferSwap', at, exerciseId: e.id }}>
            از این به بعد همین حرکت
          </SaveButton>
        )}
        {actions}
        <div className="reason">
          {last && !repsOnly ? (
            <b>{recordText(last, state, true)}</b>
          ) : !first && !repsOnly && at.setIndex === 0 ? (
            <b>{s.session_first_log_title}</b>
          ) : null}
          {!repsOnly && !start && <small>{reason(target.reason, state)}</small>}
        </div>
        <FinishButton title={s.session_finish_btn} />
      </main>
      {!reportingPain && (left > 0
        ? <Rest a={a} edit={edit} />
        : <Log at={at} slot={slot} loadGrams={loadGrams} reps={reps} />)}
    </>
  )
}
// Let the engine choose the first permitted replacement for a retired lift.
// The swap itself is revalidated against the saved position when tapped.
function Replacement({ a, at }: { a: ActiveSession; at: SetPosition }) {
  const { state, busy } = useApp()
  const { submit, note } = useCommand()
  const [attempt, retry] = useState(0)
  const [choice, setChoice] = useState<Exercise | null>()
  useEffect(() => {
    let mounted = true
    void submit({ type: 'substitutes', sessionType: a.preview.type, slotOrder: at.slotOrder, swaps: {} }).then(
      (result) => {
        if (mounted && result?.type === 'Substitutes')
          setChoice(result.exercises.find((e) => !e.careful) ?? null)
      },
    )
    return () => {
      mounted = false
    }
  }, [a.id, a.preview.type, at.slotOrder, attempt])
  if (choice === undefined) return (
    <>
      {note}
      {!busy && <button onClick={() => retry(attempt + 1)}>{w.retry}</button>}
    </>
  )
  if (!choice || !alternativeAvailable(state, choice.id)) return <p>{s.sub_sheet_empty}</p>
  return (
    <section className="replacement">
      <div className="row">
        <Picture id={choice.id} />
        <div className="grow">
          <small>پیشنهاد جایگزین</small>
          <h3>{choice.nameFa}</h3>
        </div>
      </div>
      <Video source={choice} />
      <SaveButton
        className="primary"
        disabled={busy}
        command={{ type: 'swap', at, exerciseId: choice.id }}
      >
        <Icon name="Swap" /> جایگزین کن
      </SaveButton>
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
  const { state } = useApp()
  const rows = a.records.filter((r) => r.status === 'DONE' && (includeWarmups || !r.position.isWarmup))
  return (
    <Sheet title={s.edit_list_title} close={close}>
      {!rows.length && <p>{s.edit_list_empty}</p>}
      {rows.map((r) => (
        <section key={r.id}>
          <b>{exerciseName(state, r.exerciseId)}</b>
          <span>
            {!r.position.isWarmup && 'ست ' + fa(r.position.setIndex + 1) + ' · '}
            {recordText(r, state)}
          </span>
          {!r.position.isWarmup && (a.expired ? canReportPain(r, a.painEvents) : !r.correctedRating) && (
            <button onClick={() => edit(r)}>{r.correctedRating ? s.pain_button : s.edit_btn}</button>
          )}
        </section>
      ))}
    </Sheet>
  )
}

export function ExpiredVisit({ a, children }: { a: ActiveSession; children?: React.ReactNode }) {
  const { home } = useApp()
  const [panel, set] = useState<'sets' | SetRecord | null>(null)
  const day = new Intl.DateTimeFormat('fa-IR', { weekday: 'long' }).format(new Date(a.startedAt))
  const selected =
    panel && panel !== 'sets' ? a.records.find((r) => r.id === panel.id) : undefined
  const saved = a.records.some((r) => r.status === 'DONE')
  return (
    <main className="expired-visit">
      <section>
        <span className="visit-icon">
          <Icon name="History" />
        </span>
        <h1>تمرین {day} باز مانده بود.</h1>
        {children}
        {saved && <p>ست‌هایی که زدی ذخیره شده‌اند.</p>}
        <SaveButton
          className="primary"
          command={{ type: 'finish' }}
          done={(result) => {
            if (result.type === 'Finished') home()
          }}
        >
          {w.closeVisit}
        </SaveButton>
        {saved && (
          <button className="subtle accent" onClick={() => set('sets')}>
            {a.records.some((r) => r.status === 'DONE' && !r.position.isWarmup)
              ? w.checkSets
              : 'دیدن ست‌های گرم‌کردن'}
          </button>
        )}
      </section>
      {panel && !selected && <RecordedSets a={a} close={() => set(null)} edit={set} includeWarmups />}
      {selected && <Edit expired record={selected} close={() => set('sets')} />}
    </main>
  )
}

export function Session({ a, stopped, draft }: {
  a: ActiveSession
  stopped: boolean
  draft?: Extract<Command, { loadGrams: number; reps: number }>
}) {
  const { state, home, left, prefs, go } = useApp()
  const [panel, set] = useState<Panel>(null)
  const { position: at, currentSlot: slot, target, preview } = a
  const e = slot?.exercise
  const close = () => set(null)
  const alternatives = (fromSkip = false) => at && (
    <SaveButton
      className={a.awaitingPainDecision ? 'primary' : 'soft'}
      command={{ type: 'substitutes', sessionType: preview.type, slotOrder: at.slotOrder, swaps: {} }}
      done={(result) => {
        if (result.type === 'Substitutes') set(result.exercises)
      }}
    >
      {fromSkip ? 'با حرکت دیگری انجام دادم' : a.awaitingPainDecision ? s.session_choose_substitute : (
        <>
          <Icon name="Swap" />
          {!target && e?.careful ? 'گزینه‌های دیگر' : s.session_swap_btn}
        </>
      )}
    </SaveButton>
  )
  // The core owns eligibility, timing and order, even across reloads.
  const extra = a.extras.find((item) => item.state === 'OPEN')
  if (extra && !stopped)
    return (
      <>
        <ExtraScreen item={extra} duringRest={left > 0} />
        {left > 0 && <Rest a={a} edit={set} />}
        {panel && typeof panel === 'object' && !Array.isArray(panel) && <Edit record={panel} close={close} />}
      </>
    )
  const sets = <button onClick={() => set('sets')}>{s.session_history_btn}</button>
  const actions = (
    <div className="row actions">
      {alternatives()}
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
        {!stopped && at && target && !a.awaitingPainDecision && (
          <button className="danger chip" onClick={() => set('pain')}>
            <Icon name="AlertTriangle" />
            {s.pain_button}
          </button>
        )}
      </header>
      <progress aria-label={w.progress} max={a.plannedWorkSets || 1} value={a.doneWorkSets} />
      {a.painEvents.length > 0 && <small className="pause-note">{w.painPause}</small>}
      {stopped ? (
        <ExpiredVisit a={a}>
          <aside role="status">
            {w.visitExpired}
            {draft && e && (
              <small>
                ست ثبت نشد. {e.nameFa} · {shown(state, e, draft.loadGrams)}{' '}
                {loadLabel(state, e.loadType, draft.loadGrams, e)} · {fa(draft.reps)} تکرار
                {'rating' in draft && ' · ' + ratings[draft.rating]}
              </small>
            )}
          </aside>
        </ExpiredVisit>
      ) : !at || !slot ? (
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
          {alternatives()}
          <SaveButton command={{ type: 'skipSlot', at }}>{s.session_skip_slot_after_pain}</SaveButton>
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
          reportingPain={panel === 'pain'}
          edit={set}
        />
      )}
      {!stopped && left > 0 && at && slot && !target && <Rest a={a} edit={set} />}
      {panel === 'pain' && at && e && (
        <Pain
          exercise={e.nameFa}
          close={close}
          at={at}
          choose={set}
        />
      )}
      {panel === 'skip' && e && at && (
        <Sheet title={s.skip_slot_confirm_title} close={close}>
          <p>{fmt(s.skip_slot_confirm_body, e.nameFa)}</p>
          {alternatives(true)}
          <SaveButton className="primary" command={{ type: 'skipSlot', at }} done={close}>
            {s.skip_slot_confirm_yes}
          </SaveButton>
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
              at={at}
            />
          )
        ) : (
          <Edit record={panel} close={close} />
        ))}
    </>
  )
}
