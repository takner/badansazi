package tech.levian.body.engine

import tech.levian.body.model.*

/** Slots here have already passed the planner's filters. Allocate only within that cycle. */
internal fun focusedCycle(cycle: List<SessionPreview>, focus: Set<Muscle>, pain: Map<String, PainState>): List<SessionPreview> {
    require(focus.size <= EngineConfig.maxPriorityMuscles)
    val sessions = cycle.map { it.slots.toMutableList() }
    fun change(session: MutableList<PlannedSlot>, index: Int, delta: Int) {
        val slot = session[index]
        session[index] = slot.copy(plannedSets = slot.plannedSets + delta)
    }
    for (muscle in Muscle.entries) {
        val locations = sessions.flatMapIndexed { day, slots ->
            slots.indices.filter { slots[it].exercise.primaryMuscle == muscle }.map { day to it }
        }
        var total = locations.sumOf { (day, index) -> sessions[day][index].plannedSets }
        // Several filtered template rows can be replaced by exercises of the same muscle.
        for ((day, index) in locations.asReversed()) {
            if (total <= EngineConfig.maxWeeklyMuscleSets) break
            val slot = sessions[day][index]
            if (slot.clusterPattern != null) continue
            val trim = minOf(total - EngineConfig.maxWeeklyMuscleSets, slot.plannedSets - 1)
            change(sessions[day], index, -trim)
            total -= trim
        }
        if (muscle !in focus) continue
        val candidates = locations.filter { (day, index) ->
            val slot = sessions[day][index]
            slot.clusterPattern == null && (pain[slot.exercise.id]?.status ?: PainStatus.ACTIVE) == PainStatus.ACTIVE
        }
        val first = candidates.firstOrNull() ?: continue
        val second = candidates.firstOrNull { it.first != first.first } ?: candidates.getOrNull(1) ?: first
        for ((day, index) in listOf(first, second).take(EngineConfig.priorityExtraSets)) {
            if (total >= EngineConfig.maxWeeklyMuscleSets) break
            val slots = sessions[day]
            if (slots.sumOf { it.plannedSets } >= EngineConfig.maxSessionSets) {
                val donor = slots.indexOfLast { it.exercise.primaryMuscle !in focus && it.clusterPattern == null &&
                    it.plannedSets >= EngineConfig.ordinarySets }
                if (donor < 0) continue
                change(slots, donor, -1)
            }
            change(slots, index, 1)
            total++
        }
    }
    return cycle.mapIndexed { day, plan -> plan.copy(slots = sessions[day]) }
}
