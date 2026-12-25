import { SaveButton } from './SaveButton'
import { useState } from 'react'
import type { BodyArea, Exercise, SetPosition, SetRecord } from './core/contract'
import { s, fmt, exerciseName } from './labels'
import { fa } from './input'
import { Choices, Sheet, useApp } from './ui'

type Props = { close: () => void } & (
  | { exercise: string; at: SetPosition; choose: (items: Exercise[]) => void; record?: never }
  | { record: SetRecord; closed?: boolean }
)

export function Pain(props: Props) {
  const { state } = useApp()
  const { close, record } = props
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

      {record ? (
        <SaveButton
          className="red"
          closed={props.closed}
          command={{
            type: 'editSet',
            setId: record.id,
            rating: 'PAIN',
            area: area ?? undefined,
            noteFa: note.trim() || null,
          }}
          done={close}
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
