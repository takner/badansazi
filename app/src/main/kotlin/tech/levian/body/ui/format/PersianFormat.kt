package tech.levian.body.ui.format

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import tech.levian.body.R
import tech.levian.body.contract.StorageAction
import tech.levian.body.model.*

private val PERSIAN_DIGITS = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
private const val LRI = "\u2066" // Left-to-Right Isolate
private const val PDI = "\u2069" // Pop Directional Isolate

/** Converts Latin and Arabic-Indic digits to Persian digits and '.' to Persian decimal separator '٫'. */
fun toPersianDigits(input: String, numericPunctuation: Boolean = true): String = buildString(input.length) {
    for (ch in input) {
        when (ch) {
            in '0'..'9' -> append(PERSIAN_DIGITS[ch - '0'])
            in '\u0660'..'\u0669' -> append(PERSIAN_DIGITS[ch - '\u0660'])
            '.' -> append(if (numericPunctuation) '٫' else ch)
            '-' -> append(if (numericPunctuation) '−' else ch)
            else -> append(ch)
        }
    }
}

/** Normalizes Persian/Arabic digits, decimal separators and minus signs to ASCII for numeric parsing. */
fun toLatinDigits(input: String): String = buildString(input.length) {
    for (ch in input) {
        when (ch) {
            in '\u06F0'..'\u06F9' -> append(('0'.code + (ch - '\u06F0')).toChar())
            in '\u0660'..'\u0669' -> append(('0'.code + (ch - '\u0660')).toChar())
            '٫', '،', ',', '/' -> append('.')
            '−', '–', '—' -> append('-')
            else -> append(ch)
        }
    }
}

val PersianNumberTransformation = androidx.compose.ui.text.input.VisualTransformation { value ->
    androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(toPersianDigits(value.text)),
        androidx.compose.ui.text.input.OffsetMapping.Identity)
}

/** Body measurements and goal distances are displayed to the nearest tenth of a kg. */
fun formatBodyWeightKg(grams: Int): String =
    toPersianDigits(java.math.BigDecimal.valueOf(grams.toLong(), 3)
        .setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString())

fun formatPersianInt(value: Int): String {
    val raw = if (value < 0) "$LRI-${abs(value)}$PDI" else value.toString()
    return toPersianDigits(raw)
}

/**
 * Formats integer grams into Persian kilograms without trailing zeros (e.g. 22500 -> "۲۲٫۵", 50000 -> "۵۰").
 * Uses LRI/PDI when signed so signs never flip in RTL text.
 */
fun formatWeightKg(grams: Int, showPlusSign: Boolean = false): String {
    val absGrams = abs(grams)
    val whole = absGrams / 1000
    val rem = absGrams % 1000
    val number = if (rem == 0) {
        whole.toString()
    } else {
        val frac = rem.toString().padStart(3, '0').trimEnd('0')
        "$whole.$frac"
    }
    val signed = when {
        grams < 0 -> "$LRI-$number$PDI"
        grams > 0 && showPlusSign -> "$LRI+$number$PDI"
        else -> number
    }
    return toPersianDigits(signed)
}

/**
 * Converts stored grams into displayed grams according to DumbbellEntryMode (ONB-03).
 * Single-dumbbell lifts (implementCount == 1) always display one dumbbell in both modes.
 */
fun displayGramsForMode(
    storedGrams: Int,
    loadType: LoadType,
    implementCount: Int,
    dumbbellMode: DumbbellEntryMode,
): Int {
    return if (loadType == LoadType.PER_HAND && implementCount >= 2 && dumbbellMode == DumbbellEntryMode.BOTH_HANDS) {
        storedGrams * 2
    } else {
        storedGrams
    }
}

/** Converts user-entered display grams back into storage grams (always per hand for dumbbells). */
fun storageGramsFromDisplay(
    displayGrams: Int,
    loadType: LoadType,
    implementCount: Int,
    dumbbellMode: DumbbellEntryMode,
): Int {
    return if (loadType == LoadType.PER_HAND && implementCount >= 2 && dumbbellMode == DumbbellEntryMode.BOTH_HANDS) {
        (displayGrams / 2.0).roundToInt()
    } else {
        displayGrams
    }
}

/**
 * Parses user weight input in kg (Persian or Latin digits, optional sign for bodyweight) into integer grams.
 * Returns null for empty or invalid strings.
 */
fun parseWeightInputToGrams(input: String, allowNegative: Boolean = false): Int? {
    val cleaned = toLatinDigits(input).removeSurrounding(LRI, PDI).trim().replace(" ", "")
    if (cleaned.isEmpty() || cleaned == "-" || cleaned == "+" || cleaned == ".") return null
    val kg = cleaned.toDoubleOrNull() ?: return null
    if (!kg.isFinite()) return null
    if (!allowNegative && kg < 0.0) return null
    val grams = (kg * 1000.0).roundToInt()
    if (abs(grams) > 1_000_000) return null // 1000 kg sanity bound
    return grams
}

/** Formats countdown seconds as LTR-isolated Persian MM:SS (e.g. "۰۱:۳۰") so digits never mirror. */
fun formatDurationMmSs(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val mins = clamped / 60
    val secs = clamped % 60
    val raw = "%02d:%02d".format(mins, secs)
    return "$LRI${toPersianDigits(raw)}$PDI"
}

/** Formats cluster reps like [2, 2, 1] as "۲+۲+۱" in LTR order so part 1..3 never mirror. */
fun formatClusterReps(parts: List<Int>): String {
    val joined = parts.joinToString("+") { it.toString() }
    return "$LRI${toPersianDigits(joined)}$PDI"
}

/** Formats a signed step badge like "+۲٫۵" or "−۲٫۵" in LTR isolation. */
fun formatStepDelta(deltaGrams: Int, positive: Boolean): String {
    val prefix = if (positive) "+" else "-"
    return "$LRI${toPersianDigits(prefix + formatWeightKg(abs(deltaGrams)))}$PDI"
}

