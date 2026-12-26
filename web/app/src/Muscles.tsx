import { ProgramIndex } from './Weekly'
import { SaveButton } from './SaveButton'
import { available } from './availability'
import { useLayoutEffect, useRef, useState } from 'react'
import type { BodyMuscle, Command, MusclePart, MuscleStatus } from './core/contract'
import { fa } from './input'
import { reason } from './labels'
import { Icon, Sheet, useApp } from './ui'
import { Picture } from './Picture'
import chart from '../../../core/data/src/main/assets/body/figure.svg?raw'
import './muscles.css'

export const names: Record<BodyMuscle, string> = {
  FRONT_DELT: 'سرشانهٔ جلو',
  SIDE_DELT: 'سرشانهٔ میانی',
  REAR_DELT: 'سرشانهٔ پشت',
  UPPER_CHEST: 'بالاسینه',
  TRICEPS: 'پشت‌بازو',
  INNER_ARM: 'داخل بازو',
  UPPER_ABS: 'شکم',
  KNEE_QUADS: 'عضلات دور زانو',
  LATS: 'زیربغل',
  UPPER_BACK: 'کمر (میان‌پشت)',
  LOWER_BACK: 'فیلهٔ کمر',
  LOWER_ABS: 'زیرشکم',
  BICEPS: 'جلوبازو',
  CHEST: 'سینه',
  TRAPS: 'کول',
  OBLIQUES: 'پهلو',
  FOREARMS: 'ساعد',
  QUADS: 'جلوران',
  HAMSTRINGS: 'پشت‌ران',
  GLUTES: 'باسن',
  CALVES: 'ساق',
}
export const partNames: Record<MusclePart, string> = {
  ...names,
  CHEST_MID: 'میانهٔ سینه',
  CHEST_LOWER: 'پایین سینه',
  REAR_DELT_HEAD: 'سرشانهٔ پشت',
  ROTATOR_CUFF: 'گرداننده‌های شانه',
  TRICEPS_LONG: 'سر دراز',
  TRICEPS_LATERAL: 'سر بیرونی',
  TRICEPS_MEDIAL: 'سر داخلی',
  BICEPS_SHORT: 'سر کوتاه جلوبازو',
  BRACHIALIS: 'عضلهٔ زیر جلوبازو',
  LATS_UPPER: 'بالا و پهنای زیربغل',
  LATS_LOWER: 'پایین زیربغل',
  MID_BACK: 'میان دو کتف',
  LOWER_TRAPS: 'کول پایینی',
  FOREARM_FLEXORS: 'جلوی ساعد',
  FOREARM_EXTENSORS: 'پشت ساعد',
  BRACHIORADIALIS: 'بالای ساعد',
  VASTUS_MEDIALIS: 'داخل زانو',
  VASTUS_LATERALIS: 'بیرون ران',
  RECTUS_FEMORIS: 'میانهٔ ران',
  HAM_KNEE: 'پشت زانو',
  HAM_HIP: 'بالای پشت‌ران',
  GASTROCNEMIUS: 'دوقلو',
  SOLEUS: 'نعلی',
}
const levels = [1, 2, 3, 4] as const
export function ago(days: number | null) {
  if (days === null) return 'هنوز تمرین نکردی'
  return days === 0 ? 'امروز' : days === 1 ? 'دیروز' : fa(days) + ' روز پیش'
}
function recency(days: number | null) {
  return days === null ? 4 : days <= 1 ? 1 : days <= 3 ? 2 : 3
}

