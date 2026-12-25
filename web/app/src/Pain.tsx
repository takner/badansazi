import { SaveButton } from './SaveButton'
import { useState } from 'react'
import type { BodyArea, Exercise, SetPosition, SetRecord } from './core/contract'
import { s, fmt, exerciseName } from './labels'
import { fa } from './input'
import { Choices, Sheet, useApp } from './ui'

type Props = { close: () => void } & (
  | { exercise: string; at: SetPosition; choose: (items: Exercise[]) => void; record?: never }
  | { record: SetRecord; saved?: () => void }
)

export function Pain(props: Props) {
  const { state, busy } = useApp()
  const { close, record } = props
  const visit = record && (
    state.active?.id === record.position.sessionId
      ? state.active
      : state.history.find((x) => x.id === record.position.sessionId)
  )
  const event = visit?.painEvents.find((e) => e.correctedSetId === record?.id)
  const stored = event?.pending ? undefined : event
  // A background confirmation can fill untouched fields, never replace a draft.
  const [picked, set] = useState<BodyArea>()
  const [draft, write] = useState<string>()
  const area = picked ?? stored?.area ?? (record ? null : 'SHOULDER')
  const note = draft ?? stored?.noteFa ?? ''
  const name = record ? exerciseName(state, record.exerciseId) : props.exercise
  return (
    <Sheet close={close} title={fmt(s.pain_sheet_title, name)}>
      {record ? (
        <>
          <b>ست {fa(record.position.setIndex + 1)}</b>
          <small>
            {event ? 'تغییر ناحیه یا توضیح، گزارش همین ست را اصلاح می‌کند.' : 'این حرکت تا بررسی دوباره پیشنهاد نمی‌شود.'}
          </small>
        </>
      ) : (
        <section className="danger">
          <b>{s.pain_sheet_warning_title}</b>
          بقیهٔ ست‌های این حرکت را متوقف می‌کنیم و وزنه را بالا نمی‌بریم. اگر حرکت جایگزین مجاز باشد، نشانت
          می‌دهیم.
        </section>
      )}
      <b>{record ? 'ناحیهٔ درد (اختیاری)' : s.pain_sheet_pick_area}</b>
      <Choices
        value={area}
        pick={(value) => {
          if (!busy) set(value)
        }}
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
          readOnly={busy}
          onChange={(e) => write(e.target.value)}
        />
      </label>

      {record ? (
        <SaveButton
          className="red"
          command={{
            type: 'editSet',
            setId: record.id,
            rating: 'PAIN',
            area: area ?? undefined,
            noteFa: draft === undefined ? stored?.noteFa ?? null : draft.trim() || null,
          }}
          done={props.saved ?? close}
        >
          ثبت درد
        </SaveButton>
      ) : (
        <SaveButton
          className="red"
          command={area && { type: 'reportPain', at: props.at, area, noteFa: note.trim() || null }}
          done={(result) => {
            if (result.type === 'Substitutes') props.choose(result.exercises)
          }}
        >
          {s.pain_sheet_submit}
        </SaveButton>
      )}
      {!record && <small>{s.pain_sheet_footer}</small>}
    </Sheet>
  )
}
