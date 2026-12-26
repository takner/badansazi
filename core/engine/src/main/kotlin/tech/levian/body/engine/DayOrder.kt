package tech.levian.body.engine

import tech.levian.body.model.*
import tech.levian.body.model.BodyMuscle.*

enum class DayFocus { PUSH, PULL, SHOULDERS_ARMS, KNEE_AND_BACK, FULL_UPPER, CUSTOM }
internal val circle = listOf(DayFocus.PUSH, DayFocus.PULL, DayFocus.SHOULDERS_ARMS)
internal val legOrder = listOf(QUADS, KNEE_QUADS, HAMSTRINGS, CALVES, GLUTES)
internal val postureLifts = setOf("face_pull", "incline_bench_y_raise", "cable_external_rotation")
internal val placesByFocus = mapOf(
    DayFocus.PUSH to listOf(UPPER_CHEST, UPPER_CHEST, CHEST, FRONT_DELT, SIDE_DELT, TRICEPS, TRICEPS, UPPER_ABS),
    DayFocus.PULL to listOf(LATS, UPPER_BACK, REAR_DELT, REAR_DELT, INNER_ARM, BICEPS, TRAPS, LOWER_ABS),
    DayFocus.SHOULDERS_ARMS to listOf(UPPER_CHEST, CHEST, FRONT_DELT, SIDE_DELT, REAR_DELT, TRICEPS, INNER_ARM, UPPER_ABS),
    DayFocus.KNEE_AND_BACK to listOf(QUADS, KNEE_QUADS, HAMSTRINGS, KNEE_QUADS, CALVES, LATS, UPPER_BACK, LOWER_BACK),
    DayFocus.FULL_UPPER to listOf(UPPER_CHEST, LATS, UPPER_BACK, FRONT_DELT, SIDE_DELT, REAR_DELT, TRICEPS, INNER_ARM),
)
internal val bigLifts = setOf(UPPER_CHEST, FRONT_DELT, LATS, UPPER_BACK)
internal val smallTurn = listOf(MusclePart.TRAPS, MusclePart.FOREARM_FLEXORS, MusclePart.FOREARM_EXTENSORS)

// Reconstruct the split from actual work. A knee day or a whole-upper visit
// does not advance the three-way rotation.
internal fun trainedFocus(muscles: List<BodyMuscle>): DayFocus {
    val distinct = muscles.toSet()
    return when {
        muscles.count { it in legs } >= EngineConfig.kneeExercises -> DayFocus.KNEE_AND_BACK
        LATS in distinct && UPPER_CHEST in distinct -> DayFocus.FULL_UPPER
        LATS in distinct || UPPER_BACK in distinct || BICEPS in distinct || LOWER_ABS in distinct || TRAPS in distinct || FOREARMS in distinct -> DayFocus.PULL
        REAR_DELT in distinct || INNER_ARM in distinct -> DayFocus.SHOULDERS_ARMS
        else -> DayFocus.PUSH
    }
}

internal fun BodyMuscle.phase() = when (this) {
    QUADS, KNEE_QUADS, HAMSTRINGS, GLUTES -> 0
    UPPER_CHEST, CHEST, LATS, UPPER_BACK -> 1
    FRONT_DELT -> 2
    SIDE_DELT, REAR_DELT, TRAPS -> 3
    TRICEPS, INNER_ARM, BICEPS -> 4
    CALVES, FOREARMS -> 5
    UPPER_ABS, LOWER_ABS, OBLIQUES -> 6
    LOWER_BACK -> 7
}

internal fun BodyMuscle.why() = when (this) {
    TRICEPS -> DayWhy.AFTER_PRESSES
    BICEPS, INNER_ARM, FOREARMS -> DayWhy.AFTER_PULLS
    UPPER_ABS, LOWER_ABS, OBLIQUES, LOWER_BACK -> DayWhy.TRUNK_LAST
    UPPER_CHEST, CHEST, LATS, UPPER_BACK, QUADS, FRONT_DELT -> DayWhy.FIRST_WHILE_FRESH
    else -> DayWhy.SMALL_AFTER_BIG
}

