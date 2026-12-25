package tech.levian.body.engine

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt
import tech.levian.body.model.*

fun deloadSets(sets: Int) = maxOf(EngineConfig.deloadMinSets, (sets * EngineConfig.deloadSetFactor).roundToInt())

private data class Performance(
    val session: SessionSummary, val expected: Int?, val work: List<SetRecord>, val painful: Boolean,
) {
    val lastWorkAt = work.maxOfOrNull { it.loggedAt } ?: session.endedAt
    fun at(index: Int) = work.singleOrNull { it.position.setIndex == index }
    fun sameLoad(grams: Int) = work.isNotEmpty() && work.all { it.loadGrams == grams }
    fun inMode(mode: BodyweightMode): Performance? {
        val matching = work.filter { it.loadGrams?.let(mode::matches) == true }
        return if (matching.isEmpty() && work.isNotEmpty() && !painful) null else copy(work = matching)
    }

    fun missed(grams: Int, minimum: Int, pattern: List<Int>?): Boolean {
        if (session.deload != null || painful || !sameLoad(grams)) return false
        if (pattern == null) return work.any { it.reps.single() < minimum }
        return work.count { set -> pattern.indices.any { set.reps[it] < pattern[it] } } >= EngineConfig.clusterMissCount
    }

    fun success(grams: Int, targets: List<Int>): Boolean =
        expected != null && !painful && sameLoad(grams) && work.size == expected &&
            work.map { it.position.setIndex }.sorted() == work.indices.toList() &&
            work.all { set -> set.rating in listOf(SetRating.OK, SetRating.EASY) &&
                set.reps.size == targets.size && targets.indices.all { set.reps[it] >= targets[it] } }
}

private fun SessionSummary.performance(slot: PlannedSlot): Performance? {
    if (status == SessionStatus.ACTIVE) return null
    val lift = slot.exercise
    val sets = records.filter { !it.position.isWarmup && it.exerciseId == lift.id &&
        it.equipmentId == slot.equipmentId && it.loadType == lift.loadType }
    val historicalSlot = plannedSlots.singleOrNull { it.exercise.id == lift.id && it.equipmentId == slot.equipmentId }
    val painful = painEvents.any { it.exerciseId == lift.id } || sets.any { it.status == SetStatus.SKIPPED_PAIN }
    val work = sets.filter { it.status == SetStatus.DONE && it.reps.size == (slot.clusterPattern?.size ?: 1) }
    if (work.isEmpty() && !painful && (sets.isEmpty() || historicalSlot?.clusterPattern != slot.clusterPattern)) return null
    // A swap mid-execution cannot supply a complete planned performance of the outgoing lift.
    return Performance(this, historicalSlot?.plannedSets ?: if (plannedSlots.isEmpty()) slot.plannedSets else null,
        work, painful)
}

/** A visit limit is in signed grams. A smaller value means more assistance. */
fun ReasonCode?.reducesVisitLoad() = when (this) {
    ReasonCode.PAIN_RETURN, ReasonCode.PAIN_RETURN_AT_MINIMUM, ReasonCode.DELOAD,
    ReasonCode.ABSENCE_RETURN, ReasonCode.BODYWEIGHT_MINIMUM, ReasonCode.FROM_CLUSTER -> true
    else -> false
}

private fun SetTarget.withCeiling(gear: Equipment, bound: Int?): SetTarget {
    visitLimitGrams?.let { raw ->
        val limit = minOf(raw, bound ?: raw)
        return withVisitLimit(limit, roundDown(gear, limit.toLong()))
    }
    if (bound == null) return this
    fun cap(grams: Int?) = if (grams != null && grams > bound) roundDown(gear, bound.toLong()) else grams
    fun DropOption.capped() = copy(loadGrams = cap(loadGrams))
    return copy(loadGrams = cap(loadGrams), dropQuestion = dropQuestion?.let {
        DropQuestion(it.keep.capped(), it.lighter.capped())
    })
}

