import { loadEntry } from '../../core/index.mjs'
import type { Command, Equipment, CoreState, Exercise, LoadType, Reason, Result, SetRecord, Weekday } from './core/contract'
import s from './generated/strings'
import { fa, kg } from './input'
import { w } from './web'
export { s }
export const weekdays: Record<Weekday, string> = {
  SATURDAY: 'شنبه', SUNDAY: 'یکشنبه', MONDAY: 'دوشنبه', TUESDAY: 'سه‌شنبه',
  WEDNESDAY: 'چهارشنبه', THURSDAY: 'پنجشنبه', FRIDAY: 'جمعه',
}
export function fmt(pattern: string, ...args: (number | string)[]) {
  return pattern.replace(/%(\d+)\$s/g, (_, i) =>
    typeof args[i - 1] === 'number' ? fa(args[i - 1]) : String(args[i - 1]),
  )
}
export function label(key: string) {
  if (key === 'session_type_MUSCLE_DAY') return 'تمرین عضلات'
  return s[key.toLowerCase() as keyof typeof s]
}
export const exerciseName = (state: CoreState, id: string) => state.catalog[id]?.exercise.nameFa ?? id
export const equipmentName = (state: CoreState, id: string) =>
  state.equipment.find((e) => e.id === id || e.type === id)?.nameFa ?? id
