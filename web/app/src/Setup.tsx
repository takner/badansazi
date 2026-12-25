import { SaveButton } from './SaveButton'
import { useBack } from './back'
import { useState } from 'react'
import type {
  Equipment,
  DumbbellEntryMode,
  Experience,
  GoalType,
  Muscle,
  OnboardingStep,
} from './core/contract'
import { fmt, label, s } from './labels'
import { fa, grams, kg, count } from './input'
import { Choices, Dock, Header, Icon, Numeric, Toggle, useApp } from './ui'
import { Gate, Notices, Questionnaire } from './Health'
import { Picture } from './Picture'
import { w } from './web'

type StepProps = { done: () => void; editing: boolean }
const steps: OnboardingStep[] = ['DISCLAIMER', 'PROFILE', 'HEALTH', 'EQUIPMENT', 'TRAINING_STYLE']
function Profile({ done, editing }: StepProps) {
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
        <SaveButton
          className="primary"
          disabled={!!weight && bodyWeightGrams === null}
          command={ageYears === null ? null : {
            type: 'save',
            step: {
              type: 'Profile',
              goal,
              ageYears,
              experience,
              durationMinutes: duration,
              bodyWeightGrams,
              focus: goal === 'MUSCLE_FOCUS' ? focus : null,
            },
          }}
          done={done}
        >
          {editing ? 'ذخیرهٔ تغییرات' : s.onb_next}
        </SaveButton>
      </Dock>
    </>
  )
}
// Presentation groups only. The core supplies all machines, availability and ranges.
const groups = [
  ['وزنه‌های آزاد', 'barbell dumbbell ez_bar rack bench smith cable'],
  [
    'سینه و سرشانه',
    'chest_machine pec_deck lateral_raise_machine shoulder_machine incline_bench_station shoulder_press_station plate_shoulder_machine plate_chest_machine plate_incline_machine split_smith parallel_bars',
  ],
  [
    'پشت',
    'lat_pulldown_station seated_cable_row_station pullup_bar assisted_pullup_machine back_extension_bench plate_pulldown_machine t_bar_row_machine',
  ],
  ['بازو', 'preacher_bench biceps_machine'],
  [
    'پا',
    'hack_squat_machine leg_extension_machine leg_press_machine lying_leg_curl_machine seated_calf_machine seated_leg_curl_machine standing_calf_machine v_squat_machine hip_thrust_machine hip_abduction_machine',
  ],
  ['شکم', 'captains_chair decline_bench'],
  ['گرم‌کردن', 'bike treadmill elliptical'],
] as const
function category(item: Equipment) {
  return groups.find(([, types]) => types.split(' ').includes(item.type))?.[0] ?? 'سایر وسایل'
}

