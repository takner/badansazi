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
fun SessionPreview.estimatedMinutes(extras: List<Extra>): IntRange {
    if (slots.isEmpty()) return 0..0
    val warm = warmup
    val ramp = warm?.ramp.orEmpty()
    val rests = slots.sumOf { it.plannedSets * it.restSeconds } - slots.last().restSeconds +
        ramp.size * EngineConfig.warmupRestSeconds
    val fixed = rests + (warm?.cardioMinutes ?: 0) * 60 + extras.sumOf { block ->
        (block.seconds ?: 0) * block.sets * (if (block.perSide) 2 else 1) +
            (block.sets - 1) * (block.restSeconds ?: 0)
    }
    val reps = ramp.sumOf { it.reps } + extras.sumOf { it.sets * (it.reps ?: 0) }
    fun minutes(upper: Boolean): Int {
        fun IntRange.bound() = if (upper) last else first
        val work = slots.sumOf { it.plannedSets * (it.exercise.repMin..it.exercise.repMax).bound() }
        val seconds = fixed + (work + reps) * EngineConfig.secondsPerRep.bound() +
            (slots.size + extras.size) * EngineConfig.stationChangeSeconds.bound()
        return (seconds + 59) / 60
    }
    return minutes(false)..minutes(true)
}