/** Include the rests between stations, but no rest after the last work set.
 * Posture drills run inside those rests. The cardio options are alternatives. */
fun SessionPreview.estimatedMinutes(extras: List<Extra>, records: List<SetRecord> = emptyList()): IntRange {
    if (slots.isEmpty()) return 0..0
    val ratings = records.filter { it.status == SetStatus.DONE && !it.position.isWarmup }
        .associate { (it.position.slotOrder to it.position.setIndex) to it.rating }
    val rests = slots.sumOf { slot ->
        val count = slot.plannedSets - if (slot == slots.last()) 1 else 0
        (0 until count).sumOf { index ->
            val rating = ratings[slot.order to index]
            if (rating == null || slot.clusterPattern != null) slot.restSeconds else EngineConfig.workRestSeconds(rating)
        }
    }
    val workSets = slots.sumOf { it.plannedSets }
    fun minutes(upper: Boolean): Int {
        fun IntRange.bound() = if (upper) last else first
        fun Extra.duration() = sets * ((seconds ?: 0) * (if (perSide) 2 else 1) +
            (reps ?: 0) * EngineConfig.secondsPerRep.bound()) +
            (if (kind == ExtraKind.SPEED && seconds != null) sets else sets - 1) * (restSeconds ?: 0)
        // The measured time to first work includes changing, cardio, ramp and balance.
        // Speed and finishing stretches are additional. Never count a ramp twice.
        val warm = warmup
        val ramp = warm?.ramp.orEmpty().sumOf { EngineConfig.warmupRestSeconds + it.reps * EngineConfig.secondsPerRep.bound() }
        val balance = extras.filter { it.kind == ExtraKind.BALANCE }.sumOf { it.duration() }
        val prep = if (warm == null) balance else maxOf(EngineConfig.preparationMinutes * 60,
            warm.cardioMinutes * 60 + ramp + balance)
        val seconds = prep + workSets * EngineConfig.setSeconds.bound() + rests +
            extras.filter { it.kind != ExtraKind.BALANCE }.sumOf { it.duration() }
        return (seconds + 59) / 60
    }
    return minutes(false)..minutes(true)
}

/** Preserve the exercise order and two working sets per lift. Longer custom
 * visits keep their chosen volume and show the full duration. */
fun SessionPreview.fitVisit(extras: List<Extra>, statuses: List<MuscleStatus>): SessionPreview {
    var plan = this
    if (variant == SessionVariant.FULL && slots.size <= EngineConfig.visitLifts) {
        // Reserve two sets everywhere. Spend the remaining time on the largest
        // weekly shortfalls, counting today's direct and helper work as we go.
        val counts = statuses.associate { it.muscle to it.weekHalfSets }.toMutableMap()
        plan = copy(slots = slots.map { slot ->
            val sets = minOf(slot.plannedSets, EngineConfig.recoverySets)
            slot.exercise.credit(counts, sets)
            slot.copy(plannedSets = sets)
        })
        val remaining = slots.filter { it.plannedSets > EngineConfig.recoverySets }.toMutableList()
        while (remaining.isNotEmpty()) {
            fun status(slot: PlannedSlot) = statuses[requireNotNull(slot.exercise.muscle).ordinal]
            fun missing(slot: PlannedSlot) = status(slot).let { it.targetHalfSets - counts.getValue(it.muscle) }
            val next = remaining.minWith(compareBy<PlannedSlot> { missing(it) <= 0 }
                .thenBy { status(it).level }.thenByDescending { missing(it) })
            val longer = plan.copy(slots = plan.slots.map { if (it.order == next.order) next else it })
            val range = longer.estimatedMinutes(extras)
            if (range.last > EngineConfig.maxVisitMinutes || range.first + range.last > 2 * EngineConfig.visitMinutes) break
            plan = longer
            next.exercise.credit(counts, next.plannedSets - EngineConfig.recoverySets)
            remaining.remove(next)
        }
    }
    return plan.copy(durationMinutes = plan.estimatedMinutes(extras),
        warmup = plan.warmup?.copy(slot = plan.slots.first()))
}
