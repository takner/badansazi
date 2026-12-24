import { useState } from 'react'
import type { Exercise, PlannedSlot, SessionPreview, SessionVariant, WarmupPlan } from './core/contract'
import { s, label, fmt, loadLabel, reason, exerciseName, equipmentName, repsText } from './labels'
import { clock, fa, date } from './input'
import { Choices, Dock, Header, Icon, Sheet, useApp, type Swaps } from './ui'
import { Gate, Notices } from './Health'
import { w } from './web'

const sessionName = (p: SessionPreview) => label('session_type_' + p.type)
const meta = (p: SessionPreview) =>
  fmt(
    s.home_session_meta,
    p.slots.length,
    p.slots.reduce((n, x) => n + x.plannedSets, 0),
    fa(p.durationMinutes.replace('..', fmt(s.home_duration_range, '', ''))),
  )
export function cardio(plan: WarmupPlan) {
  const names = {
    TREADMILL_WALK: s.warmup_activity_treadmill,
    STATIONARY_BIKE: s.warmup_activity_bike,
    STANDING_MARCH: s.warmup_activity_march,
  }
  return plan.activities.length
    ? fmt(s.warmup_cardio_plan_body, plan.cardioMinutes, plan.activities.map((a) => names[a]).join(w.or))
    : s.warmup_cardio_fallback_body
}
export function Home() {
  const {
    state: { next: p, active: a, gate, history, sync },
    send,
    go,
    left,
    setSwaps,
  } = useApp()
  async function preview(variant: SessionVariant) {
    if (await send({ type: 'preview', variant })) {
      setSwaps({})
      go('preview')
    }
  }
  return (
    <main className="home">
      <div className="row">
        <span className="logo">
          <Icon name="Dumbbell" />
        </span>
        <h1 className="grow">{s.app_name}</h1>
        <button className="chip" onClick={() => go('history')}>
          <Icon name="History" />
          {s.home_nav_history}
        </button>
        <button className="chip" onClick={() => go('settings')}>
          <Icon name="Settings" />
          {s.home_nav_settings}
        </button>
      </div>
      <div className="grid cols2">
        <button className="utility" onClick={() => go('health')}>
          <Icon name="HeartPulse" />
          {s.home_nav_health}
        </button>
        <button className="utility" onClick={() => go('equipment')}>
          <Icon name="Dumbbell" />
          {s.home_nav_equipment}
        </button>
      </div>
      {gate.type !== 'Open' ? (
        <>
          <Notices />
          <Gate />
        </>
      ) : (
        !sync.otherDeviceActive && (
          <>
            {a && (
              <section className="resume">
                <div className="row">
                  <h2 className="grow">
                    {a.resumeConfirmationRequired ? s.session_old_resume_title : s.home_resume_title}
                  </h2>
                  <span className="badge">{fmt(s.home_resume_sets_logged, a.doneWorkSets)}</span>
                </div>
                <p>
                  {sessionName(a.preview)} · {a.currentSlot?.exercise.nameFa}
                </p>
                {a.resumeConfirmationRequired && <p>{s.session_old_resume_body}</p>}
                {left > 0 && <b className="accent">{fmt(s.home_resume_timer_running, clock(left))}</b>}
                <button className="primary" onClick={() => go('active')}>
                  <Icon name="Play" />
                  {s.resume}
                </button>
                <FinishButton title={s.home_finish_as_is} />
              </section>
            )}
            {p &&
              (!p.slots.length ? (
                <Empty />
              ) : (
                <>
                  {p.missedTrainingDate && (
                    <aside>
                      <h3>{s.home_missed_day_title}</h3>
                      {fmt(s.home_missed_day_body, sessionName(p), date(p.missedTrainingDate))}
                    </aside>
                  )}
                  <section className="hero">
                    <div className="row">
                      <b>{s.home_next_session_kicker}</b>
                      <Icon name="Dumbbell" />
                    </div>
                    <h1>{sessionName(p)}</h1>
                    <p>{meta(p)}</p>
                    {!history.length && <small>{s.home_first_session_empty}</small>}
                    <button className="primary" onClick={() => preview(p.variant)}>
                      <Icon name="Play" />
                      {s.home_start_preview}
                    </button>
                    <button onClick={() => preview('SHORT')}>
                      <Icon name="Bolt" />
                      {s.home_start_short}
                    </button>
                  </section>
                </>
              ))}
          </>
        )
      )}
      <button className="utility" onClick={() => go('catalog')}>
        <Icon name="Target" />
        {w.catalog}
      </button>
      <small>
        {fmt(s.home_history_count, history.length)} · {s.home_style_simple_3sets}
      </small>
    </main>
  )
}
export function FinishButton({ title }: { title: string }) {
  const {
    send,
    state: { active: a },
    go,
    home,
  } = useApp()
  const [confirm, set] = useState(false)
  async function finish() {
    const result = await send({ type: 'finish' })
    if (result?.type === 'Finished') {
      if (result.summary) go({ summary: result.summary })
      else home()
    }
  }
  if (!a) return null
  return (
    <>
      <button onClick={() => (a.hasUnfinishedWork ? set(true) : finish())}>{title}</button>
      {confirm && (
        <Sheet title={s.finish_session_title} close={() => set(false)}>
          <p>{fmt(s.finish_session_body, a.doneWorkSets, a.plannedWorkSets)}</p>
          <button className="primary" onClick={finish}>
            {s.finish_session_confirm}
          </button>
          <button onClick={() => set(false)}>{s.finish_session_continue}</button>
        </Sheet>
      )}
    </>
  )
}
function Empty() {
  const { go } = useApp()
  return (
    <section>
      <h2>{s.preview_empty_title}</h2>
      <p>{s.preview_empty_body}</p>
      <button onClick={() => go('equipment')}>{s.home_open_equipment_btn}</button>
      <button onClick={() => go('health')}>{s.home_open_health_btn}</button>
    </section>
  )
}
export function swapIds(swaps: Swaps) {
  return Object.fromEntries(Object.entries(swaps).map(([order, e]) => [order, e.id]))
}
export function Substitutes({
  current,
  items,
  choose,
  skip,
  close,
}: {
  current: Exercise
  items: Exercise[]
  choose: (e: Exercise) => void
  skip?: () => void
  close: () => void
}) {
  const { state } = useApp()
  return (
    <Sheet title={fmt(s.sub_sheet_title_muscle, label('muscle_' + current.primaryMuscle))} close={close}>
      <b className="accent">{fmt(s.sub_sheet_current_label, current.nameFa)}</b>
      <small>{s.sub_sheet_subtitle}</small>
      {!items.length ? (
        <aside>{s.sub_sheet_empty}</aside>
      ) : (
        <small>{fmt(s.sub_sheet_count, items.length)}</small>
      )}
      {items.map((e) => (
        <section className="row" key={e.id}>
          <div className="grow">
            <h3>{e.nameFa}</h3>
            <p>
              {equipmentName(state, e.equipmentType)} · {fmt(s.session_reps_range, e.repMin, e.repMax)}
            </p>
            <small>{loadLabel(state, e.loadType, null, e)}</small>
          </div>
          <button className="primary chip" onClick={() => choose(e)}>
            {s.sub_sheet_select}
          </button>
        </section>
      ))}
      {skip && <button onClick={skip}>{s.sub_sheet_skip_slot}</button>}
    </Sheet>
  )
}
export function Preview({ plan: p }: { plan: SessionPreview }) {
  const { state, send, go, swaps, setSwaps } = useApp()
  const [confirm, setConfirm] = useState(false)
  const [picker, set] = useState<{ slot: PlannedSlot; items: Exercise[] } | null>(null)
  const offer = p.deloadOffer,
    warm = p.warmup
  const slots = p.slots.map((slot) => ({ ...slot, exercise: swaps[slot.order] ?? slot.exercise }))
  const equipment = [
    ...new Set(
      slots.flatMap((slot) => slot.exercise.requiredEquipmentTypes.map((id) => equipmentName(state, id))),
    ),
  ]
  async function start(confirmedSameDay: boolean) {
    const r = await send({ type: 'start', confirmedSameDay, variant: p.variant, swaps: swapIds(swaps) })
    if (r?.type === 'ConfirmSameDay') setConfirm(true)
    if (r?.type === 'Started' || r?.type === 'AlreadyActive') go('active')
  }
  async function swap(slot: PlannedSlot) {
    const r = await send({
      type: 'substitutes',
      sessionType: p.type,
      slotOrder: slot.order,
      swaps: swapIds(swaps),
    })
    if (r?.type === 'Substitutes') set({ slot, items: r.exercises })
  }
  return (
    <>
      <Header title={fmt(s.preview_title, sessionName(p))} sub={meta(p)} />
      <main>
        <div className="tabs">
          <Choices
            cols={2}
            items={{ FULL: s.session_variant_full, SHORT: s.preview_short_hint }}
            value={p.variant}
            pick={async (variant) => {
              if (await send({ type: 'preview', variant })) setSwaps({})
            }}
          />
        </div>
        {offer ? (
          <section>
            <h3>{s.deload_card_title}</h3>
            {offer.cause === 'TRAINING_WEEKS' ? s.deload_weeks : s.deload_hard}
            {[true, false].map((accept) => (
              <button key={String(accept)} onClick={() => send({ type: 'answerDeload', offer, accept })}>
                {accept ? s.deload_accept : s.deload_decline}
              </button>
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
                    <button
                      key={String(yes)}
                      onClick={() => send({ type: 'answerStillInPain', exerciseId, yes })}
                    >
                      {yes ? s.pain_followup_yes : s.pain_followup_no}
                    </button>
                  ))}
                </div>
              </>
            ) : (
              <>
                {fmt(s.pain_followup_clinician, exerciseName(state, exerciseId))}
                <button onClick={() => send({ type: 'reactivateManually', exerciseId })}>
                  {s.pain_followup_reactivate}
                </button>
              </>
            )}
          </section>
        ))}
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
        {!!equipment.length && <p>{fmt(s.preview_equipment_summary, equipment.join('، '))}</p>}
        {!slots.length && <Empty />}
        {slots.map((slot, i) => {
          const e = slot.exercise
          return (
            <section className="row slot" key={slot.order}>
              <span className="badge">{fa(i + 1)}</span>
              <button className="bare grow" onClick={() => go({ exercise: e.id })}>
                <span>
                  <strong>{e.nameFa}</strong>
                  <small>
                    {label('muscle_' + e.primaryMuscle)} ·{' '}
                    {slot.clusterPattern
                      ? fmt(s.preview_slot_sets_cluster, slot.plannedSets, repsText(slot.clusterPattern))
                      : fmt(s.preview_slot_sets_normal, slot.plannedSets, e.repMin, e.repMax)}
                  </small>
                  <small>
                    {loadLabel(
                      state,
                      e.loadType,
                      null,
                      e,
                      state.equipment.find((x) => x.id === slot.equipmentId)?.barWeightGrams,
                    )}
                  </small>
                </span>
              </button>
              <button className="subtle" onClick={() => swap(slot)}>
                <Icon name="Swap" />
                {s.preview_machine_busy}
              </button>
            </section>
          )
        })}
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
      </main>
      {!!slots.length && (
        <Dock>
          <button className="primary" onClick={() => start(false)}>
            <Icon name="Play" />
            {s.preview_start_session}
          </button>
        </Dock>
      )}
      {picker && (
        <Substitutes
          current={picker.slot.exercise}
          items={picker.items}
          choose={(e) => {
            setSwaps({ ...swaps, [picker.slot.order]: e })
            set(null)
          }}
          close={() => set(null)}
        />
      )}
      {confirm && (
        <Sheet title={s.second_session_question} close={() => setConfirm(false)}>
          <button className="primary" onClick={() => start(true)}>
            {s.second_session_confirm}
          </button>
        </Sheet>
      )}
    </>
  )
}
