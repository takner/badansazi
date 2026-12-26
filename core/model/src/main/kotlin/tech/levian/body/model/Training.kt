@file:kotlinx.serialization.UseSerializers(InstantText::class, DateText::class, TimeText::class, RangeText::class)

package tech.levian.body.model

import kotlinx.serialization.Serializable

val splitCycle = listOf(SessionType.UPPER_A, SessionType.LOWER_A, SessionType.UPPER_B, SessionType.LOWER_B)
@Serializable
enum class SessionVariant { FULL, SHORT }
enum class SessionStatus { ACTIVE, COMPLETED, INCOMPLETE }
enum class SetStatus { DONE, SKIPPED, SKIPPED_PAIN }
enum class LoadType { PER_HAND, TOTAL, PLATES_ADDED, MACHINE_STACK, BODYWEIGHT }
@Serializable
enum class SetRating { EASY, OK, HARD }            // estimated RIR lives in EngineConfig
enum class TimerKind { REST, CLUSTER_INTRA, CLUSTER_INTER }
@Serializable
enum class Muscle { CHEST, BACK, SHOULDERS, BICEPS, TRICEPS, QUADS, HAMSTRINGS, GLUTES, CALVES, CORE }
enum class BodyPosition { STANDING, SEATED, LYING_ON_BENCH, LYING_ON_MACHINE, HANGING, SUPPORTED }
@Serializable
enum class BodyArea { NECK, SHOULDER, ELBOW, WRIST, CHEST, UPPER_BACK, LOWER_BACK, HIP, KNEE, ANKLE, OTHER }
@Serializable
enum class BioTag { AXIAL, OVERHEAD, DEEP_KNEE, HIP_HINGE, GRIP, SHOULDER_EXTENSION, HIGH_BRACING, SPINAL_FLEXION, FLOOR_CONTACT }
enum class HealthAnswer { YES, NO, UNKNOWN }      // UNKNOWN is stored and shown as such
@Serializable
data class Reason(val code: ReasonCode, val args: List<ReasonArg> = emptyList())

@Serializable
enum class Careful { LOADED_BACK, BAR_OVER_BODY, KNEE_LOAD, SHOULDER_STRETCH, SLIP_OR_SWING }

@Serializable
data class Exercise(
    val id: String, val nameFa: String, val nameEn: String,
    val primaryMuscle: Muscle, val bodyPosition: BodyPosition,
    val loadType: LoadType, val equipmentType: String,
    val repMin: Int, val repMax: Int, val clusterEligible: Boolean, val autoLoad: Boolean,
    val implementCount: Int,                        // dumbbells held: 1 or 2
    val tags: Set<BioTag>, val substitutes: List<String>, val cuesFa: List<String>,
    val youtube: YoutubeLink,                       // Verified(videoId) or Search(url)
    val requiredEquipmentTypes: Set<String> = setOf(equipmentType),
    val muscle: BodyMuscle? = null, // Pre-v7 embedded prescriptions are resolved by ID.
    val helpers: Set<BodyMuscle> = emptySet(),
    val dayOnly: Boolean = false,
    val parts: Set<MusclePart> = emptySet(), val speed: Boolean = false, val compound: Boolean = false,
    val careful: Careful? = null,
)

@Serializable
data class SetTarget(
    val loadGrams: Int?,                            // null = calibration, the owner enters it
    val reps: Int, val clusterPattern: List<Int>?,  // [2,2,2], or null for a normal set
    val reason: Reason,
    val dropQuestion: DropQuestion? = null,
) {
    // Calculation metadata only. Keep it out of the shared target's value
    // and wire representation. SessionPreview persists the limit by lift.
    @kotlinx.serialization.Transient
    var visitLimitGrams: Int? = null
        private set

    @kotlinx.serialization.Transient
    var awaitingEntry: Boolean = false
        private set

    fun withVisitLimit(limit: Int?, shown: Int? = loadGrams, awaitingEntry: Boolean = false): SetTarget =
        copy(loadGrams = shown).also {
            it.visitLimitGrams = limit
            it.awaitingEntry = awaitingEntry
        }
}

@Serializable
data class SessionPreview(
    val type: SessionType, val variant: SessionVariant,
    val slots: List<PlannedSlot>, val removed: List<RemovedSlot>, // each with a Reason
    val healthNotices: List<HealthNotice>,
    val durationMinutes: IntRange,
    val missedTrainingDate: java.time.LocalDate? = null,
    val warmup: WarmupPlan? = null,
    val painFollowUps: List<PainFollowUp> = emptyList(),
    val dropAnswers: List<DropAnswer> = emptyList(),
    val deloadOffer: DeloadOffer? = null,
    val deload: DeloadCause? = null,
    val missedWeek: MissedWeek? = null,
    /** Full prescription at start, before shortening or swapping; older workouts have no snapshot. */
    val fullSetsByMuscle: Map<Muscle, Int>? = null,
    // Web actions without their own log (e.g. a swap).
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val lastEntryAt: String? = null,
    // Web only. Key by lift, not slot, so swaps and corrections cannot reset a return.
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val loadCeilings: Map<String, Int> = emptyMap(),
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val visitExpired: Boolean = false,
)

