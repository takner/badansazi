package tech.levian.body.data

import tech.levian.body.engine.PainStatus
import tech.levian.body.engine.PlanInputs
import tech.levian.body.engine.reducesVisitLoad
import tech.levian.body.model.*

/** Freeze the first reduced suggestions in the same plan write as start or swap. */
internal fun GymStore.initialCeilings(plan: SessionPreview, inputs: PlanInputs, swap: SetPosition? = null): SessionPreview {
    if (!flexibleVisits) return plan
    val records = swap?.let { dao.sets(it.sessionId).map(SetLog::record) }.orEmpty()
    val index = if (swap == null || swap.isWarmup) 0 else swap.setIndex
    val start = startProfile(inputs)
    val ceilings = plan.loadCeilings.toMutableMap()
    for (slot in plan.slots) {
        if (swap != null && slot.order != swap.slotOrder || index >= slot.plannedSets) continue
        val target = workingTarget(plan, inputs, slot, index, records, start = start) ?: continue
        val grams = target.loadGrams ?: continue
        val id = slot.exercise.id
        if (target.reason.code.reducesVisitLoad() || id in ceilings)
            ceilings[id] = minOf(ceilings[id] ?: grams, grams)
    }
    return plan.copy(loadCeilings = ceilings)
}

/** Called inside the web set transaction, including corrections to a swapped-out lift.
 * The first reduced prescription and each easier actual entry survive undo and deletion.
 * Capture the next prescription too: a hard assisted set can already have lowered it. */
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

    val cursor = dao.cursor() ?: return
    val at = cursor.position?.unpack<SetPosition>()
    val sameLift = at != null && !at.isWarmup && plan.slots.any { it.order == at.slotOrder && it.exercise.id == id }
    val next = if (sameLift) target(cursor, plan, records)?.loadGrams else null
    val limit = listOfNotNull(saved, entered, suggested?.loadGrams, next,
        work.mapNotNull { it.loadGrams }.minOrNull(), work.mapNotNull { it.suggestedLoadGrams }.minOrNull()
    ).minOrNull() ?: return
    if (limit != saved)
        dao.update(visit.copy(plan = plan.copy(loadCeilings = plan.loadCeilings + (id to limit)).pack()))
}
