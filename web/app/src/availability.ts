import type { ActiveSession, BodyMuscle, CoreState, Exercise } from './core/contract'

// Only present exercises still in the current core's list, including the
// direct muscle when the exercise is offered as a helper.
export function available(state: CoreState, id: string) {
  const e = state.catalog[id]?.exercise
  return (
    state.gate.type === 'Open' &&
    e &&
    !e.careful &&
    state.muscles.some((m) => m.muscle === e.muscle && m.level && !m.blocked && m.exerciseIds.includes(id))
  )
}

// Explicitly chosen muscles keep their recovery warning. Stale automatic
// alternatives must also have a ready direct muscle.
export function alternativeAvailable(state: CoreState, id: string) {
  return available(state, id) && state.muscles.some(m => m.muscle === state.catalog[id].exercise.muscle && m.ready)
}

// Older engines supply no validated next exercise. Never infer it from slots.
export function upcoming(
  a: ActiveSession & {
    next?: { slotOrder: number; exercise: Exercise; muscle: BodyMuscle } | null
    nextBlocked?: boolean
  },
) {
  return a.nextBlocked || a.next?.exercise.careful ? 'blocked' : a.next
}
