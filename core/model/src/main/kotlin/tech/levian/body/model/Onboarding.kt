@file:kotlinx.serialization.UseSerializers(InstantText::class, DateText::class, TimeText::class, RangeText::class)

package tech.levian.body.model

import kotlinx.serialization.Serializable

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

enum class DumbbellEntryMode { PER_HAND, BOTH_HANDS }
enum class GoalType { MAINTAIN_WEIGHT, CHANGE_WEIGHT, PERFORMANCE, MUSCLE_FOCUS }
enum class Experience { BEGINNER, INTERMEDIATE, ADVANCED }
enum class OnboardingStep { DISCLAIMER, PROFILE, HEALTH, EQUIPMENT, TRAINING_STYLE, SCHEDULE, COMPLETE }

@Serializable
sealed interface OnboardingAnswer {
    @Serializable
    data class Disclaimer(val acceptedAt: Instant) : OnboardingAnswer
    @Serializable
    data class Profile(
        val goal: GoalType, val ageYears: Int, val experience: Experience, val durationMinutes: Int,
        val bodyWeightGrams: Int? = null, val focus: Muscle? = null,
    ) : OnboardingAnswer
    @Serializable
    data class Health(val answers: HealthAnswers) : OnboardingAnswer
    @Serializable
    data class Gym(val items: List<Equipment>, val dumbbellMode: DumbbellEntryMode) : OnboardingAnswer
    @Serializable
    data class TrainingStyle(val bodyweight: Boolean, val clusters: Boolean) : OnboardingAnswer
    @Serializable
    data class Schedule(val days: Set<DayOfWeek>, val time: LocalTime, val canReschedule: Boolean,
        val effectiveFrom: LocalDate? = null) : OnboardingAnswer
}

data class OnboardingState(
    val disclaimer: OnboardingAnswer.Disclaimer? = null, val profile: OnboardingAnswer.Profile? = null,
    val health: OnboardingAnswer.Health? = null, val gym: OnboardingAnswer.Gym? = null,
    val style: OnboardingAnswer.TrainingStyle? = null, val schedule: OnboardingAnswer.Schedule? = null,
) {
    val currentStep: OnboardingStep get() = when {
        disclaimer == null -> OnboardingStep.DISCLAIMER
        profile == null -> OnboardingStep.PROFILE
        health?.answers?.complete != true -> OnboardingStep.HEALTH
        gym == null -> OnboardingStep.EQUIPMENT
        style == null -> OnboardingStep.TRAINING_STYLE
        schedule == null -> OnboardingStep.SCHEDULE
        else -> OnboardingStep.COMPLETE
    }
}

/** Missing keys mean unanswered. UNKNOWN is an explicit saved answer. */
@Serializable
data class HealthAnswers(
    val conditions: Map<HealthTag, HealthAnswer> = emptyMap(),
    val redFlags: Map<RedFlag, HealthAnswer> = emptyMap(),
    val relatedSurgery: HealthAnswer? = null, val currentPain: HealthAnswer? = null,
) {
    val complete: Boolean get() = conditions.keys.containsAll(HealthTag.entries) &&
        redFlags.keys.containsAll(RedFlag.entries) && relatedSurgery != null && currentPain != null
}

@Serializable
data class MovementLimits(val tags: Set<BioTag>, val fromSpecialist: Boolean, val noteFa: String?)
@Serializable
data class HealthScreening(
    val answers: HealthAnswers, val limits: List<MovementLimits> = emptyList(),
    val clearanceDate: LocalDate? = null, val rulesReviewed: Boolean = false,
    /** New answers need a fresh assessment. Existing movement limits remain in force. */
    val specialistAssessmentCurrent: Boolean = false,
)
@Serializable
sealed interface TrainingGate {
    @Serializable
    data object Open : TrainingGate
    @Serializable
    data object NeedsScreening : TrainingGate
    /** Pregnancy also requires clearance. It remains a HealthTag in the questionnaire. */
    @Serializable
    data class Blocked(val redFlags: Set<RedFlag>, val pregnancy: Boolean = false) : TrainingGate
    @Serializable
    data class NeedsSpecialistLimits(
        val tags: Set<HealthTag>, val currentPain: Boolean = false, val relatedSurgery: Boolean = false,
    ) : TrainingGate
}
