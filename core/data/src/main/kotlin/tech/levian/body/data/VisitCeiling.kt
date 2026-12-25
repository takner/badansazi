package tech.levian.body.data

import tech.levian.body.engine.PainStatus
import tech.levian.body.engine.reducesVisitLoad
import tech.levian.body.model.*

// The history behind a blank prescription can itself be edited or deleted.
// A namespaced presence marker in the existing map survives min-merges and
// swaps. Old clients look up only exercise IDs. Never use its value as grams.
private fun pendingKey(id: String) = "awaiting-entry:$id"

internal fun SessionPreview.awaitingEntry(id: String) = pendingKey(id) in loadCeilings

/**
 * The current prescription is the exact one being displayed. During warm-up
 * and for upcoming lifts the implied prescription is the first working set,
 * never the ramp weight. A pending cluster load is the owner's own entry.
 */
internal fun GymStore.loweredCeilings(active: ActiveSession): Map<String, Int> {
    val at = active.position ?: return emptyMap()
    val plan = active.preview
    val inputs = inputs()
    val start = startProfile(inputs)
    val lowered = mutableMapOf<String, Int>()
    for (slot in plan.slots) {
        if (slot.order < at.slotOrder) continue
        val target = when {
            slot.order == at.slotOrder && !at.isWarmup -> active.target
            planner.canPerform(slot, inputs) -> workingTarget(plan, inputs, slot, 0, active.records, start = start)
            else -> null
        } ?: continue
        val id = slot.exercise.id
        if (target.awaitingEntry && !plan.awaitingEntry(id)) lowered[pendingKey(id)] = 0
        val grams = target.visitLimitGrams ?: continue
        val saved = lowered[id] ?: plan.loadCeilings[id]
        if (saved == null || grams < saved) lowered[id] = grams
    }
    return lowered
}

/** Preserve evidence from actual entries even after undo, deletion or a swap. */
internal fun GymStore.retainCeiling(sessionId: Long, id: String, entered: Int?,
    suggested: SetTarget? = null, replaced: SetRecord? = null) {
    val visit = dao.workout(sessionId)
    val plan = visit.plan.unpack<SessionPreview>()
    val saved = plan.loadCeilings[id]
    val records = dao.sets(sessionId).map(SetLog::record)
    val work = (records + listOfNotNull(replaced)).filter {
        it.exerciseId == id && !it.position.isWarmup && it.status == SetStatus.DONE
    }
    // Legacy visits may carry their only evidence in the working set log.
    val legacy = if (saved == null && suggested?.visitLimitGrams == null)
        work.filter { it.reasonCode.reducesVisitLoad() }.mapNotNull { it.suggestedLoadGrams }.minOrNull() else null
    val reduced = listOfNotNull(saved, suggested?.visitLimitGrams, legacy).minOrNull()
    if (reduced == null && suggested?.awaitingEntry != true && !plan.awaitingEntry(id) &&
        plan.deload == null && painStates()[id]?.status != PainStatus.RETURNING) return

    val limit = listOfNotNull(reduced, entered, work.mapNotNull { it.loadGrams }.minOrNull()).minOrNull() ?: return
    if (limit != saved)
        dao.update(visit.copy(plan = plan.copy(loadCeilings = plan.loadCeilings + (id to limit)).pack()))
}