type View = 'trained' | 'today' | 'priority' | 'recent'
// The bundled chart is trusted artwork. Its paths are also available as
// full-size named buttons in the list immediately below the chart.
export function Figure({
  view,
  choose,
  trained,
}: {
  view: View
  choose?: (m: BodyMuscle) => void
  trained?: Set<BodyMuscle>
}) {
  const {
    state: { muscles, day },
  } = useApp()
  const ref = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => {
    for (const path of ref.current!.querySelectorAll<SVGPathElement>('[data-muscle]')) {
      if (trained) {
        path.dataset.tone = trained.has(path.dataset.muscle as BodyMuscle) ? '1' : '0'
        continue
      }
      const item = muscles.find((m) => m.muscle === path.dataset.muscle)
      if (!item) continue
      const selected = day?.muscles.some((m) => m.muscle === item.muscle && m.picked.length)
      path.dataset.tone = String(
        view === 'today'
          ? selected
            ? 1
            : 0
          : view === 'recent' && item.level
            ? recency(item.daysSince)
            : item.level,
      )
    }
  }, [view, muscles, day, trained])
  return (
    <div
      className={'figure ' + view}
      aria-hidden="true"
      ref={ref}
      dangerouslySetInnerHTML={{ __html: chart }}
      onClick={(e) => {
        const id = (e.target as SVGElement).dataset.muscle as BodyMuscle
        if (id) choose?.(id)
      }}
    />
  )
}
export function Level({ level }: { level: number }) {
  return (
    <span className="level" data-tone={level} aria-label={'اولویت ' + fa(level)}>
      {fa(level)}
    </span>
  )
}
function half(n: number) {
  return fa(n / 2).replace('.', '٫')
}
export type PlanChange = { command: Extract<Command, { type: 'planDay' | 'programDay' }>; done: () => void }