/** Resolves the mandatory SES-06 LoadType label for any weight display. */
fun formatLoadTypeLabel(
    context: Context,
    loadType: LoadType,
    grams: Int? = null,
    implementCount: Int = 2,
    dumbbellMode: DumbbellEntryMode = DumbbellEntryMode.PER_HAND,
    barWeightGrams: Int? = null,
): String = when (loadType) {
    LoadType.PER_HAND -> when {
        implementCount == 1 -> context.getString(R.string.load_single_dumbbell)
        dumbbellMode == DumbbellEntryMode.BOTH_HANDS -> context.getString(R.string.load_both_hands)
        else -> context.getString(R.string.load_per_hand)
    }
    LoadType.TOTAL -> if (barWeightGrams != null && barWeightGrams > 0) {
        context.getString(R.string.load_total_with_bar, formatWeightKg(barWeightGrams))
    } else {
        context.getString(R.string.load_total)
    }
    LoadType.PLATES_ADDED -> context.getString(R.string.load_plates_added)
    LoadType.MACHINE_STACK -> context.getString(R.string.load_machine_stack)
    LoadType.BODYWEIGHT -> when {
        grams == null || grams == 0 -> context.getString(R.string.load_bodyweight)
        grams > 0 -> context.getString(R.string.load_bodyweight_extra)
        else -> context.getString(R.string.load_bodyweight_assist)
    }
}

@Composable
fun loadTypeLabel(
    loadType: LoadType,
    grams: Int? = null,
    implementCount: Int = 2,
    dumbbellMode: DumbbellEntryMode = DumbbellEntryMode.PER_HAND,
    barWeightGrams: Int? = null,
): String = when (loadType) {
    LoadType.PER_HAND -> when {
        implementCount == 1 -> stringResource(R.string.load_single_dumbbell)
        dumbbellMode == DumbbellEntryMode.BOTH_HANDS -> stringResource(R.string.load_both_hands)
        else -> stringResource(R.string.load_per_hand)
    }
    LoadType.TOTAL -> if (barWeightGrams != null && barWeightGrams > 0) {
        stringResource(R.string.load_total_with_bar, formatWeightKg(barWeightGrams))
    } else {
        stringResource(R.string.load_total)
    }
    LoadType.PLATES_ADDED -> stringResource(R.string.load_plates_added)
    LoadType.MACHINE_STACK -> stringResource(R.string.load_machine_stack)
    LoadType.BODYWEIGHT -> when {
        grams == null || grams == 0 -> stringResource(R.string.load_bodyweight)
        grams > 0 -> stringResource(R.string.load_bodyweight_extra)
        else -> stringResource(R.string.load_bodyweight_assist)
    }
}

@Composable
fun shortLoadTypeLabel(
    loadType: LoadType,
    grams: Int? = null,
    implementCount: Int = 2,
    dumbbellMode: DumbbellEntryMode = DumbbellEntryMode.PER_HAND,
): String = when (loadType) {
    LoadType.PER_HAND -> when {
        implementCount == 1 -> stringResource(R.string.load_single_dumbbell)
        dumbbellMode == DumbbellEntryMode.BOTH_HANDS -> stringResource(R.string.load_both_hands)
        else -> stringResource(R.string.load_per_hand)
    }
    LoadType.TOTAL -> stringResource(R.string.load_total_short)
    LoadType.PLATES_ADDED -> stringResource(R.string.load_plates_added_short)
    LoadType.MACHINE_STACK -> stringResource(R.string.load_machine_stack_short)
    LoadType.BODYWEIGHT -> when {
        grams == null || grams == 0 -> stringResource(R.string.load_bodyweight)
        grams > 0 -> stringResource(R.string.load_bodyweight_extra_short)
        else -> stringResource(R.string.load_bodyweight_assist_short)
    }
}

@StringRes
fun WarmupActivity.labelRes(): Int = when (this) {
    WarmupActivity.TREADMILL_WALK -> R.string.warmup_activity_treadmill
    WarmupActivity.STATIONARY_BIKE -> R.string.warmup_activity_bike
    WarmupActivity.STANDING_MARCH -> R.string.warmup_activity_march
}

@StringRes
fun SessionType.labelRes(): Int = when (this) {
    SessionType.UPPER_A -> R.string.session_type_upper_a
    SessionType.LOWER_A -> R.string.session_type_lower_a
    SessionType.UPPER_B -> R.string.session_type_upper_b
    SessionType.LOWER_B -> R.string.session_type_lower_b
}

@StringRes
fun SessionVariant.labelRes(): Int = when (this) {
    SessionVariant.FULL -> R.string.session_variant_full
    SessionVariant.SHORT -> R.string.session_variant_short
}

@StringRes
fun Muscle.labelRes(): Int = when (this) {
    Muscle.CHEST -> R.string.muscle_chest
    Muscle.BACK -> R.string.muscle_back
    Muscle.SHOULDERS -> R.string.muscle_shoulders
    Muscle.BICEPS -> R.string.muscle_biceps
    Muscle.TRICEPS -> R.string.muscle_triceps
    Muscle.QUADS -> R.string.muscle_quads
    Muscle.HAMSTRINGS -> R.string.muscle_hamstrings
    Muscle.GLUTES -> R.string.muscle_glutes
    Muscle.CALVES -> R.string.muscle_calves
    Muscle.CORE -> R.string.muscle_core
}

@StringRes
fun BodyArea.labelRes(): Int = when (this) {
    BodyArea.NECK -> R.string.area_neck
    BodyArea.SHOULDER -> R.string.area_shoulder
    BodyArea.ELBOW -> R.string.area_elbow
    BodyArea.WRIST -> R.string.area_wrist
    BodyArea.CHEST -> R.string.area_chest
    BodyArea.UPPER_BACK -> R.string.area_upper_back
    BodyArea.LOWER_BACK -> R.string.area_lower_back
    BodyArea.HIP -> R.string.area_hip
    BodyArea.KNEE -> R.string.area_knee
    BodyArea.ANKLE -> R.string.area_ankle
    BodyArea.OTHER -> R.string.area_other
}