export const assisted = (e?: Exercise) => e?.equipmentType === 'assisted_pullup_machine'
export function entry(state: CoreState, e: Exercise, grams: number, input = false, gear?: Equipment) {
  const converted = loadEntry(
    e.loadType,
    e.implementCount,
    state.onboarding.gym?.dumbbellMode ?? 'PER_HAND',
    input && assisted(e) ? -Math.abs(grams) : grams,
    input,
    gear,
  )
  if (!assisted(e)) return converted
  return {
    ...converted,
    display: Math.abs(converted.display),
    nearest: converted.nearest == null ? null : Math.abs(converted.nearest),
  }
}
export function shown(state: CoreState, e: Exercise | undefined, grams: number | null) {
  return kg(grams == null || !e ? grams : entry(state, e, grams).display)
}
export function loadLabel(
  state: CoreState,
  type: LoadType,
  g: number | null,
  exercise?: Exercise,
  bar?: number | null,
) {
  if (assisted(exercise)) return 'کیلو کمک'
  if (type === 'TOTAL' && exercise?.equipmentType === 'dumbbell') return s.load_single_dumbbell
  if (type === 'TOTAL' && exercise?.equipmentType === 'ez_bar') return 'وزن هالتر آماده'
  if (type === 'TOTAL' && bar) return fmt(s.load_total_with_bar, kg(bar))
  if (type === 'PER_HAND' && exercise?.implementCount === 1) return s.load_single_dumbbell
  if (type === 'PER_HAND' && state.onboarding.gym?.dumbbellMode === 'BOTH_HANDS') return s.load_both_hands
  if (type === 'BODYWEIGHT' && g) return g < 0 ? s.load_bodyweight_assist : s.load_bodyweight_extra
  return label('load_' + type)
}
export const repsText = (reps: number[]) => fa(reps.join('+'))
export function recordText(r: SetRecord, state: CoreState, last = false) {
  if (r.status !== 'DONE')
    return r.status === 'SKIPPED_PAIN' ? s.summary_set_chip_pain : s.summary_set_chip_skipped
  const load =
    r.loadGrams === null
      ? ''
      : shown(state, state.catalog[r.exerciseId]?.exercise, r.loadGrams) + ' ' + s.unit_kg_short
  const rating = r.correctedRating === 'PAIN' ? 'درد' : r.rating ? label('rating_' + r.rating) : ''
  if (assisted(state.catalog[r.exerciseId]?.exercise)) {
    const help = shown(state, state.catalog[r.exerciseId].exercise, r.loadGrams) + ' کیلو کمک'
    return last
      ? fmt(s.session_last_record, help, repsText(r.reps), rating)
      : (r.position.isWarmup ? 'گرم‌کردن · ' : '') +
          help +
          ' × ' +
          repsText(r.reps) +
          (rating ? ' · ' + rating : '')
  }
  const short = label('load_' + r.loadType + '_short')
  const meaning =
    last && short && r.loadType !== 'PER_HAND' && r.loadType !== 'TOTAL'
      ? short
      : loadLabel(
          state,
          r.loadType,
          r.loadGrams,
          state.catalog[r.exerciseId]?.exercise,
          state.equipment.find((e) => e.id === r.equipmentId)?.barWeightGrams,
        )
  return last
    ? fmt(s.session_last_record, load + ' ' + meaning, repsText(r.reps), rating)
    : fmt(
        r.position.isWarmup ? s.summary_set_chip_warmup : s.summary_set_chip_done,
        load,
        meaning,
        repsText(r.reps),
        rating,
      )
}
export const caution = {
  LOADED_BACK: 'این حرکت به کمر فشار می‌آورد.',
  BAR_OVER_BODY: 'وزنه بالای سینه یا سر قرار می‌گیرد.',
  KNEE_LOAD: 'این حرکت به زانو فشار می‌آورد.',
  SHOULDER_STRETCH: 'شانه زیر بار کشیده می‌شود.',
  SLIP_OR_SWING: 'ممکن است سُر بخوری یا تاب بخوری.',
}
export function reason(r: Reason, state: CoreState) {
  if (r.careful) return caution[r.careful]
  const base = label('reason_' + r.code)
  const days = r.args.find((a) => a.type === 'Days')?.count
  const steps = r.args.find((a) => a.type === 'Steps')?.count
  const percent = r.args.find((a) => a.type === 'Percent')?.value
  const reps = r.args.find((a) => a.type === 'Reps')?.count
  const cycle = r.args.find((a) => a.type === 'Cycle')?.cause
  const tag = r.args.find((a) => a.type === 'Limit')?.tag
  switch (r.code) {
    case 'START_ESTIMATE':
      return w.estimate
    case 'START_TOO_HEAVY':
      return w.heavyMinimum
    case 'PLANNED':
      return 'طبق برنامهٔ امروز'
    case 'SUBSTITUTED':
      return fmt(base, exerciseName(state, r.args.find((a) => a.type === 'ExerciseId')?.id ?? ''))
    case 'MISSING_EQUIPMENT':
      return fmt(base, equipmentName(state, r.args.find((a) => a.type === 'EquipmentType')?.id ?? ''))
    case 'MOVEMENT_LIMIT':
      return fmt(base, tag ? label('biotag_' + tag) : '')
    case 'LARGE_STEP':
      if (reps != null) return fmt(s.reason_large_step_reps, reps)
      break
    case 'ABSENCE_RETURN':
      if (days != null && percent != null) return fmt(s.reason_absence_return_percent, days, percent)
      if (days != null && steps != null) return fmt(s.reason_absence_return_steps, days, steps)
      break
    case 'BODYWEIGHT_MINIMUM':
      if (days != null) return fmt(s.reason_bodyweight_minimum_days, days)
      break
    case 'DELOAD':
      if (cycle) return cycle === 'TRAINING_WEEKS' ? s.reason_deload_weeks : s.reason_deload_fatigue
      break
    case 'LIGHTER_CHOSEN':
      if (r.args.some((a) => a.type === 'FewerRepsAllowed')) return base + ' ' + s.reason_fewer_reps_suffix
  }
  return base
}
export function failure(result: Result, command?: Command) {
  switch (result.type) {
    case 'Failed':
      if (command?.type === 'planDay' && result.cause === 'INVALID_INPUT')
        return 'این انتخاب جا نشد. اول یکی از حرکت‌ها را بردار.'
      if (result.cause === 'SAVE_FAILED' && command) {
        switch (command.type) {
          case 'reportPain':
          case 'answerStillInPain':
          case 'reactivateManually':
            return s.storage_fail_pain
          case 'editSet':
            return command.rating === 'PAIN' ? s.storage_fail_pain : s.log_fail_save_failed
          case 'save':
            return s.storage_fail_onboarding
          case 'updateHealth':
          case 'setMovementLimits':
          case 'confirmClearance':
            return s.storage_fail_health
          case 'confirmNewEquipment':
            return s.storage_fail_equipment
          case 'adjust':
          case 'skip':
            return s.storage_fail_timer
          case 'finish':
            return s.storage_fail_finish
          case 'logSet':
          case 'logWarmup':
          case 'logClusterPart':
          case 'finishCluster':
            return s.log_fail_save_failed
          default:
            return w.storage
        }
      }
      return (
        label('log_fail_' + result.cause) ??
        label('backup_fail_' + result.cause) ??
        (
          {
            PAIN_UNCONFIRMED: 'stopped' in result && result.stopped === false ? w.painRetry : w.painUnconfirmed,
            NEEDS_CONNECTION: w.connection,
            VISIT_EXPIRED: w.visitExpired,
            OTHER_DEVICE_ACTIVE: w.other,
            INITIAL_SYNC_REQUIRED: w.first,
            CONFIRM_EXPORT_REQUIRED: w.replace,
            EXPORT_OUTDATED: w.outdated,
            INVALID_INPUT: s.save_result_invalid,
            DUPLICATE_EXERCISE: 'این حرکت در تمرین امروز هست.',
            DAY_EXERCISE_LIMIT: 'تعداد حرکت‌های امروز به سقف رسیده است.',
            DAY_SET_LIMIT: 'با افزودن این حرکت، تعداد ست‌های امروز از سقف می‌گذرد.',
            WEEK_SET_LIMIT: 'با افزودن این حرکت، تعداد ست‌های هفته از سقف می‌گذرد.',
            MUSCLE_SET_LIMIT: 'با افزودن این حرکت، یکی از عضله‌های درگیر از سقف ست‌های هفتگی می‌گذرد.',
            STALE_OFFER: s.choice_failed,
            TOO_LARGE: w.syncLabels.TOO_LARGE,
            SYNC_FAILED: w.syncLabels.ERROR,
          } as Record<string, string>
        )[result.cause] ??
        w.storage
      )
    case 'SaveFailed':
      return s.start_fail_save
    case 'AlreadyLogged':
      return s.log_already_logged
    case 'StalePosition':
      return s.log_stale_position
    case 'GateClosed':
      return s.start_fail_gate_closed
    case 'InvalidSwap':
      return s.start_fail_invalid_swap
    case 'NoAllowedExercises':
      return s.start_fail_no_exercises
    case 'OnboardingIncomplete':
      return s.start_fail_onboarding
  }
}