/** All loads here are suggestions. Only the explicit log action writes a working set. */
fun progressionTarget(slot: PlannedSlot, setIndex: Int, clusterPart: Int?, history: List<SessionSummary>,
    gear: Equipment, now: Instant, allowIncrease: Boolean, pain: PainState? = null,
    deload: DeloadCause? = null, pendingLoad: Int? = null, dropChoice: DropChoice? = null,
    bodyweightMode: BodyweightMode? = null, activeRecords: List<SetRecord> = emptyList(),
    zone: ZoneId = ZoneOffset.UTC, start: StartProfile? = null, visitCeiling: Int? = null): SetTarget? {
    val lift = slot.exercise
    val pattern = slot.clusterPattern
    if (!gear.available || gear.id != slot.equipmentId || gear.type != lift.equipmentType) return null
    if (pain?.status in setOf(PainStatus.SUSPENDED, PainStatus.NEEDS_CHECK) || (!allowIncrease && pattern != null)) return null
    require(setIndex in 0 until slot.plannedSets)
    val min = if (pattern == null) lift.repMin else pattern[requireNotNull(clusterPart)]
    fun target(load: Int?, reps: Int, code: ReasonCode, vararg args: ReasonArg) =
        SetTarget(load, reps, pattern, Reason(code, args.toList()))
    fun reduction(limit: Int?, code: ReasonCode, vararg args: ReasonArg) =
        target(limit, min, code, *args).withVisitLimit(limit.takeIf { start != null })
    val assistance = gear.type == ASSISTED_STATION
    if (assistance && (!gear.validMachineRange() || pattern != null || pendingLoad != null)) return null
    // On the web the locked field repeats an actual entry. The prescription is computed
    // separately with no pending load and remains subject to the visit ceiling.
    if (start != null && pendingLoad != null && pattern != null && clusterPart != 0)
        return target(pendingLoad, min, ReasonCode.CLUSTER_IN_PROGRESS)

    val recentFirst = compareByDescending<Performance> { it.lastWorkAt }.thenByDescending { it.session.id }
    val executions = history.mapNotNull { it.performance(slot) }.sortedWith(recentFirst)
    val latestExecution = executions.firstOrNull { it.work.isNotEmpty() }
    // Assistance and zero are consecutive stops on the same stack. A mode change must
    // never reach past a harder or more recent set to find older progression evidence.
    val mode = if (!assistance && lift.loadType == LoadType.BODYWEIGHT)
        bodyweightMode ?: latestExecution?.at(setIndex)?.loadGrams?.let(BodyweightMode::of) else null
    // A prescribed deload can cross zero. Restore the pre-cycle load without counting the
    // temporary assisted performance as a weighted success (or vice versa).
    val lastRegular = executions.firstOrNull { it.work.isNotEmpty() && it.session.deload == null }
    val restoreCycle = latestExecution?.session?.deload != null && (bodyweightMode == null ||
        lastRegular?.at(setIndex)?.loadGrams?.let(bodyweightMode::matches) == true)
    val performances = if (mode == null || restoreCycle) executions else executions.mapNotNull { it.inMode(mode) }.sortedWith(recentFirst)
    val work = activeRecords.filter { it.isWorkingSetOf(slot) && it.reps.size == (pattern?.size ?: 1) }
    val active = work.filter { mode == null || it.loadGrams?.let(mode::matches) == true }.sortedBy { it.loggedAt }
    val closedAt = performances.firstOrNull { it.work.isNotEmpty() }?.lastWorkAt
    val current = active.lastOrNull()?.takeIf { closedAt == null || it.loggedAt >= closedAt }
    val days = (current?.loggedAt ?: closedAt)?.let { Duration.between(it, now).toDays() }
    val absence = EngineConfig.absenceDrops.firstOrNull { days != null && days >= it.first }
    val resumed = (listOfNotNull(closedAt) + active.map { it.loggedAt }).zipWithNext().any { (a, b) ->
        Duration.between(a, b).toDays() >= EngineConfig.absenceDrops.minOf { it.first }
    }
    // Each reduction is a ceiling, including one lower than the first.
    // Signed assistance has the same ordering: smaller means more help.
    val reducedVisit = resumed || pain?.status == PainStatus.RETURNING || deload != null || latestExecution?.painful == true
    // Once saved, a visit limit supersedes rounded suggestions in the set log.
    val limits = if (start != null && visitCeiling != null) emptyList() else work.mapNotNull { record ->
        when {
            record.reasonCode.reducesVisitLoad() -> record.suggestedLoadGrams
            // Older records may lack the prescription. Reconstruct just
            // this position with no active records, so no recursive replay.
            record.reasonCode == null && reducedVisit && record.position.setIndex in 0 until slot.plannedSets ->
                progressionTarget(slot, record.position.setIndex, clusterPart, history, gear, record.loggedAt,
                    allowIncrease, pain, deload, bodyweightMode = bodyweightMode, zone = zone)?.loadGrams
            else -> null
        }
    }
    val bound = if (visitCeiling != null || reducedVisit || limits.isNotEmpty())
        (limits + work.mapNotNull { it.loadGrams } + listOfNotNull(visitCeiling)).minOrNull() else null

    fun propose(): SetTarget {
        if (pendingLoad != null) return target(pendingLoad, min, ReasonCode.CLUSTER_IN_PROGRESS)
        fun firstLog(): SetTarget {
            if (start == null || latestExecution != null || active.isNotEmpty() || pattern != null || reducedVisit)
                return target(null, min, ReasonCode.FIRST_LOG)
            val load = start.estimate(lift, gear)
            return target(load, min, if (load == null) ReasonCode.START_TOO_HEAVY else ReasonCode.START_ESTIMATE)
        }
        fun calibration(): SetTarget {
            val seed = clusterSeed(slot, setIndex, history, gear, mode, pain, now, deload, web = start != null)
            val previous = active.lastOrNull()?.loadGrams
            if (previous != null && seed.allowsCarryOver(previous) && pain?.status != PainStatus.RETURNING &&
                (mode == null || mode.matches(previous)) &&
                (lift.loadType != LoadType.BODYWEIGHT || previous >= 0 || roundDown(gear, -1) != null)) {
                val load = if (start != null && latestExecution == null && pattern == null && seed == null && !reducedVisit)
                    followingLoad(gear, active.last(), previous, allowIncrease && lift.loadType != LoadType.BODYWEIGHT)
                else previous
                // Calibration may carry an actual entry across a settings change.
                // A smaller valid setting is safe even under a visit ceiling.
                val available = if (start == null) load else roundDown(gear, load.toLong())
                if (start != null && available == null && lift.loadType == LoadType.MACHINE_STACK)
                    return target(null, min, ReasonCode.START_TOO_HEAVY)
                return target(available, min, ReasonCode.PREVIOUS_SET_THIS_SESSION)
            }
            return seed ?: firstLog()
        }
        if (assistance) {
            val last = latestExecution?.work.orEmpty()
            val hard = (last + active).filter { it.rating == SetRating.HARD }.mapNotNull { it.loadGrams }.minOrNull()
            val actual = last.mapNotNull { it.loadGrams }.minOrNull()
            val returning = pain?.status == PainStatus.RETURNING || latestExecution?.painful == true
            val drop = maxOf(if (returning) EngineConfig.painReturnDropPercent else 0,
                if (deload != null) EngineConfig.deloadDropPercent else 0, absence?.second ?: 0)
            val base = listOfNotNull(actual, active.mapNotNull { it.loadGrams }.minOrNull()).minOrNull() ?: return firstLog()
            val held = roundDown(gear, minOf(0, base).toLong()) ?: return target(null, min, ReasonCode.FIRST_LOG)
            // Apply reductions once to the last execution. Also respect any easier manual
            // setting this session and give at least one more step after a hard set.
            if (drop > 0 || hard != null) {
                val reduced = (if (absence != null && current != null) base else actual)?.let { reducedLoad(gear, lift.loadType, it, drop) }
                val easier = hard?.let { roundDown(gear, it.toLong() - 1) }
                val load = listOfNotNull(held, reduced, easier).min()
                val bottom = roundDown(gear, load.toLong() - 1) == null
                return when {
                    returning -> reduction(load, if (bottom) ReasonCode.PAIN_RETURN_AT_MINIMUM else ReasonCode.PAIN_RETURN)
                    deload != null -> reduction(load, ReasonCode.DELOAD, ReasonArg.Cycle(deload))
                    absence != null -> reduction(load, if (bottom) ReasonCode.BODYWEIGHT_MINIMUM else ReasonCode.ABSENCE_RETURN,
                        ReasonArg.Days(requireNotNull(days)), ReasonArg.Steps(drop / EngineConfig.bodyweightDropPercentPerStep))
                    // An extra assistance step after HARD is itself a tighter
                    // limit on a reduced visit, even if that set is later deleted.
                    visitCeiling != null && easier != null && easier < visitCeiling ->
                        reduction(load, ReasonCode.HOLD_LOAD)
                    else -> target(load, min, ReasonCode.HOLD_LOAD)
                }
            }
            val today = now.atZone(zone).toLocalDate()
            if (resumed || latestExecution == null || latestExecution.lastWorkAt.atZone(zone).toLocalDate() >= today ||
                latestExecution.session.deload != null || actual != held || !latestExecution.sameLoad(held))
                return target(held, min, ReasonCode.HOLD_LOAD)
        }
        fun atBodyweightMinimum(load: Int?) = lift.loadType == LoadType.BODYWEIGHT && load != null &&
            roundDown(gear, load.toLong() - 1) == null
        fun reductionTarget(load: Int?, code: ReasonCode, vararg args: ReasonArg): SetTarget =
            if (atBodyweightMinimum(load)) reduction(load, code, *args, ReasonArg.FewerRepsAllowed)
            else reduction(load, code, *args)
        fun reduced(grams: Int, percent: Int) = if (start != null)
            reductionLimit(gear, lift.loadType, grams, percent) else reducedLoad(gear, lift.loadType, grams, percent)
        fun afterAbsence(from: Int): SetTarget {
            val percent = requireNotNull(absence).second
            val load = reduced(from, percent)
            val amount = if (lift.loadType == LoadType.BODYWEIGHT)
                ReasonArg.Steps(percent / EngineConfig.bodyweightDropPercentPerStep) else ReasonArg.Percent(percent)
            return reduction(load, if (atBodyweightMinimum(load)) ReasonCode.BODYWEIGHT_MINIMUM else ReasonCode.ABSENCE_RETURN,
                ReasonArg.Days(requireNotNull(days)), amount)
        }
        val currentLoad = current?.loadGrams
        val last = performances.firstOrNull { it.work.isNotEmpty() }
        val beforeCycle = performances.firstOrNull { it.work.isNotEmpty() && it.session.deload == null }
        val cycleLogs = performances.takeWhile { it.session.deload != null }
        val baseline = if (beforeCycle?.painful == true || cycleLogs.any { it.painful }) last else beforeCycle ?: last
        if (start != null && !assistance && last != null) {
            // Web reductions compete against the actual loads they refer to.
            // Compare limits before the display grid can merge or hide them.
            val actual = last.at(setIndex)?.loadGrams
            val prior = baseline?.at(setIndex)?.loadGrams ?: actual
            val returning = pain?.status == PainStatus.RETURNING || last.painful
            val ceilings = buildList {
                if (returning) {
                    val load = actual?.let { reduced(it, EngineConfig.painReturnDropPercent) }
                    add(reductionTarget(load, if (load == null || load == actual || atBodyweightMinimum(load))
                        ReasonCode.PAIN_RETURN_AT_MINIMUM else ReasonCode.PAIN_RETURN))
                }
                if (deload != null && prior != null) {
                    val load = if (baseline?.session?.deload == null) reduced(prior, EngineConfig.deloadDropPercent)
                        else prior
                    add(reductionTarget(if (allowIncrease || actual == null || load == null) load
                        else minOf(actual, load), ReasonCode.DELOAD, ReasonArg.Cycle(deload)))
                }
                if (absence != null) {
                    val from = currentLoad ?: listOfNotNull(prior, actual).minOrNull()
                    if (from != null) add(afterAbsence(from))
                }
            }
            ceilings.minByOrNull { it.visitLimitGrams ?: Int.MAX_VALUE }?.let { return it }
        }
        if (currentLoad != null) {
            if (absence != null) return afterAbsence(currentLoad)
            if (resumed && pain?.status != PainStatus.RETURNING && deload == null)
                return target(roundDown(gear, currentLoad.toLong()), min, ReasonCode.PREVIOUS_SET_THIS_SESSION)
        }
        val latest = last ?: return calibration()
        val actual = latest.at(setIndex)?.loadGrams
        if (pain?.status == PainStatus.RETURNING) {
            val load = actual?.let { reduced(it, EngineConfig.painReturnDropPercent) }
            return reductionTarget(load, if (load == null || load == actual || atBodyweightMinimum(load))
                ReasonCode.PAIN_RETURN_AT_MINIMUM else ReasonCode.PAIN_RETURN)
        }

        // Deload logs remain visible as actual history. The starting load comes from before the cycle.
        requireNotNull(baseline)
        val misses = performances.take(EngineConfig.missSessions)
        val latestGrams = baseline.work.first().loadGrams
        val repeatedMiss = latestGrams != null && misses.size == EngineConfig.missSessions &&
            misses.all { it.missed(latestGrams, min, pattern) }
        val previous = baseline.at(setIndex) ?: baseline.work.maxByOrNull { it.position.setIndex }?.takeIf {
            // Any surviving miss still warrants the question, even after deleting the first set.
            repeatedMiss || (baseline.expected == baseline.work.size && setIndex >= baseline.work.size && latestGrams != null && baseline.sameLoad(latestGrams))
        }
        val grams = previous?.loadGrams ?: return calibration()
        val held = roundDown(gear, grams.toLong()) ?: return if (start != null && lift.loadType == LoadType.MACHINE_STACK)
            target(null, min, ReasonCode.START_TOO_HEAVY) else calibration()
        if (deload != null) {
            val load = if (baseline.session.deload == null) reduced(grams, EngineConfig.deloadDropPercent) else held
            val safeLoad = if (allowIncrease || latest.session.deload == null) load
                else actual?.let { last -> load?.let { roundDown(gear, minOf(it, last).toLong()) } }
            return reductionTarget(safeLoad, ReasonCode.DELOAD, ReasonArg.Cycle(deload))
        }
        if (absence != null) return afterAbsence(if (allowIncrease || actual == null) grams else minOf(grams, actual))
        if (latest.session.deload != null) {
            if (!allowIncrease) return target(actual?.let { roundDown(gear, it.toLong()) }, min, ReasonCode.ASSESSMENT_HOLD)
            return target(held, min, ReasonCode.RESUME_LOAD)
        }

        if (repeatedMiss) {
            val drop = if (pattern == null) EngineConfig.missDropPercent else EngineConfig.clusterMissDropPercent
            val light = reducedLoad(gear, lift.loadType, grams, drop)
            return when (dropChoice) {
                DropChoice.KEEP -> target(held, min, ReasonCode.KEEP_CHOSEN)
                DropChoice.LIGHTER -> reductionTarget(light, ReasonCode.LIGHTER_CHOSEN).withVisitLimit(null)
                null -> target(held, min, ReasonCode.REPEATED_MISS).copy(dropQuestion =
                    if (setIndex == 0) DropQuestion(DropOption(held, min, slot.plannedSets),
                        DropOption(light, min, deloadSets(slot.plannedSets))) else null)
            }
        }

        // The old plate is history, not evidence for a larger setting on a
        // changed grid. An actual entry on this grid resumes normal progression.
        if (start != null && held != grams) return target(held, min, ReasonCode.HOLD_LOAD)
        if (!allowIncrease) return target(held, previous.reps.single().coerceAtMost(lift.repMax), ReasonCode.ASSESSMENT_HOLD)
        val next = nextUp(gear, grams)
        val largeStep = pattern == null && lift.loadType != LoadType.BODYWEIGHT && next != null &&
            (next.toLong() - grams) * 100 > grams.toLong() * EngineConfig.maxJumpPercent
        val ceiling = lift.repMax + if (largeStep || !lift.autoLoad) EngineConfig.extendedReps else 0
        val recent = performances.take(EngineConfig.progressSuccesses)
        val canAdvance = lift.autoLoad && next != null && recent.size == EngineConfig.progressSuccesses &&
            recent.all { it.session.deload == null && it.success(grams, pattern ?: listOf(ceiling)) }
        if (canAdvance && (!assistance || recent.map { it.lastWorkAt.atZone(zone).toLocalDate() }.distinct().size == recent.size)) {
            val active = activeRecords.lastOrNull { it.isWorkingSetOf(slot) }?.loadGrams
            if (!assistance || active == null || active >= requireNotNull(next))
                return target(next, min, ReasonCode.PROGRESS_STEP)
        }
        if (pattern != null || previous.reps.single() < min) return target(held, min, ReasonCode.HOLD_LOAD)
        val reps = minOf(previous.reps.single().toLong() + 1, ceiling.toLong()).toInt()
        return if (largeStep && lift.autoLoad) target(held, reps, ReasonCode.LARGE_STEP, ReasonArg.Reps(ceiling))
        else target(held, reps, ReasonCode.BUILD_REPS)
    }

    val suggestion = propose().withCeiling(gear, bound)
    if (start != null && lift.loadType == LoadType.MACHINE_STACK) {
        val belowMinimum = suggestion.loadGrams == null && (bound != null || suggestion.visitLimitGrams != null)
        if (suggestion.loadGrams == 0 || belowMinimum)
            return target(null, min, ReasonCode.START_TOO_HEAVY).withVisitLimit(suggestion.visitLimitGrams)
    }
    return suggestion
}