@StringRes
fun BioTag.labelRes(): Int = when (this) {
    BioTag.AXIAL -> R.string.biotag_axial
    BioTag.OVERHEAD -> R.string.biotag_overhead
    BioTag.DEEP_KNEE -> R.string.biotag_deep_knee
    BioTag.HIP_HINGE -> R.string.biotag_hip_hinge
    BioTag.GRIP -> R.string.biotag_grip
    BioTag.SHOULDER_EXTENSION -> R.string.biotag_shoulder_extension
    BioTag.HIGH_BRACING -> R.string.biotag_high_bracing
    BioTag.SPINAL_FLEXION -> R.string.biotag_spinal_flexion
    BioTag.FLOOR_CONTACT -> R.string.biotag_floor_contact
}

@StringRes
fun BioTag.exampleRes(): Int = when (this) {
    BioTag.AXIAL -> R.string.biotag_axial_example
    BioTag.OVERHEAD -> R.string.biotag_overhead_example
    BioTag.DEEP_KNEE -> R.string.biotag_deep_knee_example
    BioTag.HIP_HINGE -> R.string.biotag_hip_hinge_example
    BioTag.GRIP -> R.string.biotag_grip_example
    BioTag.SHOULDER_EXTENSION -> R.string.biotag_shoulder_extension_example
    BioTag.HIGH_BRACING -> R.string.biotag_high_bracing_example
    BioTag.SPINAL_FLEXION -> R.string.biotag_spinal_flexion_example
    BioTag.FLOOR_CONTACT -> R.string.biotag_floor_contact_example
}

@StringRes
fun SetRating.labelRes(): Int = when (this) {
    SetRating.EASY -> R.string.rating_easy
    SetRating.OK -> R.string.rating_ok
    SetRating.HARD -> R.string.rating_hard
}

@StringRes
fun TimerKind.labelRes(): Int = when (this) {
    TimerKind.REST -> R.string.timer_rest_label
    TimerKind.CLUSTER_INTRA -> R.string.timer_cluster_intra_label
    TimerKind.CLUSTER_INTER -> R.string.timer_cluster_inter_label
}

@StringRes
fun HealthNotice.labelRes(): Int = when (this) {
    HealthNotice.UNREVIEWED_RULES -> R.string.notice_unreviewed_rules
    HealthNotice.DISCUSS_FASTING_WITH_CLINICIAN -> R.string.notice_discuss_fasting
}

@StringRes
fun LogFailure.messageRes(): Int = when (this) {
    LogFailure.SAVE_FAILED -> R.string.log_fail_save_failed
    LogFailure.WRONG_ACTION -> R.string.log_fail_wrong_action
    LogFailure.INVALID_LOAD -> R.string.log_fail_invalid_load
    LogFailure.INVALID_REPS -> R.string.log_fail_invalid_reps
    LogFailure.REST_RUNNING -> R.string.log_fail_rest_running
    LogFailure.UNDO_EXPIRED -> R.string.log_fail_undo_expired
    LogFailure.UNKNOWN_SET -> R.string.log_fail_unknown_set
    LogFailure.SUBSTITUTE_UNAVAILABLE -> R.string.log_fail_substitute_unavailable
    LogFailure.PAIN_DECISION_REQUIRED -> R.string.log_fail_pain_decision_required
    LogFailure.EXERCISE_UNAVAILABLE -> R.string.log_fail_exercise_unavailable
}

@StringRes
fun StorageAction.messageRes(): Int = when (this) {
    StorageAction.ONBOARDING -> R.string.storage_fail_onboarding
    StorageAction.HEALTH -> R.string.storage_fail_health
    StorageAction.EQUIPMENT -> R.string.storage_fail_equipment
    StorageAction.PAIN -> R.string.storage_fail_pain
    StorageAction.FINISH -> R.string.storage_fail_finish
    StorageAction.TIMER -> R.string.storage_fail_timer
    StorageAction.PLAN -> R.string.storage_fail_plan
    StorageAction.READ -> R.string.storage_fail_read
}

fun LogResult.errorMessageRes(): Int? = when (this) {
    is LogResult.Saved -> null
    is LogResult.AlreadyLogged -> R.string.log_already_logged
    is LogResult.StalePosition -> R.string.log_stale_position
    is LogResult.Failed -> cause.messageRes()
}

@StringRes
fun StartResult.errorMessageRes(): Int? = when (this) {
    is StartResult.Started, is StartResult.AlreadyActive -> null
    is StartResult.GateClosed -> R.string.start_fail_gate_closed
    is StartResult.OnboardingIncomplete -> R.string.start_fail_onboarding
    StartResult.NoAllowedExercises -> R.string.start_fail_no_exercises
    is StartResult.InvalidSwap -> R.string.start_fail_invalid_swap
    StartResult.SaveFailed -> R.string.start_fail_save
}

