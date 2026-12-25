package tech.levian.body.data

import tech.levian.body.engine.PainStatus
import tech.levian.body.engine.reducesVisitLoad
import tech.levian.body.model.*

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
        val grams = target.loadGrams ?: continue
        if (target.reason.code == ReasonCode.CLUSTER_IN_PROGRESS) continue
        val id = slot.exercise.id
        val saved = lowered[id] ?: plan.loadCeilings[id]
        if (saved == null && !target.reason.code.reducesVisitLoad()) continue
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
    if (saved == null && plan.deload == null && !suggested?.reason?.code.reducesVisitLoad() &&
        work.none { it.reasonCode.reducesVisitLoad() } && painStates()[id]?.status != PainStatus.RETURNING) return

    val limit = listOfNotNull(saved, entered, suggested?.loadGrams,
        work.mapNotNull { it.loadGrams }.minOrNull(), work.mapNotNull { it.suggestedLoadGrams }.minOrNull()
    ).minOrNull() ?: return
    if (limit != saved)
        dao.update(visit.copy(plan = plan.copy(loadCeilings = plan.loadCeilings + (id to limit)).pack()))
}
