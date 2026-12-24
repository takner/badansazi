import { useBack } from './back'
import { useState } from 'react'
import type {
  DayOfWeek,
  Equipment,
  DumbbellEntryMode,
  Experience,
  GoalType,
  Muscle,
  OnboardingAnswer,
  OnboardingStep,
} from './core/contract'
import { fmt, label, s } from './labels'
import { fa, grams, kg, count } from './input'
import { Choices, Dock, Header, Numeric, Toggle, useApp } from './ui'
import { Gate, Notices, Questionnaire } from './Health'
import { w } from './web'

type Save = (step: OnboardingAnswer) => void
const steps: OnboardingStep[] = ['DISCLAIMER', 'PROFILE', 'HEALTH', 'EQUIPMENT', 'TRAINING_STYLE', 'SCHEDULE']
const days: DayOfWeek[] = ['SATURDAY', 'SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY']
function Profile({ save }: { save: Save }) {
  const {
    state: {
      onboarding: { profile: p },
    },
  } = useApp()
  const [goal, setGoal] = useState<GoalType>(p?.goal ?? 'PERFORMANCE'),
    [focus, setFocus] = useState<Muscle>(p?.focus ?? 'CHEST')
  const [experience, setExp] = useState<Experience>(p?.experience ?? 'INTERMEDIATE')
  const [duration, setDuration] = useState(p?.durationMinutes ?? 60)
  const [age, setAge] = useState(fa(p?.ageYears ?? 30)),
    [weight, setWeight] = useState(kg(p?.bodyWeightGrams ?? null))
  const ageYears = count(age),
    bodyWeightGrams = grams(weight)
  return (
    <>
      <b>{s.onb_goal_label}</b>
      <Choices
        cols={2}
        items={{
          MAINTAIN_WEIGHT: s.onb_goal_maintain,
          CHANGE_WEIGHT: s.onb_goal_change,
          PERFORMANCE: s.onb_goal_performance,
          MUSCLE_FOCUS: s.onb_goal_muscle,
        }}
        value={goal}
        pick={setGoal}
      />
      {goal === 'MUSCLE_FOCUS' && (
        <>
          <b>{s.onb_focus_muscle_label}</b>
          <Choices
            value={focus}
            pick={setFocus}
            items={{
              CHEST: s.muscle_chest,
              BACK: s.muscle_back,
              SHOULDERS: s.muscle_shoulders,
              BICEPS: s.muscle_biceps,
              TRICEPS: s.muscle_triceps,
              QUADS: s.muscle_quads,
              HAMSTRINGS: s.muscle_hamstrings,
              GLUTES: s.muscle_glutes,
              CALVES: s.muscle_calves,
              CORE: s.muscle_core,
            }}
          />
        </>
      )}
      <b>{s.onb_age_label}</b>
      <div className="row">
        <button onClick={() => setAge(fa((ageYears ?? 0) + 1))}>+</button>
        <Numeric title={s.onb_age_label} value={age} set={setAge} />
        <button onClick={() => setAge(fa((ageYears ?? 0) - 1))}>−</button>
      </div>
      <b>{s.onb_experience_label}</b>
      <Choices
        value={experience}
        pick={setExp}
        items={{
          BEGINNER: s.onb_exp_beginner,
          INTERMEDIATE: s.onb_exp_intermediate,
          ADVANCED: s.onb_exp_advanced,
        }}
      />
      <div>
        <b>{s.onb_duration_label}</b>
        <small>{s.onb_duration_short_hint}</small>
      </div>
      <div className="grid cols4">
        {[25, 45, 60, 75].map((n) => (
          <button key={n} aria-pressed={n === duration} onClick={() => setDuration(n)}>
            {fmt(s.onb_duration_min, n)}
          </button>
        ))}
      </div>
      <label>
        {s.onb_weight_optional_label}
        <Numeric
          title={s.onb_weight_optional_label}
          value={weight}
          decimal
          set={setWeight}
          hint={s.onb_weight_optional_placeholder}
        />
      </label>
      <small>{s.onb_weight_optional_note}</small>
      <Dock>
        <button
          className="primary"
          disabled={ageYears === null || (!!weight && bodyWeightGrams === null)}
          onClick={() =>
            ageYears !== null &&
            save({
              type: 'Profile',
              goal,
              ageYears,
              experience,
              durationMinutes: duration,
              bodyWeightGrams,
              focus: goal === 'MUSCLE_FOCUS' ? focus : null,
            })
          }
        >
          {s.onb_next}
        </button>
      </Dock>
    </>
  )
}
function Gear({ item, change }: { item: Equipment; change: (item: Equipment) => void }) {
  const [edit, set] = useState(false)
  return (
    <section>
      <div className="row">
        <div className="grow">
          <h3>{item.nameFa}</h3>
          <small>
            {item.stepGrams > 0
              ? fmt(s.equip_step_summary, kg(item.stepGrams))
              : item.available
                ? s.equip_available
                : s.equip_unavailable}
            {item.barWeightGrams != null && ' · ' + fmt(s.equip_bar_summary, kg(item.barWeightGrams))}
          </small>
        </div>
        {item.available && item.stepGrams > 0 && (
          <button className="subtle" onClick={() => set(!edit)}>
            {edit ? s.equip_done_steps : s.equip_edit_steps}
          </button>
        )}
        <button
          className="switch"
          aria-label={item.nameFa}
          role="switch"
          aria-checked={item.available}
          onClick={() => change({ ...item, available: !item.available })}
        />
      </div>
      {item.available && edit && (
        <>
          {(['stepGrams', 'barWeightGrams'] as const).map(
            (key) =>
              item[key] != null && (
                <div key={key}>
                  <b>{key === 'stepGrams' ? s.equip_step_label : s.equip_bar_label}</b>
                  <div className="row">
                    {(key === 'stepGrams' ? [1250, 2500, 5000, 10000] : [10000, 15000, 20000]).map(
                      (value) => (
                        <button
                          key={value}
                          aria-pressed={value === item[key]}
                          onClick={() => change({ ...item, [key]: value })}
                        >
                          {kg(value)}
                        </button>
                      ),
                    )}
                  </div>
                </div>
              ),
          )}
        </>
      )}
    </section>
  )
}
function Gym({ save }: { save: Save }) {
  const { state } = useApp()
  const [mode, setMode] = useState<DumbbellEntryMode>(state.onboarding.gym?.dumbbellMode ?? 'PER_HAND')
  const [items, set] = useState(
    state.equipment.length ? state.equipment : (state.onboarding.gym?.items ?? []),
  )
  return (
    <>
      <section>
        <h3>{s.equip_dumbbell_mode_title}</h3>
        <Choices cols={2} items={{ PER_HAND: s.load_per_hand, BOTH_HANDS: s.load_both_hands }} value={mode} pick={setMode} />
        <small>{s.equip_dumbbell_mode_note}</small>
      </section>
      {items.map((item) => (
        <Gear
          key={item.id}
          item={item}
          change={(updated) => set(items.map((i) => (item.id === i.id ? updated : i)))}
        />
      ))}
      <Dock>
        <button
          className="primary"
          onClick={() =>
            save({ type: 'Gym', items, dumbbellMode: mode })
          }
        >
          {s.equip_save_changes}
        </button>
      </Dock>
    </>
  )
}
function Schedule({ save }: { save: Save }) {
  const {
    state: {
      onboarding: { schedule },
    },
  } = useApp()
  const [selected, set] = useState<DayOfWeek[]>(
    schedule?.days ?? ['SATURDAY', 'MONDAY', 'WEDNESDAY', 'THURSDAY'],
  )
  const [time, setTime] = useState(schedule?.time.slice(0, 5) ?? '18:00'),
    [canReschedule, toggle] = useState(schedule?.canReschedule ?? true)
  return (
    <>
      <b>{fmt(s.onb_schedule_days_label, selected.length)}</b>
      <div className="grid cols4">
        {days.map((d) => (
          <button
            key={d}
            aria-pressed={selected.includes(d)}
            onClick={() => set(selected.includes(d) ? selected.filter((day) => day !== d) : [...selected, d])}
          >
            {label('day_' + d.slice(0, 3))}
          </button>
        ))}
      </div>
      <label>
        {s.onb_schedule_time_label}
        <input type="time" value={time} onChange={(e) => setTime(e.target.value)} />
      </label>
      <div className="row wrap">
        {['08:00', '12:00', '17:00', '18:00', '20:00'].map((t) => (
          <button key={t} aria-pressed={time === t} onClick={() => setTime(t)}>
            {fa(t)}
          </button>
        ))}
      </div>
      <Toggle title={s.onb_schedule_reschedule} on={canReschedule} toggle={() => toggle(!canReschedule)} />
      <Dock>
        <button
          className="primary"
          disabled={!selected.length || !time}
          onClick={() => save({ type: 'Schedule', days: selected, time, canReschedule, effectiveFrom: null })}
        >
          {schedule ? s.settings_schedule_done : s.onb_finish}
        </button>
      </Dock>
    </>
  )
}
export function Setup({ edit }: { edit?: OnboardingStep }) {
  const {
    state: { onboarding: o, gate, screening },
    send,
    go,
    back,
  } = useApp()
  const [index, set] = useState(steps.indexOf(edit ?? o.currentStep))
  const [checked, accept] = useState(!!o.disclaimer),
    [bodyweight, toggle] = useState(o.style?.bodyweight ?? true)
  const step = steps[index],
    name = step === 'TRAINING_STYLE' ? 'style' : step.toLowerCase()
  const title = edit === 'EQUIPMENT' ? s.equip_screen_title : label('onb_' + name + '_title')
  const blocked = !edit && index > 2 && gate.type !== 'Open'
  useBack('onboarding', !edit && index > 0 && !blocked, () => set(index - 1))
  async function save(answer: OnboardingAnswer) {
    if (!(await send({ type: 'save', step: answer }))) return
    if (edit) back()
    else if (index < steps.length - 1) set(index + 1)
  }
  return (
    <>
      {edit ? (
        <Header title={title} />
      ) : (
        <>
          <header>
            {index > 0 && !blocked && (
              <button className="subtle" onClick={() => set(index - 1)}>
                {s.onb_back}
              </button>
            )}
            <div className="grow">
              {index === 0 && (
                <>
                  <h2>{s.app_name}</h2>
                  <small>{s.first_run}</small>
                </>
              )}
            </div>
            <b className="accent">{fmt(s.onb_step_counter, index + 1, steps.length)}</b>
          </header>
          <progress aria-label={s.app_name} max={steps.length} value={index + 1} />
        </>
      )}
      <main key={step}>
        {blocked ? (
          <>
            <Notices />
            <Gate />
          </>
        ) : (
          <>
            {!edit && <h1>{title}</h1>}
            {step === 'DISCLAIMER' ? (
              <>
                <p>{w.intro}</p>
                <section>
                  {s.medical_disclaimer} {w.privacy}
                  <Notices />
                </section>
                <label className="row card">
                  <input type="checkbox" checked={checked} onChange={(e) => accept(e.target.checked)} />
                  {s.onb_disclaimer_checkbox}
                </label>
                <button onClick={() => go('backup')}>{s.onb_restore_backup}</button>
                <Dock>
                  <button
                    className="primary"
                    disabled={!checked}
                    onClick={() => save({ type: 'Disclaimer', acceptedAt: new Date().toISOString() })}
                  >
                    {s.onb_disclaimer_accept}
                  </button>
                </Dock>
              </>
            ) : (
              <>
                {!edit && step !== 'TRAINING_STYLE' && <p>{label('onb_' + name + '_subtitle')}</p>}
                {step === 'PROFILE' && <Profile save={save} />}
                {step === 'HEALTH' && (
                  <>
                    <Notices />
                    <Questionnaire key={JSON.stringify(screening.answers)}
                      initial={screening.answers}
                      save={(answers) => save({ type: 'Health', answers })}
                    />
                  </>
                )}
                {step === 'EQUIPMENT' && <Gym save={save} />}
                {step === 'TRAINING_STYLE' && (
                  <>
                    <p>{s.home_style_simple_3sets}</p>
                    <Toggle
                      title={s.onb_style_bw_title}
                      desc={s.onb_style_bw_desc}
                      on={bodyweight}
                      toggle={() => toggle(!bodyweight)}
                    />
                    <Dock>
                      <button
                        className="primary"
                        onClick={() => save({ type: 'TrainingStyle', bodyweight, clusters: false })}
                      >
                        {s.onb_next}
                      </button>
                    </Dock>
                  </>
                )}
                {step === 'SCHEDULE' && <Schedule save={save} />}
              </>
            )}
          </>
        )}
      </main>
    </>
  )
}
