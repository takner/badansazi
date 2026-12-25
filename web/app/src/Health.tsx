import { SaveButton } from './SaveButton'
import { useState } from 'react'
import type { BioTag, HealthAnswers, HealthAnswer, RedFlag, HealthTag, MovementLimits } from './core/contract'
import { fmt, label, s } from './labels'
import { date, today } from './input'
import { Choices, Dock, Header, Icon, useApp } from './ui'
const flags: Record<RedFlag, string> = {
  EXERTIONAL_CHEST_PAIN: s.redflag_chest_pain,
  EXERTIONAL_FAINTING_OR_SEVERE_DIZZINESS: s.redflag_fainting,
  BREATHLESSNESS_WITH_LIGHT_ACTIVITY: s.redflag_breathlessness,
  HEART_DISEASE_WITHOUT_CLEARANCE: s.redflag_heart_disease,
  ADVISED_AGAINST_EXERCISE: s.redflag_advised_against,
  RECENT_SURGERY_WITHOUT_CLEARANCE: s.redflag_recent_surgery,
}
const tags: Record<HealthTag, string> = {
  LOWER_BACK: s.healthtag_lower_back,
  NECK: s.healthtag_neck,
  SHOULDER: s.healthtag_shoulder,
  KNEE: s.healthtag_knee,
  WRIST_ELBOW: s.healthtag_wrist_elbow,
  HIGH_BP: s.healthtag_high_bp,
  HERNIA: s.healthtag_hernia,
  PREGNANCY: s.healthtag_pregnancy,
  KIDNEY: s.healthtag_kidney,
  DIABETES: s.healthtag_diabetes,
  GLUCOSE_LOWERING_MED: s.healthtag_glucose_med,
  EATING_DISORDER: s.healthtag_eating_disorder,
}
const answers: Record<HealthAnswer, string> = {
  NO: s.health_answer_no,
  YES: s.health_answer_yes,
  UNKNOWN: s.health_answer_unknown,
}
export function Notices() {
  const { state } = useApp()
  return (
    <>
      {state.healthNotices.includes('UNREVIEWED_RULES') && <aside>{s.notice_unreviewed_rules}</aside>}
      {state.healthNotices.includes('DISCUSS_FASTING_WITH_CLINICIAN') && (
        <aside>{s.notice_discuss_fasting}</aside>
      )}
    </>
  )
}
export function Gate() {
  const {
    state: { gate, screening },
    go,
  } = useApp()
  const answer = (v?: HealthAnswer) => (v ? ' (' + answers[v] + ')' : '')
  if (gate.type === 'Open') return null
  return (
    <section className="gate">
      {gate.type === 'Blocked' ? (
        <>
          <h2>{s.gate_blocked_title}</h2>
          <p>{s.gate_blocked_body}</p>
          {gate.redFlags.map((f) => (
            <b key={f}>
              • {flags[f]}
              {answer(screening.answers.redFlags[f])}
            </b>
          ))}
          {gate.pregnancy && <b>• {tags.PREGNANCY}</b>}
          <SaveButton className="primary" command={{ type: 'confirmClearance', date: today() }}>
            {s.gate_blocked_confirm_clearance}
          </SaveButton>
        </>
      ) : gate.type === 'NeedsSpecialistLimits' ? (
        <>
          <h2>
            {gate.currentPain && !gate.tags.length
              ? s.gate_current_pain_blocked_title
              : s.gate_specialist_title}
          </h2>
          {gate.currentPain && <b>{s.gate_current_pain_blocked_body}</b>}
          {gate.relatedSurgery && <p>{s.gate_surgery_blocked_body}</p>}
          {!!gate.tags.length && <p>{s.gate_specialist_body}</p>}
          {gate.tags.map((k) => (
            <b key={k}>
              • {tags[k]}
              {answer(screening.answers.conditions[k])}
            </b>
          ))}
          <button className="primary" onClick={() => go('specialist')}>
            {s.gate_set_specialist_limits}
          </button>
        </>
      ) : (
        <p>{s.home_gate_closed_desc}</p>
      )}
      <button onClick={() => go('questions')}>{s.gate_edit_health_answers}</button>
    </section>
  )
}
type Key = RedFlag | HealthTag | 'currentPain' | 'relatedSurgery'
const sections: [string, Partial<Record<Key, string>>][] = [
  [s.health_section_red_flags, flags],
  [
    s.health_section_current,
    { currentPain: s.health_q_current_pain, relatedSurgery: s.health_q_related_surgery },
  ],
  [s.health_section_conditions, tags],
]
const keys = sections.flatMap(([, q]) => Object.keys(q) as Key[])
export function Questionnaire({
  initial,
  onboarding,
  done,
}: {
  initial: HealthAnswers
  onboarding?: boolean
  done: () => void
}) {
  const [data, set] = useState(initial)
  function get(k: Key) {
    if (k === 'currentPain' || k === 'relatedSurgery') return data[k]
    return k in flags ? data.redFlags[k as RedFlag] : data.conditions[k as HealthTag]
  }
  function change(list: Key[], v: HealthAnswer) {
    const updated = structuredClone(data)
    for (const k of list) {
      if (k === 'currentPain' || k === 'relatedSurgery') updated[k] = v
      else if (k in flags) updated.redFlags[k as RedFlag] = v
      else updated.conditions[k as HealthTag] = v
    }
    set(updated)
  }
  const missing = keys.filter((k) => !get(k))
  function showMissing() {
    const row = document.getElementById(missing[0])
    row?.querySelector('button')?.focus()
    row?.scrollIntoView({ block: 'center' })
  }
  return (
    <>
      <div>
        <progress
          aria-label={s.health_tab_questionnaire}
          max={keys.length}
          value={keys.length - missing.length}
        />
        <b className="accent">{fmt(s.onb_health_progress, keys.length - missing.length, keys.length)}</b>
        {!!missing.length && <small>{s.onb_health_incomplete_hint}</small>}
      </div>
      {sections.map(([title, group]) => {
        const list = Object.keys(group) as Key[]
        const open = list.filter((k) => !get(k))
        return (
          <div className="stack" key={title}>
            <h3>{title}</h3>
            {group !== sections[1][1] && !!open.length && (
              <button className="subtle" onClick={() => change(open, 'NO')}>
                {s.health_mark_remaining_no}
              </button>
            )}
            {list.map((k) => (
              <section className="question" key={k} id={k} role="group" aria-label={group[k]}>
                {group[k]}
                <Choices items={answers} value={get(k) ?? null} pick={(v) => change([k], v)} />
              </section>
            ))}
          </div>
        )
      })}
      <Dock>
        {missing.length ? (
          <button onClick={showMissing}>{fmt(s.onb_health_remaining_button, missing.length)}</button>
        ) : (
          <SaveButton
            className="primary"
            command={onboarding
              ? { type: 'save', step: { type: 'Health', answers: data } }
              : { type: 'updateHealth', answers: data }}
            done={done}
          >
            {s.onb_health_save_continue}
          </SaveButton>
        )}
      </Dock>
    </>
  )
}
const movements: BioTag[] = [
  'AXIAL',
  'OVERHEAD',
  'DEEP_KNEE',
  'HIP_HINGE',
  'GRIP',
  'SHOULDER_EXTENSION',
  'HIGH_BRACING',
  'SPINAL_FLEXION',
]
function Limits({ initial }: { initial: MovementLimits }) {
  const [selected, set] = useState(initial.tags),
    [note, setNote] = useState(initial.noteFa ?? '')
  const { back } = useApp()
  return (
    <>
      <div className="limit-list">
        {movements.map((k) => (
          <button
            key={k}
            className="limit"
            aria-pressed={selected.includes(k)}
            onClick={() => set(selected.includes(k) ? selected.filter((x) => x !== k) : [...selected, k])}
          >
            <span>
              {label('biotag_' + k)}
              <small>{label('biotag_' + k + '_example')}</small>
            </span>
            <i aria-hidden="true">{selected.includes(k) && <Icon name="Check" />}</i>
          </button>
        ))}
      </div>
      <label>
        {s.limits_note_label}
        <textarea
          value={note}
          placeholder={s.limits_note_placeholder}
          onChange={(e) => setNote(e.target.value)}
        />
      </label>
      <Dock>
        <SaveButton
          className="primary"
          command={{
            type: 'setMovementLimits',
            tags: selected,
            fromSpecialist: initial.fromSpecialist,
            noteFa: note.trim() || null,
          }}
          done={back}
        >
          {s.limits_save}
        </SaveButton>
      </Dock>
    </>
  )
}
export function Health({ page }: { page: string }) {
  const {
    state: { screening, gate },
    back,
  } = useApp()
  const [tab, setTab] = useState(page === 'questions' ? 'q' : 'limits'),
    [source, setSource] = useState(page === 'specialist' ? 'specialist' : 'owner')
  const spec = source === 'specialist'
  return (
    <>
      <Header
        title={s.health_screen_title}
        sub={gate.type === 'Open' ? s.health_status_open : s.health_status_closed}
      />
      <main className="health">
        <div className="tabs">
          <Choices
            items={{ limits: s.health_tab_limits, q: s.health_tab_questionnaire }}
            cols={2}
            value={tab}
            pick={setTab}
          />
        </div>
        <Notices />
        {screening.clearanceDate && (
          <small>{fmt(s.gate_blocked_cleared_note, date(screening.clearanceDate))}</small>
        )}
        {tab === 'q' ? (
          <Questionnaire
            key={JSON.stringify(screening.answers)}
            initial={screening.answers}
            done={back}
          />
        ) : (
          <>
            {page !== 'specialist' && <Gate />}
            <h3>چه حرکت‌هایی را کنار بگذاریم؟</h3>
            <p>
              هرچه انتخاب کنی از تمرین، گرم‌کردن و حرکت‌های جایگزین حذف می‌شود. در باشگاه هیچ تمرینی روی زمین
              نداریم. حرکت‌های زیرانداز فقط در تمرین خانه است و خاموش می‌شود.
            </p>
            <b>{s.limits_source_label}</b>
            <Choices
              cols={2}
              items={{ owner: s.limits_source_owner, specialist: s.limits_source_specialist }}
              value={source}
              pick={setSource}
            />
            <Limits
              key={source + JSON.stringify(screening)}
              initial={
                screening.limits.find((l) => l.fromSpecialist === spec) ?? {
                  tags: [],
                  fromSpecialist: spec,
                  noteFa: null,
                }
              }
            />
          </>
        )}
      </main>
    </>
  )
}