/** Translates a typed engine Reason into Persian using strings.xml and catalog/equipment lookup. */
@Composable
fun formatReason(
    reason: Reason,
    exerciseName: (String) -> String,
    equipmentName: (String) -> String,
): String = when (reason.code) {
    ReasonCode.PLANNED -> stringResource(R.string.reason_planned)
    ReasonCode.SHORT_SESSION -> stringResource(R.string.reason_short_session)
    ReasonCode.SUBSTITUTED -> {
        val originalId = reason.args.filterIsInstance<ReasonArg.ExerciseId>().firstOrNull()?.id
        stringResource(R.string.reason_substituted, originalId?.let(exerciseName) ?: "")
    }
    ReasonCode.PROGRESS_STEP -> stringResource(R.string.reason_progress_step)
    ReasonCode.BUILD_REPS -> stringResource(R.string.reason_build_reps)
    ReasonCode.LARGE_STEP -> {
        val ceiling = reason.args.filterIsInstance<ReasonArg.Reps>().firstOrNull()?.count
        if (ceiling != null) {
            stringResource(R.string.reason_large_step_reps, formatPersianInt(ceiling))
        } else {
            stringResource(R.string.reason_large_step)
        }
    }
    ReasonCode.HOLD_LOAD -> stringResource(R.string.reason_hold_load)
    ReasonCode.ASSESSMENT_HOLD -> stringResource(R.string.reason_assessment_hold)
    ReasonCode.ABSENCE_RETURN -> {
        val days = reason.args.filterIsInstance<ReasonArg.Days>().firstOrNull()?.count
        val percent = reason.args.filterIsInstance<ReasonArg.Percent>().firstOrNull()?.value
        val steps = reason.args.filterIsInstance<ReasonArg.Steps>().firstOrNull()?.count
        when {
            days != null && percent != null -> stringResource(
                R.string.reason_absence_return_percent,
                toPersianDigits(days.toString()),
                formatPersianInt(percent),
            )
            days != null && steps != null -> stringResource(
                R.string.reason_absence_return_steps,
                toPersianDigits(days.toString()),
                formatPersianInt(steps),
            )
            else -> stringResource(R.string.reason_absence_return)
        }
    }
    ReasonCode.BODYWEIGHT_MINIMUM -> {
        val days = reason.args.filterIsInstance<ReasonArg.Days>().firstOrNull()?.count
        if (days != null) {
            stringResource(R.string.reason_bodyweight_minimum_days, toPersianDigits(days.toString()))
        } else {
            stringResource(R.string.reason_bodyweight_minimum)
        }
    }
    ReasonCode.REPEATED_MISS -> stringResource(R.string.reason_repeated_miss)
    ReasonCode.KEEP_CHOSEN -> stringResource(R.string.reason_keep_chosen)
    ReasonCode.LIGHTER_CHOSEN -> {
        val base = stringResource(R.string.reason_lighter_chosen)
        if (reason.args.any { it is ReasonArg.FewerRepsAllowed }) {
            "$base ${stringResource(R.string.reason_fewer_reps_suffix)}"
        } else base
    }
    ReasonCode.DELOAD -> {
        val cause = reason.args.filterIsInstance<ReasonArg.Cycle>().firstOrNull()?.cause
        val base = when (cause) {
            DeloadCause.TRAINING_WEEKS -> stringResource(R.string.reason_deload_weeks)
            DeloadCause.HARD_SETS_AND_REGRESSIONS -> stringResource(R.string.reason_deload_fatigue)
            null -> stringResource(R.string.reason_deload)
        }
        if (reason.args.any { it is ReasonArg.FewerRepsAllowed }) {
            "$base ${stringResource(R.string.reason_fewer_reps_suffix)}"
        } else base
    }
    ReasonCode.RESUME_LOAD -> stringResource(R.string.reason_resume_load)
    ReasonCode.CLUSTER_IN_PROGRESS -> stringResource(R.string.reason_cluster_in_progress)
    ReasonCode.PREVIOUS_SET_THIS_SESSION -> stringResource(R.string.reason_previous_set_this_session)
    ReasonCode.FIRST_LOG -> stringResource(R.string.reason_first_log)
    ReasonCode.LAST_COMPARABLE_SET -> stringResource(R.string.reason_last_comparable_set)
    ReasonCode.WARMUP -> stringResource(R.string.reason_warmup)
    ReasonCode.LIGHT_WARMUP -> stringResource(R.string.reason_light_warmup)
    ReasonCode.MISSING_EQUIPMENT -> {
        val equipType = reason.args.filterIsInstance<ReasonArg.EquipmentType>().firstOrNull()?.id
        stringResource(R.string.reason_missing_equipment, equipType?.let(equipmentName) ?: "")
    }
    ReasonCode.MOVEMENT_LIMIT -> {
        val tag = reason.args.filterIsInstance<ReasonArg.Limit>().firstOrNull()?.tag
        stringResource(R.string.reason_movement_limit, tag?.let { stringResource(it.labelRes()) } ?: "")
    }
    ReasonCode.FLOOR_CONTACT -> stringResource(R.string.reason_floor_contact)
    ReasonCode.PAIN_SUSPENSION -> stringResource(R.string.reason_pain_suspension)
    ReasonCode.BODYWEIGHT_DISABLED -> stringResource(R.string.reason_bodyweight_disabled)
    ReasonCode.NO_ALLOWED_SUBSTITUTE -> stringResource(R.string.reason_no_allowed_substitute)
    ReasonCode.PAIN_RETURN -> stringResource(R.string.reason_pain_return)
    ReasonCode.PAIN_RETURN_AT_MINIMUM -> stringResource(R.string.reason_pain_return_at_minimum)
}

fun formatDurationRange(range: IntRange, context: Context): String {
    return if (range.first == range.last) {
        formatPersianInt(range.first)
    } else {
        context.getString(
            R.string.home_duration_range,
            formatPersianInt(range.first),
            formatPersianInt(range.last),
        )
    }
}

@Composable
fun formatDurationRange(range: IntRange): String {
    return if (range.first == range.last) {
        formatPersianInt(range.first)
    } else {
        stringResource(
            R.string.home_duration_range,
            formatPersianInt(range.first),
            formatPersianInt(range.last),
        )
    }
}

fun formatTimeHhMm(time: LocalTime): String {
    val raw = "%02d:%02d".format(time.hour, time.minute)
    return "$LRI${toPersianDigits(raw)}$PDI"
}

@StringRes
fun GoalType.labelRes(): Int = when (this) {
    GoalType.MAINTAIN_WEIGHT -> R.string.onb_goal_maintain
    GoalType.CHANGE_WEIGHT -> R.string.onb_goal_change
    GoalType.PERFORMANCE -> R.string.onb_goal_performance
    GoalType.MUSCLE_FOCUS -> R.string.onb_goal_muscle
}

