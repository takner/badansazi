package tech.levian.body.model

import kotlinx.serialization.Serializable

@Serializable
enum class BodyMuscle(val defaultLevel: Int) {
    FRONT_DELT(1), SIDE_DELT(1), REAR_DELT(1), UPPER_CHEST(1),
    TRICEPS(2), INNER_ARM(2), UPPER_ABS(2), KNEE_QUADS(2),
    LATS(3), UPPER_BACK(3), LOWER_BACK(3), LOWER_ABS(3), BICEPS(3), CHEST(3),
    TRAPS(4), OBLIQUES(4), FOREARMS(4), QUADS(4), HAMSTRINGS(4), GLUTES(4), CALVES(4),
}

@Serializable
data class MuscleStatus(
    val muscle: BodyMuscle, val level: Int, val daysSince: Int?,
    val weekHalfSets: Int, val targetHalfSets: Int, val ready: Boolean, val readyInDays: Int,
    val exerciseIds: List<String>, val blocked: Reason?,
)

@Serializable
data class Suggestion(val exerciseId: String, val helper: Boolean, val lastLoadGrams: Int?)

@Serializable
data class DayMuscle(
    val muscle: BodyMuscle, val level: Int, val daysSince: Int?,
    val suggestions: List<Suggestion>, val picked: List<String>,
)

@Serializable
data class DayPick(val muscle: BodyMuscle, val exerciseIds: List<String>)
