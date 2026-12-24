package tech.levian.body.engine

import tech.levian.body.model.*

/** Row order is the persistent slot order, including rows later removed by filters. */
internal val templates = mapOf(
    SessionType.UPPER_A to listOf("barbell_bench_press", "chest_supported_row", "seated_dumbbell_shoulder_press",
        "lat_pulldown", "cable_triceps_pushdown", "dumbbell_curl", "hanging_knee_raise"),
    SessionType.LOWER_A to listOf("barbell_back_squat", "romanian_deadlift", "leg_press", "seated_leg_curl",
        "standing_calf_raise", "pallof_press"),
    SessionType.UPPER_B to listOf("pull_up", "incline_dumbbell_press", "dip", "seated_cable_row",
        "dumbbell_lateral_raise", "face_pull", "hanging_leg_raise"),
    SessionType.LOWER_B to listOf("barbell_deadlift", "bulgarian_split_squat", "leg_extension",
        "back_extension_45", "seated_calf_raise", "captains_chair_knee_raise"),
)

internal fun normalRest(id: String): Int = when (id) {
    "barbell_deadlift", "barbell_back_squat", "hack_squat", "romanian_deadlift", "dumbbell_romanian_deadlift",
    "leg_press", "dip", "v_squat", "machine_hip_thrust", "assisted_dip" -> EngineConfig.longRestSeconds
    "incline_barbell_press", "plate_incline_chest_press", "split_smith_incline_press", "seated_barbell_shoulder_press",
    "plate_loaded_shoulder_press", "plate_loaded_chest_press", "plate_loaded_lat_pulldown", "assisted_pull_up",
    "chest_supported_t_bar_row", "ez_bar_curl",
    "barbell_bench_press", "dumbbell_bench_press", "machine_chest_press", "chest_supported_row",
    "one_arm_dumbbell_row", "seated_dumbbell_shoulder_press", "machine_shoulder_press", "lat_pulldown",
    "incline_dumbbell_press", "smith_incline_press", "pull_up", "seated_cable_row", "bulgarian_split_squat",
    "dumbbell_step_up", "goblet_squat", "barbell_curl", "straight_arm_pulldown", "pec_deck_fly", "high_to_low_cable_fly" ->
        EngineConfig.mediumRestSeconds
    else -> EngineConfig.shortRestSeconds
}

fun nextSession(history: List<SessionSummary>): SessionType {
    val last = history.filter { it.status == SessionStatus.COMPLETED }
        .maxWithOrNull(compareBy(SessionSummary::endedAt, SessionSummary::id)) ?: return SessionType.UPPER_A
    val cycle = splitCycle
    return cycle[(last.type.ordinal + 1) % cycle.size]
}

fun defaultVariant(durationMinutes: Int): SessionVariant =
    if (durationMinutes < EngineConfig.fullMinutes.first) SessionVariant.SHORT else SessionVariant.FULL