@StringRes
fun Experience.labelRes(): Int = when (this) {
    Experience.BEGINNER -> R.string.onb_exp_beginner
    Experience.INTERMEDIATE -> R.string.onb_exp_intermediate
    Experience.ADVANCED -> R.string.onb_exp_advanced
}

@StringRes
fun HealthAnswer.labelRes(): Int = when (this) {
    HealthAnswer.YES -> R.string.health_answer_yes
    HealthAnswer.NO -> R.string.health_answer_no
    HealthAnswer.UNKNOWN -> R.string.health_answer_unknown
}

@StringRes
fun RedFlag.labelRes(): Int = when (this) {
    RedFlag.EXERTIONAL_CHEST_PAIN -> R.string.redflag_chest_pain
    RedFlag.EXERTIONAL_FAINTING_OR_SEVERE_DIZZINESS -> R.string.redflag_fainting
    RedFlag.BREATHLESSNESS_WITH_LIGHT_ACTIVITY -> R.string.redflag_breathlessness
    RedFlag.HEART_DISEASE_WITHOUT_CLEARANCE -> R.string.redflag_heart_disease
    RedFlag.ADVISED_AGAINST_EXERCISE -> R.string.redflag_advised_against
    RedFlag.RECENT_SURGERY_WITHOUT_CLEARANCE -> R.string.redflag_recent_surgery
}

@StringRes
fun HealthTag.labelRes(): Int = when (this) {
    HealthTag.LOWER_BACK -> R.string.healthtag_lower_back
    HealthTag.NECK -> R.string.healthtag_neck
    HealthTag.SHOULDER -> R.string.healthtag_shoulder
    HealthTag.KNEE -> R.string.healthtag_knee
    HealthTag.WRIST_ELBOW -> R.string.healthtag_wrist_elbow
    HealthTag.HIGH_BP -> R.string.healthtag_high_bp
    HealthTag.HERNIA -> R.string.healthtag_hernia
    HealthTag.PREGNANCY -> R.string.healthtag_pregnancy
    HealthTag.KIDNEY -> R.string.healthtag_kidney
    HealthTag.DIABETES -> R.string.healthtag_diabetes
    HealthTag.GLUCOSE_LOWERING_MED -> R.string.healthtag_glucose_med
    HealthTag.EATING_DISORDER -> R.string.healthtag_eating_disorder
}

@StringRes
fun DayOfWeek.persianLabelRes(): Int = when (this) {
    DayOfWeek.SATURDAY -> R.string.day_sat
    DayOfWeek.SUNDAY -> R.string.day_sun
    DayOfWeek.MONDAY -> R.string.day_mon
    DayOfWeek.TUESDAY -> R.string.day_tue
    DayOfWeek.WEDNESDAY -> R.string.day_wed
    DayOfWeek.THURSDAY -> R.string.day_thu
    DayOfWeek.FRIDAY -> R.string.day_fri
}

/** Persian week order: Saturday through Friday (PRD section 12). */
val PERSIAN_WEEK_DAYS: List<DayOfWeek> = listOf(
    DayOfWeek.SATURDAY,
    DayOfWeek.SUNDAY,
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY,
)

/** Selectable movement limits (FLOOR_CONTACT is always enforced and cannot be turned off). */
val SELECTABLE_MOVEMENT_LIMITS: List<BioTag> = BioTag.entries.filter { it != BioTag.FLOOR_CONTACT }

private val JALALI_MONTH_NAMES = arrayOf(
    "فروردین", "اردیبهشت", "خرداد",
    "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر",
    "دی", "بهمن", "اسفند",
)

/**
 * Pure Gregorian-to-Jalali (Shamsi) conversion (Borkowski algorithm, exact for 1900..2100+).
 * Returns Triple(jy, jm (1..12), jd (1..31)).
 */
fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
    val gDaysInMonth = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
    val gy2 = if (gm > 2) gy + 1 else gy
    var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) + ((gy2 + 399) / 400) + gd + gDaysInMonth[gm - 1]
    var jy = -1595 + (33 * (days / 12053))
    days %= 12053
    jy += 4 * (days / 1461)
    days %= 1461
    if (days > 365) {
        jy += (days - 1) / 365
        days = (days - 1) % 365
    }
    val jm: Int
    val jd: Int
    if (days < 186) {
        jm = 1 + days / 31
        jd = 1 + (days % 31)
    } else {
        jm = 7 + (days - 186) / 30
        jd = 1 + ((days - 186) % 30)
    }
    return Triple(jy, jm, jd)
}

/** Formats a [LocalDate] as Persian Jalali date, e.g. «۱۹ آذر ۱۴۰۵». */
fun formatJalaliDate(date: LocalDate): String {
    val (jy, jm, jd) = gregorianToJalali(date.year, date.monthValue, date.dayOfMonth)
    val monthName = JALALI_MONTH_NAMES[(jm - 1).coerceIn(0, 11)]
    return "${formatPersianInt(jd)} $monthName ${formatPersianInt(jy)}"
}

/** Formats an [Instant] as Persian Jalali date in the given timezone. */
fun formatJalaliDate(instant: Instant, zoneId: ZoneId = ZoneId.systemDefault()): String =
    formatJalaliDate(instant.atZone(zoneId).toLocalDate())

/** Formats an [Instant] as Persian Jalali date + HH:MM time, e.g. «۱۹ آذر ۱۴۰۵ · ۱۸:۰۰». */
fun formatJalaliDateTime(instant: Instant, zoneId: ZoneId = ZoneId.systemDefault()): String {
    val zdt = instant.atZone(zoneId)
    val dateStr = formatJalaliDate(zdt.toLocalDate())
    val hh = zdt.hour.toString().padStart(2, '0')
    val mm = zdt.minute.toString().padStart(2, '0')
    return "$dateStr · ${toPersianDigits("$hh:$mm")}"
}