const sketches: Record<string, string> = {
  rack: 'M4 40h40M9 40V7h30v33M9 17h6v-5m24 5h-6v-5M9 31h6v-5m24 5h-6v-5',
  bench: 'M6 21h36v6H6zM12 27v11m24-11v11M7 38h10m14 0h10',
  biceps_machine: 'M7 40h34M11 40V9h7v31M20 19l11 6m-1 5h10m-5 0v10M23 19l4-9m-4 0h9',
  elliptical: 'M6 39h36M18 39l14-24h5l2 24M20 32l13-7 1-19M22 34l18-4 2-22M12 25a7 7 0 1 0 .1 0',
  bike: 'M7 40h35M15 40l3-13-4-10m-5 0h11m-2 10 15-7 4-12h6M27 30a7 7 0 1 0 .1 0M19 32l8 5',
  treadmill: 'M4 36h39l-4 5H6zM34 36l5-25-8-4m8 8-18 6',
  decline_bench: 'M4 31l36-17M10 39V29m28 10V8m-4 0h8M6 39h8m20 0h8',
  preacher_bench: 'M5 19l18-7m-8 4 6 23m9-12h12m-6 0v12M7 39h36M6 30v-5',
  ez_bar: 'M3 24h10l5-5 6 5 6-5 5 5h10M6 14v20m4-20v20m28-20v20m4-20v20',
  assisted_pullup_machine: 'M4 40h40M11 40V6h26v34M6 10l5-4m26 0 5 4M17 30h14m-7 0v10M8 21h8m16 0h8',
  hip_abduction_machine: 'M16 8h16v16H16zM16 28h16M8 20v13l12 5m20-18v13l-12 5M24 28v13M9 41h30',
  hip_thrust_machine: 'M4 39h40M8 39V17l10-3m-8 4 19 12 11-4M30 39v-9M26 24a5 5 0 1 0 .1 0',
  v_squat_machine: 'M5 41h38M7 41l16-34h17L24 41M12 31l12 6m0-22 10 5m-7-8a5 5 0 1 0 .1 0',
  t_bar_row_machine: 'M4 40h40M8 40l21-19m-7-6 11 11M15 25l10 15m-4-10 21-20m-6 0a5 5 0 1 0 .1 0',
}
function GearPicture({ type }: { type: string }) {
  const { state } = useApp()
  const options = Object.values(state.catalog).filter(
    ({ media, exercise }) => media.type === 'Animated' && media.posterPath && !exercise.careful,
  )
  const art =
    !['bench', 'rack'].includes(type) &&
    (options.find(({ exercise }) => exercise.equipmentType === type) ??
      options.find(({ exercise }) => exercise.requiredEquipmentTypes.includes(type)))
  const press = type.includes('shoulder') ? 'M17 12h25M21 12v8m18-8v8' : 'M15 10l19 14h8M26 12a5 5 0 1 0 .1 0'
  const frame = type.includes('station')
    ? 'M6 40h36M11 40V8m27 32V8M5 14h39M17 21l10 12h9m-6 0v7'
    : 'M6 40h36M11 40V9h6M16 19l5 12h11m-6 0v9' + press
  return art ? (
    <Picture id={art.exercise.id} />
  ) : (
    <span className="picture">
      <svg
        viewBox="0 0 48 48"
        fill="none"
        stroke="currentColor"
        strokeWidth="2.5"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden="true"
      >
        <path d={sketches[type] ?? frame} />
      </svg>
    </span>
  )
}