/** daysUntilFriday counts both today and Friday, as does WeekStatus.daysLeft. */
@Serializable
data class MissedWeek(
    val remainingSets: Map<Muscle, Int>, val daysUntilFriday: Int, val sessionsLeft: Int,
    val daysSinceSession: Long?,
)

enum class PainFollowUpKind { ASK_IF_STILL_IN_PAIN, DISCUSS_REPEATED_PAIN_WITH_CLINICIAN }
@Serializable
data class PainFollowUp(val slotOrder: Int, val exerciseId: String, val kind: PainFollowUpKind)


/** The first surviving work slot owns the ramp sets. Cardio choices and standing movement are skippable. */
@Serializable
data class WarmupPlan(
    val slot: PlannedSlot, val activities: List<WarmupActivity>, val cardioMinutes: Int, val ramp: List<SetTarget>,
)

@Serializable
enum class HealthTag {
    LOWER_BACK, NECK, SHOULDER, KNEE, WRIST_ELBOW, HIGH_BP, HERNIA,
    PREGNANCY, KIDNEY, DIABETES, GLUCOSE_LOWERING_MED, EATING_DISORDER
}
enum class RedFlag {
    EXERTIONAL_CHEST_PAIN, EXERTIONAL_FAINTING_OR_SEVERE_DIZZINESS,
    BREATHLESSNESS_WITH_LIGHT_ACTIVITY, HEART_DISEASE_WITHOUT_CLEARANCE,
    ADVISED_AGAINST_EXERCISE, RECENT_SURGERY_WITHOUT_CLEARANCE
}

/** LARGE_STEP carries Reps. ABSENCE_RETURN and BODYWEIGHT_MINIMUM carry Days and Percent or Steps.
 * DELOAD carries Cycle. At the minimum bodyweight load a reduction can also carry FewerRepsAllowed. */
enum class ReasonCode {
    PLANNED, SHORT_SESSION, SUBSTITUTED, FIRST_LOG, LAST_COMPARABLE_SET,
    WARMUP, LIGHT_WARMUP, MISSING_EQUIPMENT, MOVEMENT_LIMIT, FLOOR_CONTACT,
    PAIN_SUSPENSION, BODYWEIGHT_DISABLED, NO_ALLOWED_SUBSTITUTE, PAIN_RETURN, PAIN_RETURN_AT_MINIMUM,
    PREVIOUS_SET_THIS_SESSION,
    PROGRESS_STEP, BUILD_REPS, LARGE_STEP, HOLD_LOAD, ASSESSMENT_HOLD, ABSENCE_RETURN, BODYWEIGHT_MINIMUM,
    REPEATED_MISS, KEEP_CHOSEN, LIGHTER_CHOSEN, DELOAD, RESUME_LOAD, CLUSTER_IN_PROGRESS, FROM_CLUSTER,
    START_ESTIMATE, START_TOO_HEAVY
}

@Serializable
sealed interface ReasonArg {
    @Serializable
    data class Caution(val careful: Careful) : ReasonArg
    @Serializable
    data class ExerciseId(val id: String) : ReasonArg
    @Serializable
    data class EquipmentType(val id: String) : ReasonArg
    @Serializable
    data class Limit(val tag: BioTag) : ReasonArg
    @Serializable
    data class Reps(val count: Int) : ReasonArg
    @Serializable
    data class Days(val count: Long) : ReasonArg
    @Serializable
    data class Percent(val value: Int) : ReasonArg
    @Serializable
    data class Steps(val count: Int) : ReasonArg
    @Serializable
    data class Cycle(val cause: DeloadCause) : ReasonArg
    @Serializable
    data object FewerRepsAllowed : ReasonArg
}

enum class HealthNotice { UNREVIEWED_RULES, DISCUSS_FASTING_WITH_CLINICIAN }
@Serializable
sealed interface YoutubeLink {
    @Serializable
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    data class Verified(val videoId: String,
        @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
        val seconds: Int? = null) : YoutubeLink
    @Serializable
    data class Search(val url: String) : YoutubeLink
}
@Serializable
sealed interface ExerciseMedia {
    @Serializable
    data class Animated(val path: String, val sourceNote: String, val releaseReady: Boolean, val posterPath: String) : ExerciseMedia
    @Serializable
    data object Placeholder : ExerciseMedia
}

/** order is zero-based and stable even when earlier slots are removed. */
@Serializable
data class PlannedSlot(
    val order: Int, val exercise: Exercise, val equipmentId: String,
    val plannedSets: Int, val clusterPattern: List<Int>?, val restSeconds: Int,
    val intraClusterSeconds: Int?, val reason: Reason,
    val targetMuscle: BodyMuscle? = null,
    // Web only. The day and position outlive a swap, unlike the exercise ID.
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val programKey: Int? = null,
)
@Serializable
data class RemovedSlot(val order: Int, val exerciseId: String, val reason: Reason)

@Serializable
data class Equipment(
    val id: String, val type: String, val nameFa: String, val available: Boolean,
    val stepGrams: Int, val minGrams: Int, val maxGrams: Int,
    val barWeightGrams: Int? = null, val extraLoadsGrams: List<Int> = emptyList(),
)