/** Formats byte size as Persian megabytes (e.g. «۱۸٫۵ مگابایت») or kilobytes. */
fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "${formatPersianInt(0)} کیلوبایت"
    if (bytes < 1024L * 1024L) {
        val kb = ((bytes + 512L) / 1024L).coerceAtLeast(1L)
        return "${toPersianDigits(kb.toString())} کیلوبایت"
    }
    val tenthsMb = (bytes * 10L + (1024L * 1024L / 2L)) / (1024L * 1024L)
    val whole = tenthsMb / 10L
    val frac = tenthsMb % 10L
    val num = if (frac == 0L) whole.toString() else "$whole.$frac"
    return "${toPersianDigits(num)} مگابایت"
}

@StringRes
fun BackupFailure.messageRes(): Int = when (this) {
    BackupFailure.WRONG_PASSWORD -> R.string.backup_fail_wrong_password
    BackupFailure.CORRUPT -> R.string.backup_fail_corrupt
    BackupFailure.NEWER_SCHEMA -> R.string.backup_fail_newer_schema
    BackupFailure.NO_SPACE -> R.string.backup_fail_no_space
    BackupFailure.FILE_UNAVAILABLE -> R.string.backup_fail_file_unavailable
    BackupFailure.EMPTY_PASSWORD -> R.string.backup_fail_empty_password
    BackupFailure.PREVIEW_REQUIRED -> R.string.backup_fail_preview_required
    BackupFailure.UNAVAILABLE -> R.string.backup_fail_unavailable
}

@StringRes
fun UpdateFailure.messageRes(): Int = when (this) {
    UpdateFailure.NETWORK -> R.string.update_fail_network
    UpdateFailure.INVALID_MANIFEST -> R.string.update_fail_invalid_manifest
    UpdateFailure.UNTRUSTED_URL -> R.string.update_fail_untrusted_url
    UpdateFailure.INSUFFICIENT_SPACE -> R.string.update_fail_insufficient_space
    UpdateFailure.INCOMPLETE_DOWNLOAD -> R.string.update_fail_incomplete_download
    UpdateFailure.UNAVAILABLE -> R.string.update_fail_unavailable
    UpdateFailure.INVALID_APK -> R.string.update_fail_invalid_apk
    UpdateFailure.INCOMPATIBLE_SDK -> R.string.update_fail_incompatible_sdk
}

@StringRes
fun InstallerResult.messageRes(): Int = when (this) {
    InstallerResult.OPENED -> R.string.update_installer_opened
    InstallerResult.PERMISSION_REQUIRED -> R.string.update_installer_permission_required
    InstallerResult.INVALID_APK -> R.string.update_installer_invalid_apk
    InstallerResult.UNAVAILABLE -> R.string.update_installer_unavailable
}

/** Formats integer millimetres as Persian centimetres (e.g. 890 -> "۸۹", 895 -> "۸۹٫۵"). */
fun formatCmFromMm(mm: Int): String {
    val absMm = abs(mm)
    val whole = absMm / 10
    val frac = absMm % 10
    val number = if (frac == 0) whole.toString() else "$whole.$frac"
    val signed = if (mm < 0) "$LRI-$number$PDI" else number
    return toPersianDigits(signed)
}

/** Parses user centimetre input (Persian or Latin digits) into integer millimetres. */
fun parseCmInputToMm(input: String): Int? {
    val cleaned = toLatinDigits(input).removeSurrounding(LRI, PDI).trim().replace(" ", "")
    if (cleaned.isEmpty() || cleaned == "-" || cleaned == "+" || cleaned == ".") return null
    val cm = cleaned.toDoubleOrNull() ?: return null
    if (!cm.isFinite() || cm <= 0.0) return null
    val mm = (cm * 10.0).roundToInt()
    if (mm !in 100..2500) return null // 10 cm .. 250 cm sanity bound
    return mm
}

@StringRes
fun SaveResult.messageRes(): Int? = when (this) {
    SaveResult.SAVED -> null
    SaveResult.INVALID_INPUT -> R.string.save_result_invalid
    SaveResult.NOT_FOUND -> R.string.save_result_not_found
    SaveResult.UNAVAILABLE -> R.string.save_result_unavailable
}

@StringRes
fun GoalDirection.labelRes(): Int = when (this) {
    GoalDirection.CUT -> R.string.goal_dir_cut
    GoalDirection.MAINTAIN -> R.string.goal_dir_maintain
    GoalDirection.GAIN -> R.string.goal_dir_gain
}

@StringRes
fun GoalDirection.descRes(): Int = when (this) {
    GoalDirection.CUT -> R.string.goal_dir_cut_desc
    GoalDirection.MAINTAIN -> R.string.goal_dir_maintain_desc
    GoalDirection.GAIN -> R.string.goal_dir_gain_desc
}

@StringRes
fun MeasureKind.labelRes(): Int = when (this) {
    MeasureKind.WEIGHT -> R.string.measure_kind_weight
    MeasureKind.WAIST -> R.string.measure_kind_waist
    MeasureKind.ARM -> R.string.measure_kind_arm
}

@StringRes
fun IndicatorKind.labelRes(): Int = when (this) {
    IndicatorKind.WEIGHT -> R.string.indicator_kind_weight
    IndicatorKind.WAIST -> R.string.indicator_kind_waist
    IndicatorKind.ARM -> R.string.indicator_kind_arm
    IndicatorKind.STRENGTH -> R.string.indicator_kind_strength
}

@StringRes
fun IndicatorState.labelRes(): Int = when (this) {
    IndicatorState.OK -> R.string.indicator_state_ok
    IndicatorState.NOT_ENOUGH_DATA -> R.string.indicator_state_not_enough_data
    IndicatorState.STALE -> R.string.indicator_state_stale
    IndicatorState.OPPOSITE_DIRECTION -> R.string.indicator_state_opposite
    IndicatorState.PASSED_TARGET -> R.string.indicator_state_passed
    IndicatorState.IN_RANGE -> R.string.indicator_state_in_range
    IndicatorState.OUT_OF_RANGE -> R.string.indicator_state_out_of_range
}

