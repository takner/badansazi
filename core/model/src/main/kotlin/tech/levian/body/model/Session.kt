@file:kotlinx.serialization.UseSerializers(InstantText::class, DateText::class, TimeText::class, RangeText::class)

package tech.levian.body.model

import kotlinx.serialization.Serializable

import java.time.Instant

/** Copy this entire token from active state. All indices are zero-based. Revision
 * distinguishes a replacement from the previous exercise at the same slot and set. */
@Serializable
data class SetPosition(
    val sessionId: Long, val slotOrder: Int, val isWarmup: Boolean, val setIndex: Int,
    val clusterPart: Int?, val revision: Int = 0,
)

@Serializable
sealed interface TimerState {
    @Serializable
    data object Idle : TimerState
    @Serializable
    data class Running(val kind: TimerKind, val endsAt: Instant, val startedAt: Instant) : TimerState {
        val totalSeconds get() = java.time.Duration.between(startedAt, endsAt).seconds.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
    }
    @Serializable
    data class Finished(val kind: TimerKind) : TimerState
}

@Serializable
data class PainEvent(
    val position: SetPosition, val exerciseId: String, val area: BodyArea,
    val noteFa: String?, val createdAt: Instant,
    // A late correction can outlive its set. The pain row already stores its identity.
    @kotlinx.serialization.Transient val correctedSetId: Long? = null,
)

/** A completed cluster has one id, one rating and actual reps for each part.
 * Skipped records have empty reps and no rating. Warm-ups never have a rating. */
@Serializable
data class SetRecord(
    val id: Long, val position: SetPosition, val exerciseId: String, val equipmentId: String,
    val loadType: LoadType, val loadGrams: Int?, val reps: List<Int>, val rating: SetRating?,
    val estimatedRir: Int?, val status: SetStatus, val loggedAt: Instant,
    // Already persisted in SetLog. Only the engine needs these on a live read.
    @kotlinx.serialization.Transient val suggestedLoadGrams: Int? = null,
    @kotlinx.serialization.Transient val reasonCode: ReasonCode? = null,
)

fun SetRecord.isWorkingSetOf(slot: PlannedSlot): Boolean =
    status == SetStatus.DONE && !position.isWarmup && exerciseId == slot.exercise.id &&
        equipmentId == slot.equipmentId && loadType == slot.exercise.loadType

@Serializable
data class ActiveSession(
    val id: Long, val startedAt: Instant, val preview: SessionPreview,
    /** Null when the plan is exhausted. The summary can still be edited before finish. */
    val position: SetPosition?, val target: SetTarget?,
    val records: List<SetRecord>, val painEvents: List<PainEvent>,
    /** Populated between cluster parts. These reps do not count as completed work yet. */
    val pendingClusterReps: List<Int>, val undoPosition: SetPosition?,
    /** Pain stops logging here until swap or skipSlot resolves this position. */
    val awaitingPainDecision: Boolean,
    val resumeConfirmationRequired: Boolean = false,
    /** From the same committed cursor as position and undoPosition. */
    val timer: TimerState = TimerState.Idle,
) {
    val doneWorkSets get() = records.count { !it.position.isWarmup && it.status == SetStatus.DONE }
    val plannedWorkSets get() = preview.slots.sumOf { it.plannedSets }
    val hasUnfinishedWork get() = doneWorkSets < plannedWorkSets
    val currentSlot get() = preview.slots.firstOrNull { it.order == position?.slotOrder }
}

/** Unfinished cluster parts remain visible in the summary and never add a working set. */
@Serializable
data class PartialCluster(val position: SetPosition, val exerciseId: String, val loadGrams: Int, val reps: List<Int>)

@Serializable
data class SessionSummary(
    val id: Long, val type: SessionType, val variant: SessionVariant, val status: SessionStatus,
    val startedAt: Instant, val endedAt: Instant, val plannedWorkSets: Int,
    val records: List<SetRecord>, val painEvents: List<PainEvent>,
    val unfinishedCluster: PartialCluster? = null,
    val plannedSlots: List<PlannedSlot> = emptyList(), val deload: DeloadCause? = null,
    val dropAnswers: List<DropAnswer> = emptyList(),
) {
    val doneWorkSets get() = records.count { !it.position.isWarmup && it.status == SetStatus.DONE }
    val workReps get() = records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }.sumOf { it.reps.sum() }
    val skippedPainSets get() = records.count { !it.position.isWarmup && it.status == SetStatus.SKIPPED_PAIN }
}

@Serializable
sealed interface StartResult {
    @Serializable
    data class Started(val sessionId: Long) : StartResult
    @Serializable
    data class AlreadyActive(val sessionId: Long) : StartResult
    @Serializable
    data class GateClosed(val gate: TrainingGate) : StartResult
    @Serializable
    data class OnboardingIncomplete(val step: OnboardingStep) : StartResult
    @Serializable
    data object ConfirmSameDay : StartResult
    @Serializable
    data object NoAllowedExercises : StartResult
    @Serializable
    data class InvalidSwap(val slotOrder: Int) : StartResult
    @Serializable
    data object SaveFailed : StartResult
}
enum class LogFailure {
    SAVE_FAILED, WRONG_ACTION, INVALID_LOAD, INVALID_REPS, REST_RUNNING,
    UNDO_EXPIRED, UNKNOWN_SET, SUBSTITUTE_UNAVAILABLE, PAIN_DECISION_REQUIRED, EXERCISE_UNAVAILABLE
}
@Serializable
sealed interface LogResult {
    @Serializable
    data class Saved(val position: SetPosition) : LogResult
    @Serializable
    data class AlreadyLogged(val position: SetPosition) : LogResult
    /** Null when the session has ended or all positions have been consumed. */
    @Serializable
    data class StalePosition(val current: SetPosition?) : LogResult
    @Serializable
    data class Failed(val cause: LogFailure) : LogResult
}
