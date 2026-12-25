package tech.levian.body.model

import kotlinx.serialization.Serializable

@Serializable
enum class BodyMuscle(val defaultLevel: Int) {
    FRONT_DELT(1), SIDE_DELT(1), REAR_DELT(1), UPPER_CHEST(1),
    TRICEPS(2), INNER_ARM(2), UPPER_ABS(2), KNEE_QUADS(2),
    LATS(3), UPPER_BACK(3), LOWER_BACK(3), LOWER_ABS(3), BICEPS(3), CHEST(3),
    TRAPS(4), OBLIQUES(4), FOREARMS(4), QUADS(4), HAMSTRINGS(3), GLUTES(0), CALVES(4),
}

@Serializable
data class MuscleStatus(
    val muscle: BodyMuscle, val level: Int, val daysSince: Int?,
    val weekHalfSets: Int, val targetHalfSets: Int, val ready: Boolean, val readyInDays: Int,
    val exerciseIds: List<String>, val blocked: Reason?, val parts: List<PartStatus> = emptyList(),
)

@Serializable
data class Suggestion(val exerciseId: String, val helper: Boolean, val lastLoadGrams: Int?,
    val parts: Set<MusclePart> = emptySet(), val startLoadGrams: Int? = null)

@Serializable
enum class DayWhy { FIRST_WHILE_FRESH, AFTER_PRESSES, AFTER_PULLS, SMALL_AFTER_BIG, TRUNK_LAST }

@Serializable
data class DayMuscle(
    val muscle: BodyMuscle, val level: Int, val daysSince: Int?,
    val suggestions: List<Suggestion>, val picked: List<String>, val why: DayWhy,
)

@Serializable
data class DayPick(val muscle: BodyMuscle, val exerciseIds: List<String>)

@Serializable
enum class MusclePart(val parent: BodyMuscle) {
    CHEST_MID(BodyMuscle.CHEST), CHEST_LOWER(BodyMuscle.CHEST),
    REAR_DELT_HEAD(BodyMuscle.REAR_DELT), ROTATOR_CUFF(BodyMuscle.REAR_DELT),
    TRICEPS_LONG(BodyMuscle.TRICEPS), TRICEPS_LATERAL(BodyMuscle.TRICEPS), TRICEPS_MEDIAL(BodyMuscle.TRICEPS),
    BICEPS_SHORT(BodyMuscle.INNER_ARM), BRACHIALIS(BodyMuscle.INNER_ARM),
    LATS_UPPER(BodyMuscle.LATS), LATS_LOWER(BodyMuscle.LATS),
    MID_BACK(BodyMuscle.UPPER_BACK), LOWER_TRAPS(BodyMuscle.UPPER_BACK),
    FOREARM_FLEXORS(BodyMuscle.FOREARMS), FOREARM_EXTENSORS(BodyMuscle.FOREARMS), BRACHIORADIALIS(BodyMuscle.FOREARMS),
    VASTUS_MEDIALIS(BodyMuscle.KNEE_QUADS), VASTUS_LATERALIS(BodyMuscle.KNEE_QUADS), RECTUS_FEMORIS(BodyMuscle.KNEE_QUADS),
    HAM_KNEE(BodyMuscle.HAMSTRINGS), HAM_HIP(BodyMuscle.HAMSTRINGS),
    GASTROCNEMIUS(BodyMuscle.CALVES), SOLEUS(BodyMuscle.CALVES),
    FRONT_DELT(BodyMuscle.FRONT_DELT),
    SIDE_DELT(BodyMuscle.SIDE_DELT),
    UPPER_CHEST(BodyMuscle.UPPER_CHEST),
    UPPER_ABS(BodyMuscle.UPPER_ABS),
    LOWER_BACK(BodyMuscle.LOWER_BACK),
    LOWER_ABS(BodyMuscle.LOWER_ABS),
    BICEPS(BodyMuscle.BICEPS),
    TRAPS(BodyMuscle.TRAPS),
    OBLIQUES(BodyMuscle.OBLIQUES),
    QUADS(BodyMuscle.QUADS),
    GLUTES(BodyMuscle.GLUTES),
}

@Serializable
data class PartStatus(val part: MusclePart, val halfSets14: Int, val daysSince: Int?, val blocked: Reason?)

@Serializable
enum class ExtraKind { BALANCE, SPEED, STRETCH, HOME, POSTURE }
@Serializable
enum class ExtraState { OPEN, DONE, SKIPPED }
@Serializable
data class Move(val id: String, val nameFa: String, val kind: ExtraKind, val perSide: Boolean, val muscles: Set<BodyMuscle>,
    val tags: Set<BioTag>, val equipment: Set<String> = emptySet(),
    val careful: Careful? = null, val cuesFa: List<String> = emptyList(), val youtube: YoutubeLink? = null)
@Serializable
data class Extra(val id: String, val kind: ExtraKind, val moveId: String, val sets: Int,
    val seconds: Int? = null, val reps: Int? = null, val perSide: Boolean = true, val loadGrams: Int? = null,
    val step: Int = 1, val state: ExtraState = ExtraState.OPEN, val restSeconds: Int? = null)

@Serializable
data class HomeRound(val minutes: Int, val moves: List<Extra>, val daysSince: Int?)
