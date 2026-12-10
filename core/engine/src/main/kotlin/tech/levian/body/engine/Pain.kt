package tech.levian.body.engine

import java.time.Duration
import java.time.Instant

enum class PainStatus { ACTIVE, NEEDS_CHECK, SUSPENDED, RETURNING }

/** Persist per exercise, independently of the apparatus. Time alone cannot lift a suspension. */
data class PainState(val status: PainStatus = PainStatus.ACTIVE, val lastEvent: Instant? = null) {
    fun report(at: Instant): PainState {
        // The phone clock can move backwards between two actual reports.
        val effective = maxOf(lastEvent ?: at, at)
        val repeated = lastEvent != null && Duration.between(lastEvent, effective) <= EngineConfig.painRepeatWindow
        return PainState(if (repeated || status == PainStatus.SUSPENDED) PainStatus.SUSPENDED else PainStatus.NEEDS_CHECK, effective)
    }

    fun answerStillInPain(yes: Boolean): PainState =
        if (status == PainStatus.NEEDS_CHECK && !yes) copy(status = PainStatus.RETURNING) else this

    fun reactivateManually(): PainState = if (status == PainStatus.SUSPENDED) copy(status = PainStatus.RETURNING) else this

    /** Called after logging the return execution, keeping its event date for the repeat window. */
    fun finishReturn(): PainState = if (status == PainStatus.RETURNING) copy(status = PainStatus.ACTIVE) else this
}