const cableTypes = ['cable', 'lat_pulldown_station', 'seated_cable_row_station']
function validStep(item: Equipment, step: number | null): step is number {
  return step != null && step > 0 && step <= item.maxGrams - item.minGrams &&
    (item.type !== 'assisted_pullup_machine' || item.minGrams % step === 0)
}
function Gear({ item, change, cables, apply, draft, setDraft }: {
  item: Equipment
  change: (item: Equipment) => void
  cables: Equipment[]
  apply: (step: number) => void
  draft?: string
  setDraft: (value?: string) => void
}) {
  const step = grams(draft ?? kg(item.stepGrams))
  const [edit, set] = useState(false)
  return (
    <section className="gear">
      <div className="row">
        <GearPicture type={item.type} />
        <div className="grow">
          <h3>{item.nameFa}</h3>
          <small>
            {item.type === 'assisted_pullup_machine'
              ? 'کمک بیشتر، حرکت آسان‌تر'
              : item.type === 'ez_bar'
                ? kg(item.minGrams) + ' تا ' + kg(item.maxGrams) + ' کیلو'
                : item.stepGrams > 0
                  ? fmt(s.equip_step_summary, kg(item.stepGrams))
                  : item.available
                    ? s.equip_available
                    : s.equip_unavailable}
            {item.barWeightGrams != null && ' · ' + fmt(s.equip_bar_summary, kg(item.barWeightGrams))}
          </small>
        </div>
        {item.type !== 'ez_bar' && item.available && item.stepGrams > 0 && (
          <button
            className="subtle adjust"
            aria-expanded={edit}
            aria-label={edit ? s.equip_done_steps : s.equip_edit_steps}
            onClick={() => set(!edit)}
          >
            <Icon name="Sliders" />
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
                  <div className="grid cols3">
                    {(key === 'stepGrams' ? [1250, 2500, 4000, 5000, 10000] : [10000, 15000, 20000]).map(
                      (value) => (
                        <button
                          key={value}
                          disabled={key === 'stepGrams' && !validStep(item, value)}
                          aria-pressed={value === item[key]}
                          onClick={() => {
                            if (key === 'stepGrams') setDraft()
                            change({ ...item, [key]: value })
                          }}
                        >
                          {kg(value)}
                        </button>
                      ),
                    )}
                  </div>
                  {key === 'stepGrams' && (
                    <>
                      <label>پلهٔ دلخواه به کیلوگرم
                        <Numeric decimal title="پلهٔ دلخواه به کیلوگرم" value={draft ?? kg(item.stepGrams)}
                          set={(value) => {
                            setDraft(value)
                            const n = grams(value)
                            if (validStep(item, n)) change({ ...item, stepGrams: n })
                          }} />
                      </label>
                      {!validStep(item, step) && <small role="alert">{item.type === 'assisted_pullup_machine'
                        ? 'پله باید مثبت باشد و بازهٔ کمک را به قسمت‌های برابر تقسیم کند.'
                        : 'پله باید مثبت، در محدودهٔ دستگاه و با حداکثر سه رقم اعشار باشد.'}</small>}
                      {validStep(item, step) && cables.includes(item) && cables.some(c => c.stepGrams !== step) && (
                        <button className="stack" onClick={() => apply(step)}>پلهٔ {kg(step)} کیلویی برای همهٔ سیم‌کش‌ها
                          <small>{cables.map(c => c.nameFa).join('، ')}</small>
                        </button>
                      )}
                    </>
                  )}
                </div>
              ),
          )}
        </>
      )}
    </section>
  )
}
function Gym({ done, editing }: StepProps) {
  const { state } = useApp()
  const [original] = useState(state.equipment)
  const [mode, setMode] = useState<DumbbellEntryMode>(state.onboarding.gym?.dumbbellMode ?? 'PER_HAND')
  const [items, set] = useState(
    state.equipment.length ? state.equipment : (state.onboarding.gym?.items ?? []),
  )
  const [fresh, setFresh] = useState(editing ? (state.newEquipment ?? []) : [])
  const [drafts, setDrafts] = useState<Record<string, string | undefined>>({})
  const cables = [...items, ...fresh].filter(i => cableTypes.includes(i.type))
  const invalid = [...items, ...fresh].some(i => i.available && drafts[i.id] != null && grams(drafts[i.id]!) !== i.stepGrams)
  function apply(stepGrams: number) {
    const update = (i: Equipment) => cables.includes(i) ? { ...i, stepGrams } : i
    set(items.map(update))
    setFresh(fresh.map(update))
    setDrafts({ ...drafts, ...Object.fromEntries(cables.map(i => [i.id, undefined])) })
  }
  const sections = [...groups.map(([title]) => title), 'سایر وسایل']
  function rows(list: Equipment[], update: (list: Equipment[]) => void) {
    return list.map((item) => (
      <Gear
        key={item.id}
        item={item}
        cables={cables}
        apply={apply}
        draft={drafts[item.id]}
        setDraft={value => setDrafts({ ...drafts, [item.id]: value })}
        change={(updated) => update(list.map((i) => (i.id === item.id ? updated : i)))}
      />
    ))
  }
  // Submit only edits alongside new stations so untouched rows stay intact.
  const existing = items.filter((item) => !original.includes(item))
  return (
    <>
      {!!fresh.length && (
        <>
          <h2>دستگاه‌های تازه</h2>
          <p>هر کدام را که باشگاه ندارد خاموش کن.</p>
          <div className="gear-list">{rows(fresh, setFresh)}</div>
        </>
      )}
      <section>
        <h3>{s.equip_dumbbell_mode_title}</h3>
        <Choices
          cols={2}
          items={{ PER_HAND: s.load_per_hand, BOTH_HANDS: s.load_both_hands }}
          value={mode}
          pick={setMode}
        />
        <small>{s.equip_dumbbell_mode_note}</small>
      </section>
      {sections.map((title) => {
        const group = items.filter((i) => category(i) === title)
        return group.length ? (
          <div className="stack" key={title}>
            <h2>{title}</h2>
            <div className="gear-list">
              {rows(group, (next) => {
                set(items.map((i) => next.find((n) => n.id === i.id) ?? i))
              })}
            </div>
          </div>
        ) : null
      })}
      <Dock>
        <SaveButton
          className="primary"
          disabled={invalid}
          command={fresh.length ? {
            type: 'confirmNewEquipment',
            items: fresh,
            existing,
            dumbbellMode: mode === state.onboarding.gym?.dumbbellMode ? undefined : mode,
          } : { type: 'save', step: { type: 'Gym', items, dumbbellMode: mode } }}
          done={done}
        >
          {invalid ? 'پلهٔ نامعتبر را اصلاح کن' : s.equip_save_changes}
        </SaveButton>
      </Dock>
    </>
  )
}
export function Setup({ edit }: { edit?: OnboardingStep }) {
  const {
    state: { onboarding: o, gate, screening, equipment, newEquipment },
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
  function done() {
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
      <main key={step} className={'setup ' + step.toLowerCase()}>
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
                  <b className="row">
                    <Icon name="Info" />
                    پیش از شروع
                  </b>
                  {s.medical_disclaimer}
                  <small>{w.privacy}</small>
                  <Notices />
                </section>
                <label className="row card">
                  <input type="checkbox" checked={checked} onChange={(e) => accept(e.target.checked)} />
                  {s.onb_disclaimer_checkbox}
                </label>
                <button onClick={() => go('backup')}>{s.onb_restore_backup}</button>
                <Dock>
                  <SaveButton
                    className="primary"
                    disabled={!checked}
                    command={() => ({ type: 'save', step: { type: 'Disclaimer', acceptedAt: new Date().toISOString() } })}
                    done={done}
                  >
                    {s.onb_disclaimer_accept}
                  </SaveButton>
                </Dock>
              </>
            ) : (
              <>
                {!edit && step !== 'TRAINING_STYLE' && <p>{label('onb_' + name + '_subtitle')}</p>}
                {step === 'PROFILE' && <Profile done={done} editing={!!edit} />}
                {step === 'HEALTH' && (
                  <>
                    <Notices />
                    <Questionnaire
                      key={JSON.stringify(screening.answers)}
                      initial={screening.answers}
                      onboarding
                      done={done}
                    />
                  </>
                )}
                {step === 'EQUIPMENT' && (
                  <Gym key={JSON.stringify([equipment, newEquipment])} done={done} editing={!!edit} />
                )}
                {step === 'TRAINING_STYLE' && (
                  <>
                    <section>
                      <h2 className="row">
                        <Icon name="Dumbbell" />
                        ست‌های تمرین
                      </h2>
                      <p>برای هر حرکت اصلی، تعداد ست‌ها را در برنامهٔ امروز می‌بینی.</p>
                    </section>
                    <Toggle
                      title={s.onb_style_bw_title}
                      desc="مثل بارفیکس با کمک دستگاه. اگر خاموشش کنی، حرکت‌های با وزن بدن از برنامهٔ باشگاه کنار می‌روند."
                      on={bodyweight}
                      toggle={() => toggle(!bodyweight)}
                    />
                    <Dock>
                      <SaveButton
                        className="primary"
                        command={{ type: 'save', step: { type: 'TrainingStyle', bodyweight, clusters: false } }}
                        done={done}
                      >
                        {edit ? 'ذخیرهٔ تغییرات' : w.saveToday}
                      </SaveButton>
                    </Dock>
                  </>
                )}
              </>
            )}
          </>
        )}
      </main>
    </>
  )
}