@StringRes
fun PhotoPose.labelRes(): Int = when (this) {
    PhotoPose.FRONT -> R.string.photo_pose_front
    PhotoPose.SIDE -> R.string.photo_pose_side
    PhotoPose.BACK -> R.string.photo_pose_back
}

/**
 * Formats an indicator's distance to goal in plain Persian words (GOL-03, GOL-04),
 * e.g. «۱ کیلو از فاصلهٔ ۲ کیلویی طی شده».
 */
fun formatGoalDistanceText(context: Context, indicator: Indicator): String? {
    val current = indicator.current ?: return null
    val span = indicator.span ?: return null
    if (indicator.state == IndicatorState.NOT_ENOUGH_DATA) return null

    val isCm = indicator.kind == IndicatorKind.WAIST || indicator.kind == IndicatorKind.ARM
    fun fmt(v: Int) = if (isCm) formatCmFromMm(v) else formatBodyWeightKg(v)
    val unit = context.getString(if (isCm) R.string.unit_cm else R.string.unit_kg_short)
    val unitAdj = context.getString(if (isCm) R.string.unit_cm_adj else R.string.unit_kg_adj)

    if (span.start == span.target) {
        val diff = abs(current - span.target)
        return if (diff == 0) {
            context.getString(R.string.goal_distance_exact)
        } else {
            context.getString(R.string.goal_distance_from_target, fmt(diff), unit)
        }
    }

    val totalDist = abs(span.target - span.start)
    val signedDelta = current - span.start
    val towardTarget = if (span.target > span.start) signedDelta else -signedDelta

    return when {
        towardTarget < 0 -> context.getString(
            R.string.goal_distance_opposite,
            fmt(abs(towardTarget)),
            unit,
        )
        towardTarget > totalDist -> context.getString(
            R.string.goal_distance_passed,
            fmt(totalDist),
            unitAdj,
            fmt(towardTarget - totalDist),
            unit,
        )
        else -> context.getString(
            R.string.goal_distance_progress,
            fmt(towardTarget),
            unit,
            fmt(totalDist),
            unitAdj,
        )
    }
}

@Composable
fun formatGoalDistanceText(indicator: Indicator): String? {
    val context = androidx.compose.ui.platform.LocalContext.current
    return formatGoalDistanceText(context, indicator)
}

/**
 * Normalizes a numeric field value so typed ASCII/Arabic digits always render as Persian digits.
 */
fun normalizePersianNumericInput(input: String, allowDecimal: Boolean = false): String {
    val latin = toLatinDigits(input)
    var sawDecimal = false
    val filtered = buildString(latin.length) {
        for (ch in latin) {
            when {
                ch in '0'..'9' -> append(ch)
                allowDecimal && ch == '.' && !sawDecimal -> {
                    sawDecimal = true
                    append('.')
                }
            }
        }
    }
    return toPersianDigits(filtered)
}

fun parsePositiveIntInput(input: String): Int? {
    val cleaned = toLatinDigits(input).trim()
    if (cleaned.isEmpty()) return null
    return cleaned.toIntOrNull()?.takeIf { it > 0 }
}

fun formatDoublePersian(value: Double): String {
    val tenths = (value * 10.0).roundToInt()
    val whole = tenths / 10
    val frac = abs(tenths % 10)
    val raw = if (frac == 0) whole.toString() else "$whole.$frac"
    return toPersianDigits(raw)
}

fun formatMinutesAsPersianDuration(minutes: Int, context: Context): String {
    val safe = minutes.coerceAtLeast(0)
    val hours = safe / 60
    val rem = safe % 60
    return when {
        hours > 0 && rem > 0 -> context.getString(
            R.string.food_duration_hours_minutes,
            formatPersianInt(hours),
            formatPersianInt(rem),
        )
        hours > 0 -> context.getString(R.string.food_duration_hours, formatPersianInt(hours))
        else -> context.getString(R.string.food_duration_minutes, formatPersianInt(rem))
    }
}

fun formatMealIndexLabel(index: Int, context: Context): String = when (index) {
    0 -> context.getString(R.string.food_meal_first)
    1 -> context.getString(R.string.food_meal_second)
    2 -> context.getString(R.string.food_meal_third)
    else -> context.getString(R.string.food_meal_numbered, formatPersianInt(index + 1))
}

@Composable
fun mealIndexLabel(index: Int): String = formatMealIndexLabel(index, androidx.compose.ui.platform.LocalContext.current)

@StringRes
fun Allergen.labelRes(): Int = when (this) {
    Allergen.DAIRY -> R.string.allergen_dairy
    Allergen.EGG -> R.string.allergen_egg
    Allergen.GLUTEN -> R.string.allergen_gluten
    Allergen.PEANUT -> R.string.allergen_peanut
    Allergen.TREE_NUT -> R.string.allergen_tree_nut
    Allergen.SOY -> R.string.allergen_soy
    Allergen.FISH -> R.string.allergen_fish
    Allergen.SHELLFISH -> R.string.allergen_shellfish
    Allergen.SESAME -> R.string.allergen_sesame
}

@StringRes
fun MealMoment.labelRes(): Int = when (this) {
    MealMoment.BEFORE_TRAINING -> R.string.meal_moment_before
    MealMoment.AFTER_TRAINING -> R.string.meal_moment_after
    MealMoment.REGULAR -> R.string.meal_moment_regular
}

@StringRes
fun DayShape.labelRes(): Int = when (this) {
    DayShape.INSIDE_WINDOW -> R.string.day_shape_inside
    DayShape.FASTED -> R.string.day_shape_fasted
    DayShape.AFTER_WINDOW -> R.string.day_shape_after
    DayShape.REST_DAY -> R.string.day_shape_rest
}

