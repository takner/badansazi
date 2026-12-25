import { Refusal, SaveButton } from './SaveButton'
import { useState } from 'react'
import type { BodyArea, Exercise, PainEvent, SetPosition, SetRecord } from './core/contract'
import { w } from './web'
import { s, fmt, label, exerciseName } from './labels'
import { fa } from './input'
import { Choices, Sheet, useApp } from './ui'

type Props = { close: () => void } & (
  | { exercise: string; at: SetPosition; choose: (items: Exercise[]) => void; record?: never }
  | { record: SetRecord; saved?: () => void }
)

export function canReportPain(record: SetRecord, events: PainEvent[]) {
  const event = events.find((e) => e.correctedSetId === record.id)
  return event ? event.pending : !record.correctedRating
}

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
  const [refused, setRefused] = useState(false)
  const locked = !!stored || refused
  const [area, set] = useState<BodyArea | null>(record ? null : 'SHOULDER')
  const [note, write] = useState('')
  const name = record ? exerciseName(state, record.exerciseId) : props.exercise
  return (
    <Sheet close={close} title={fmt(s.pain_sheet_title, name)}>
      {record ? (
        <>
          <b>ست {fa(record.position.setIndex + 1)}</b>
          <small>این حرکت تا بررسی دوباره پیشنهاد نمی‌شود.</small>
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
          if (!busy && !locked) set(value)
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
          readOnly={busy || locked}
          onChange={(e) => write(e.target.value)}
        />
      </label>

      {locked ? (
        <>
          <button className="red" disabled>ثبت درد</button>
          <Refusal message={fmt(w.painAlreadySaved, stored ? label('area_' + stored.area) : 'نامشخص')} />
        </>
      ) : record ? (
        <SaveButton
          className="red"
          command={{
            type: 'editSet',
            setId: record.id,
            rating: 'PAIN',
            area: area ?? undefined,
            noteFa: note.trim() || null,
          }}
          refused={(cause) => setRefused(cause === 'PAIN_ALREADY_SAVED')}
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
