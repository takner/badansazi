package tech.levian.body.engine

import tech.levian.body.model.*
import tech.levian.body.model.BodyMuscle.*

enum class DayFocus { PUSH, PULL, SHOULDERS_ARMS, KNEE_AND_BACK, FULL_UPPER, CUSTOM }
internal val circle = listOf(DayFocus.PUSH, DayFocus.PULL, DayFocus.SHOULDERS_ARMS)
internal val legsAndBack = listOf(QUADS, KNEE_QUADS, HAMSTRINGS, CALVES, GLUTES, LATS, UPPER_BACK, LOWER_BACK)
internal val postureLifts = setOf("face_pull", "incline_bench_y_raise", "cable_external_rotation")
internal val placesByFocus = mapOf(
    DayFocus.PUSH to listOf(UPPER_CHEST, CHEST, FRONT_DELT, SIDE_DELT, TRICEPS, TRICEPS, UPPER_ABS),
    DayFocus.PULL to listOf(LATS, UPPER_BACK, REAR_DELT, REAR_DELT, INNER_ARM, BICEPS, LOWER_ABS),
    DayFocus.SHOULDERS_ARMS to listOf(UPPER_CHEST, FRONT_DELT, SIDE_DELT, REAR_DELT, TRICEPS, INNER_ARM, UPPER_ABS),
    DayFocus.KNEE_AND_BACK to listOf(QUADS, KNEE_QUADS, HAMSTRINGS, KNEE_QUADS, LATS, UPPER_BACK, LOWER_BACK),
    DayFocus.FULL_UPPER to listOf(UPPER_CHEST, LATS, FRONT_DELT, SIDE_DELT, REAR_DELT, TRICEPS, INNER_ARM),
)
internal val spares = mapOf(
    DayFocus.PUSH to listOf(UPPER_CHEST, SIDE_DELT, OBLIQUES),
    DayFocus.PULL to listOf(LATS, TRAPS, FOREARMS),
    DayFocus.SHOULDERS_ARMS to listOf(SIDE_DELT, INNER_ARM, FOREARMS, OBLIQUES),
    DayFocus.KNEE_AND_BACK to listOf(CALVES),
    DayFocus.FULL_UPPER to listOf(UPPER_BACK, CHEST, BICEPS, UPPER_ABS, LOWER_ABS),
)

// Reconstruct the split from actual work. A knee day or a whole-upper visit
// does not advance the three-way rotation.
internal fun trainedFocus(muscles: List<BodyMuscle>): DayFocus {
    val distinct = muscles.toSet()
    return when {
        muscles.count { it in legs } >= EngineConfig.kneeExercises -> DayFocus.KNEE_AND_BACK
        LATS in distinct && UPPER_CHEST in distinct -> DayFocus.FULL_UPPER
        CHEST in distinct || muscles.count { it == TRICEPS } > 1 -> DayFocus.PUSH
        LATS in distinct || UPPER_BACK in distinct || BICEPS in distinct || LOWER_ABS in distinct -> DayFocus.PULL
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