@StringRes
fun FoodReason.labelRes(): Int = when (this) {
    FoodReason.BEFORE_TRAINING -> R.string.food_reason_before
    FoodReason.AFTER_TRAINING -> R.string.food_reason_after
    FoodReason.REGULAR_MEAL -> R.string.food_reason_regular
    FoodReason.NO_MATCH -> R.string.food_reason_no_match
    FoodReason.NO_ALTERNATIVE -> R.string.food_reason_no_alternative
    FoodReason.SPECIALIST_REFERRAL -> R.string.food_reason_referral
    FoodReason.FASTED_TRAINING -> R.string.food_reason_fasted
    FoodReason.LATE_TRAINING -> R.string.food_reason_late
    FoodReason.SHORT_FASTING_WINDOW -> R.string.food_reason_short_fasting
    FoodReason.UNREVIEWED -> R.string.food_reason_unreviewed
}

fun formatDayChoiceLabel(choice: DayChoice, context: Context): String = when (choice) {
    is DayChoice.MoveWindow -> context.getString(
        R.string.food_choice_move_window,
        formatTimeHhMm(choice.start),
        formatTimeHhMm(choice.end),
    )
    is DayChoice.MoveMeal -> context.getString(
        R.string.food_choice_move_meal,
        formatMealIndexLabel(choice.meal, context),
        formatTimeHhMm(choice.to),
    )
    is DayChoice.MoveTraining -> context.getString(
        R.string.food_choice_move_training,
        formatTimeHhMm(choice.to),
    )
    DayChoice.KeepPlan -> context.getString(R.string.food_choice_keep_plan)
}

@StringRes
fun WeekReason.labelRes(): Int = when (this) {
    WeekReason.ON_TRACK -> R.string.week_reason_on_track
    WeekReason.COMPLETE -> R.string.week_reason_complete
    WeekReason.SHIELD_USED -> R.string.week_reason_shield_used
    WeekReason.SHIELD_EARNED -> R.string.week_reason_shield_earned
    WeekReason.STREAK_RESET -> R.string.week_reason_streak_reset
    WeekReason.PAUSED -> R.string.week_reason_paused
    WeekReason.AT_RISK -> R.string.week_reason_at_risk
    WeekReason.MISSED -> R.string.week_reason_missed
    WeekReason.SESSION_MOVED -> R.string.week_reason_session_moved
}

@StringRes
fun PauseKind.labelRes(): Int = when (this) {
    PauseKind.ILLNESS -> R.string.pause_kind_illness
    PauseKind.INJURY -> R.string.pause_kind_injury
    PauseKind.TRAVEL -> R.string.pause_kind_travel
}

@StringRes
fun ReminderKind.titleRes(): Int = when (this) {
    ReminderKind.TRAINING_DAY -> R.string.reminder_kind_training_day_title
    ReminderKind.MISSED -> R.string.reminder_kind_missed_title
    ReminderKind.WEEK_AT_RISK -> R.string.reminder_kind_at_risk_title
    ReminderKind.PHOTO -> R.string.reminder_kind_photo_title
    ReminderKind.BACKUP -> R.string.reminder_kind_backup_title
}

@StringRes
fun ReminderKind.descRes(): Int = when (this) {
    ReminderKind.TRAINING_DAY -> R.string.reminder_kind_training_day_desc
    ReminderKind.MISSED -> R.string.reminder_kind_missed_desc
    ReminderKind.WEEK_AT_RISK -> R.string.reminder_kind_at_risk_desc
    ReminderKind.PHOTO -> R.string.reminder_kind_photo_desc
    ReminderKind.BACKUP -> R.string.reminder_kind_backup_desc
}

/** Formats a LocalDate with Persian weekday name + Jalali date, e.g. "سه‌شنبه ۲۵ آذر ۱۴۰۵". */
fun formatPersianWeekdayAndJalaliDate(date: LocalDate, context: Context): String {
    val weekday = context.getString(date.dayOfWeek.persianLabelRes())
    return "$weekday ${formatJalaliDate(date)}"
}

/** Builds an exact, real-data-grounded example notification text for each [ReminderKind] (NTF-01..05). */
fun formatReminderExample(
    kind: ReminderKind,
    weekStatus: WeekStatus?,
    nextSessionType: SessionType?,
    comparisonDays: Int,
    context: Context,
): String {
    val sessionName = context.getString((weekStatus?.pendingSession ?: nextSessionType ?: SessionType.UPPER_A).labelRes())
    val done = weekStatus?.done ?: 2
    val required = (weekStatus?.required ?: 4).coerceAtLeast(1)
    val left = (required - done).coerceAtLeast(1)
    val daysLeft = (weekStatus?.daysLeft ?: 2).coerceAtLeast(1)
    val streak = weekStatus?.streakWeeks ?: 5
    val shields = weekStatus?.shields ?: 1
    val topDebt = weekStatus?.debt?.entries?.filter { it.value > 0 }?.maxByOrNull { it.value }

    return when (kind) {
        ReminderKind.TRAINING_DAY -> context.getString(R.string.reminder_example_training_day, sessionName)
        ReminderKind.MISSED -> if (topDebt != null) {
            val debtPhrase = context.getString(
                R.string.reminder_example_debt_phrase,
                formatPersianInt(topDebt.value),
                context.getString(topDebt.key.labelRes()),
            )
            context.getString(
                R.string.reminder_example_missed_with_debt,
                formatPersianInt(done),
                formatPersianInt(required),
                sessionName,
                debtPhrase,
                formatPersianInt(daysLeft),
            )
        } else {
            context.getString(
                R.string.reminder_example_missed_no_debt,
                formatPersianInt(done),
                formatPersianInt(required),
                sessionName,
                formatPersianInt(daysLeft),
            )
        }
        ReminderKind.WEEK_AT_RISK -> context.getString(
            R.string.reminder_example_at_risk,
            formatPersianInt(daysLeft),
            formatPersianInt(left),
            formatPersianInt(streak),
            formatPersianInt(shields),
        )
        ReminderKind.PHOTO -> context.getString(
            R.string.reminder_example_photo,
            formatPersianInt(comparisonDays),
        )
        ReminderKind.BACKUP -> context.getString(R.string.reminder_example_backup)
    }
}




