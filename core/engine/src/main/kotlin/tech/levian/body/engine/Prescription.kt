package tech.levian.body.engine

import tech.levian.body.model.*

/** Signed extra load distinguishes assisted, unassisted and weighted bodyweight records. */
enum class BodyweightMode {
    ASSISTED, UNASSISTED, WEIGHTED;

    companion object {
        fun of(grams: Int) = when {
            grams < 0 -> ASSISTED
            grams > 0 -> WEIGHTED
            else -> UNASSISTED
        }
    }

    fun matches(grams: Int) = this == of(grams)
}

private fun workOrder(matches: (SetRecord) -> Boolean) =
    compareBy<SessionSummary> { it.records.filter(matches).maxOf { set -> set.loggedAt } }.thenBy { it.id }

/** Use the requested set number in the most recent comparable execution, including actual edited reps.
 * A shorter recent execution cannot fill a missing set number from an older one. */
private fun lastComparable(slot: PlannedSlot, index: Int, history: List<SessionSummary>, mode: BodyweightMode?): SetRecord? {
    fun matches(record: SetRecord): Boolean {
        val grams = record.loadGrams ?: return false
        return record.isWorkingSetOf(slot) &&
            record.reps.size == (slot.clusterPattern?.size ?: 1) &&
            (record.loadType != LoadType.BODYWEIGHT || mode == null || mode.matches(grams))
    }

    val latest = history.asSequence().filter { it.status != SessionStatus.ACTIVE && it.records.any(::matches) }
        .maxWithOrNull(workOrder(::matches)) ?: return null
    return latest.records.filter { matches(it) && it.position.setIndex == index }
        .maxWithOrNull(compareBy(SetRecord::loggedAt, SetRecord::id))
}

/** Seed an ordinary lift without treating its old mini-sets as progression evidence. */
internal fun clusterSeed(slot: PlannedSlot, index: Int, history: List<SessionSummary>, gear: Equipment,
    mode: BodyweightMode?, pain: PainState?, now: java.time.Instant? = null, deload: DeloadCause? = null,
    web: Boolean = false): SetTarget? {
    if (slot.clusterPattern != null) return null
    fun matches(record: SetRecord): Boolean {
        val grams = record.loadGrams ?: return false
        return record.isWorkingSetOf(slot) && (mode == null || mode.matches(grams))
    }
    val closed = history.filter { it.status != SessionStatus.ACTIVE }
    if (closed.any { it.records.any { set -> matches(set) && set.reps.size == 1 } }) return null
    val last = closed.filter { it.records.any { set -> matches(set) && set.reps.size > 1 } }
        .maxWithOrNull(workOrder(::matches)) ?: return null
    val work = last.records.filter { matches(it) && it.reps.size > 1 }
    val source = work.firstOrNull { it.position.setIndex == index } ?: work.maxBy { it.loggedAt }
    val days = now?.let { java.time.Duration.between(work.maxOf { set -> set.loggedAt }, it).toDays() } ?: 0
    // All ceilings refer to the same actual load. Apply the most conservative one before rounding.
    val drop = maxOf(EngineConfig.clusterTransitionDropPercent,
        if (pain?.status == PainStatus.RETURNING) EngineConfig.painReturnDropPercent else 0,
        if (deload != null) EngineConfig.deloadDropPercent else 0,
        EngineConfig.absenceDrops.firstOrNull { days >= it.first }?.second ?: 0)
    val limit = reductionLimit(gear, slot.exercise.loadType, requireNotNull(source.loadGrams), drop)
    return SetTarget(limit?.let { roundDown(gear, it.toLong()) }, slot.exercise.repMin, null,
        Reason(ReasonCode.FROM_CLUSTER), visitLimitGrams = limit.takeIf { web })
}

// No cluster history leaves calibration unchanged. A reduction below the grid stays unset.
internal fun SetTarget?.allowsCarryOver(grams: Int) = this == null || loadGrams?.let { grams <= it } == true

/** Downward rounding on the actual load grid, including irregular extras, without expanding that grid. */
fun roundDown(gear: Equipment, grams: Long): Int? {
    if (!gear.available) return null
    val ceiling = minOf(grams, gear.maxGrams.toLong())
    val grid = if (gear.stepGrams > 0 && ceiling >= gear.minGrams) {
        (gear.minGrams + (ceiling - gear.minGrams) / gear.stepGrams * gear.stepGrams).toInt()
    } else null
    val extra = gear.extraLoadsGrams.filter { it <= grams }.maxOrNull()
    return listOfNotNull(grid, extra).maxOrNull()
}

fun nextUp(gear: Equipment, fromGrams: Int): Int? {
    if (!gear.available) return null
    val first = maxOf(fromGrams.toLong() + 1, gear.minGrams.toLong())
    val grid = if (gear.stepGrams > 0 && first <= gear.maxGrams) {
        val steps = (first - gear.minGrams + gear.stepGrams - 1) / gear.stepGrams
        (gear.minGrams + steps * gear.stepGrams).takeIf { it <= gear.maxGrams }?.toInt()
    } else null
    return listOfNotNull(grid, gear.extraLoadsGrams.filter { it > fromGrams }.minOrNull()).minOrNull()
}

internal fun reducedLoad(gear: Equipment, load: LoadType, grams: Int, dropPercent: Int): Int? {
    val limit = reductionLimit(gear, load, grams, dropPercent) ?: return null
    return if (load == LoadType.BODYWEIGHT) limit else roundDown(gear, limit.toLong())
}