export function MuscleSheet({
  item,
  close,
  add,
  remove,
  pick,
}: {
  item: MuscleStatus
  close: () => void
  pick?: (id: string) => PlanChange
  add?: PlanChange
  remove?: PlanChange
}) {
  const { state, go, busy } = useApp()
  const { muscle, daysSince, weekHalfSets, targetHalfSets, blocked } = item
  const exerciseIds = item.exerciseIds.filter((id) => available(state, id))
  return (
    <Sheet title={names[muscle]} close={close}>
      {item.level === 0 ? (
        <p className="stats">خاموش است. با انتخاب اولویت به برنامه برمی‌گردد.</p>
      ) : (
        <div className="stats grid cols2">
          <div>
            <small>آخرین تمرین</small>
            <b>{ago(daysSince)}</b>
          </div>
          <div>
            <small>۷ روز گذشته</small>
            <b>
              {half(weekHalfSets)} از {half(targetHalfSets)} ست
            </b>
          </div>
        </div>
      )}
      {item.level !== 0 && !item.ready && (
        <aside>
          {ago(daysSince)} تمرینش دادی. {fa(item.readyInDays)} روز دیگر آماده می‌شود.
        </aside>
      )}
      <div className="row">
        <h3 className="grow">اولویت</h3>
        <small>۱ بالاترین اولویت است</small>
      </div>
      <div className="grid cols4 priorities">
        {levels.map((level) => (
          <SaveButton
            key={level}
            data-tone={level}
            aria-pressed={item.level === level}
            aria-label={'اولویت ' + fa(level)}
            disabled={busy}
            command={{ type: 'setMuscleLevel', muscle, level }}
          >
            {fa(level)}
            {item.level === level && <Icon name="Check" />}
          </SaveButton>
        ))}
      </div>
      {item.parts && (
        <SaveButton
          className="off"
          disabled={busy}
          aria-pressed={item.level === 0}
          command={{ type: 'setMuscleLevel', muscle, level: 0 }}
        >
          خاموش
        </SaveButton>
      )}
      {!!item.parts?.length && (
        <div className="parts">
          <h3>در ۱۴ روز گذشته</h3>
          {item.parts.map((p) => (
            <div key={p.part} className="row">
              <span className="grow">
                {partNames[p.part]}
                <small>{ago(p.daysSince)}</small>
                {p.blocked && <small>{reason(p.blocked, state)}</small>}
              </span>
              <b>{half(p.halfSets14)} ست</b>
            </div>
          ))}
        </div>
      )}
      {item.level !== 0 && add && !blocked && exerciseIds.length > 0 && (
        <SaveButton className="primary" disabled={busy} {...add}>
          به تمرین امروز اضافه کن
        </SaveButton>
      )}
      {remove && (
        <SaveButton disabled={busy} {...remove}>
          از تمرین امروز بردار
        </SaveButton>
      )}
      {item.level !== 0 && (blocked || exerciseIds.length > 0) && (
        <>
          <h3>حرکت‌ها</h3>
          {blocked ? (
            <aside>{reason(blocked, state)}</aside>
          ) : (
            exerciseIds.map((id) => (
              <div key={id} className="row">
                <button className="exercise-link bare grow" onClick={() => go({ exercise: id })}>
                  <Picture id={id} />
                  <span className="grow">{state.catalog[id].exercise.nameFa}</span>
                  <Icon name="Next" />
                </button>
                {pick && !state.day?.muscles.some((m) => m.picked.includes(id)) && (
                  <SaveButton
                    className="soft"
                    disabled={busy}
                    data-add={id}
                    {...pick(id)}
                    aria-label={'اضافه کردن ' + state.catalog[id].exercise.nameFa}
                  >
                    <Icon name="Plus" />
                  </SaveButton>
                )}
              </div>
            ))
          )}
        </>
      )}
    </Sheet>
  )
}
export function Muscles() {
  const {
    state: { muscles },
  } = useApp()
  const [recent, setRecent] = useState(false)
  const [selected, choose] = useState<BodyMuscle>()
  const [reset, ask] = useState(false)
  const current = muscles.find((m) => m.muscle === selected)
  return (
    <main className="atlas">
      <div className="row">
        <h1 className="grow">عضلات</h1>
        <button className="subtle" onClick={() => ask(true)}>
          <Icon name="History" />
          برگشت به پیش‌فرض
        </button>
      </div>
      <div className="segments grid cols2">
        <button aria-pressed={!recent} onClick={() => setRecent(false)}>
          اولویت
        </button>
        <button aria-pressed={recent} onClick={() => setRecent(true)}>
          چند روز پیش
        </button>
      </div>
      <section className="map">
        <Figure view={recent ? 'recent' : 'priority'} choose={choose} />
        <div className="legend">
          {levels.map((level) => (
            <span key={level}>
              {recent ? (
                <>
                  <i data-tone={level} />
                  {['۰ تا ۱', '۲ تا ۳', '۴ به بالا', 'هرگز'][level - 1]}
                </>
              ) : (
                <>
                  <Level level={level} />
                  {['بیشترین', 'زیاد', 'متوسط', 'کم'][level - 1]}
                </>
              )}
            </span>
          ))}
        </div>
      </section>
      <ProgramIndex />
      <div className="row wrap">
        <h2>همهٔ عضلات</h2>
        <small className="list-hint">برای تغییر، عضله را بزن</small>
      </div>
      <section className="muscle-list">
        {muscles.map((m) => (
          <button key={m.muscle} className="bare" onClick={() => choose(m.muscle)}>
            {recent ? <i data-tone={m.level === 0 ? 0 : recency(m.daysSince)} /> : <Level level={m.level} />}
            <span className="grow">{names[m.muscle]}</span>
            <small>{m.level === 0 ? 'خاموش' : ago(m.daysSince)}</small>
            <Icon name="Next" />
          </button>
        ))}
      </section>
      {current && <MuscleSheet item={current} close={() => choose(undefined)} />}
      {reset && (
        <Sheet title="اولویت‌ها به حالت اول برگردند؟" close={() => ask(false)}>
          <SaveButton
            className="primary"
            command={{ type: 'resetMuscleLevels' }}
            done={() => ask(false)}
          >
            برگشت به پیش‌فرض
          </SaveButton>
        </Sheet>
      )}
    </main>
  )
}