/** Weighted reductions are in grams before grid rounding. Signed bodyweight
 * reductions are defined in available steps, including below zero. */
internal fun reductionLimit(gear: Equipment, load: LoadType, grams: Int, dropPercent: Int): Int? {
    if (load != LoadType.BODYWEIGHT) return (grams.toLong() * (100 - dropPercent) / 100).toInt()
    var current = grams
    repeat(dropPercent / EngineConfig.bodyweightDropPercentPerStep) {
        current = roundDown(gear, current.toLong() - 1) ?: return roundDown(gear, current.toLong())
    }
    return current
}

/** A4 supplies the persisted slot, closed sessions and pain state. pendingLoad is the actual load
 * already logged in the current cluster. activeRecords are from this session in logging order. */
fun workTarget(slot: PlannedSlot, setIndex: Int, clusterPart: Int?, history: List<SessionSummary>, gear: Equipment,
    pain: PainState? = null, mode: BodyweightMode? = null, pendingLoad: Int? = null,
    activeRecords: List<SetRecord> = emptyList()): SetTarget? {
    if (!gear.available || gear.id != slot.equipmentId || gear.type != slot.exercise.equipmentType) return null
    if (pain?.status == PainStatus.NEEDS_CHECK || pain?.status == PainStatus.SUSPENDED) return null
    require(setIndex in 0 until slot.plannedSets)
    val pattern = slot.clusterPattern
    require(if (pattern == null) clusterPart == null else clusterPart != null && clusterPart in pattern.indices)
    require(pendingLoad == null || (clusterPart != null && clusterPart > 0))
    if (gear.type == ASSISTED_STATION) {
        // This history-only API cannot authorize an increase or infer an absence.
        if (!gear.validMachineRange() || pattern != null) return null
        val at = history.maxOfOrNull { it.endedAt } ?: activeRecords.maxOfOrNull { it.loggedAt }
            ?: return SetTarget(null, slot.exercise.repMin, null, Reason(ReasonCode.FIRST_LOG))
        return progressionTarget(slot, setIndex, clusterPart, history, gear, at, false, pain,
            pendingLoad = pendingLoad, activeRecords = activeRecords)
    }
    val firstReps = if (clusterPart == null) slot.exercise.repMin else requireNotNull(pattern)[clusterPart]
    // The station may have lost its assistance attachment since this load was logged.
    fun availableLoad(grams: Int) =
        slot.exercise.loadType != LoadType.BODYWEIGHT || grams >= 0 || roundDown(gear, -1) != null
    val previous = lastComparable(slot, setIndex, history, mode)?.takeIf { availableLoad(requireNotNull(it.loadGrams)) }
    val lastLoad = previous?.loadGrams
    if (pain?.status == PainStatus.RETURNING && lastLoad != null) {
        val reduced = reducedLoad(gear, slot.exercise.loadType, lastLoad, EngineConfig.painReturnDropPercent)
        val reason = if (reduced == null || reduced == lastLoad) ReasonCode.PAIN_RETURN_AT_MINIMUM else ReasonCode.PAIN_RETURN
        return SetTarget(pendingLoad ?: reduced, firstReps, pattern, Reason(reason))
    }
    val seed = if (previous == null) clusterSeed(slot, setIndex, history, gear, mode, pain) else null
    if (previous == null && pain?.status != PainStatus.RETURNING) {
        val currentLoad = activeRecords.lastOrNull { record ->
            val grams = record.loadGrams ?: return@lastOrNull false
            record.isWorkingSetOf(slot) && (record.loadType != LoadType.BODYWEIGHT || mode == null || mode.matches(grams))
        }?.loadGrams
        if (currentLoad != null && seed.allowsCarryOver(currentLoad) && availableLoad(currentLoad))
            return SetTarget(pendingLoad ?: currentLoad, firstReps, pattern, Reason(ReasonCode.PREVIOUS_SET_THIS_SESSION))
    }
    if (seed != null) return seed
    return SetTarget(pendingLoad ?: lastLoad, previous?.reps?.get(clusterPart ?: 0) ?: firstReps, pattern,
        Reason(if (previous == null) ReasonCode.FIRST_LOG else ReasonCode.LAST_COMPARABLE_SET))
}

internal fun rampTargets(exercise: Exercise, workGrams: Int?, gear: Equipment): List<SetTarget> {
    val light = SetTarget(null, EngineConfig.ramp.first().reps, null, Reason(ReasonCode.LIGHT_WARMUP))
    if (workGrams == null) return listOf(light)
    val ramp = EngineConfig.ramp.mapNotNull { step ->
        val load = reducedLoad(gear, exercise.loadType, workGrams, 100 - step.percent)
        if (load == null || load >= workGrams) null else SetTarget(load, step.reps, null, Reason(ReasonCode.WARMUP))
    }
    return ramp.ifEmpty { listOf(light) }
}

const val ASSISTED_STATION = "assisted_pullup_machine"

fun Equipment.validMachineRange(): Boolean = when (type) {
    ASSISTED_STATION -> minGrams < 0 && maxGrams == 0 && stepGrams > 0 && minGrams % stepGrams == 0 &&
        extraLoadsGrams.all { it in minGrams..0 }
    "ez_bar" -> minGrams == EngineConfig.ezBarMinGrams && maxGrams == EngineConfig.ezBarMaxGrams &&
        stepGrams == EngineConfig.ezBarStepGrams && extraLoadsGrams.isEmpty() && barWeightGrams == null
    else -> true
}
