package tech.levian.body.engine

import java.time.Instant
import java.time.ZoneId
import tech.levian.body.model.*
import tech.levian.body.engine.EngineConfig as Config

data class ExtraResult(val extra: Extra, val easy: Boolean, val at: Instant)

/** Separate records by construction. A speed prescription is never a SetRecord. */
class Extras(
    private val moves: List<Move>, rules: HealthRules, private val inputs: PlanInputs,
    private val history: List<SessionSummary>, private val previous: List<ExtraResult>,
    private val disabled: Set<ExtraKind>, private val now: Instant, private val zone: ZoneId,
) {
    private val assessment = rules.assess(inputs.screening)
    private val filters = Filters(inputs.copy(web = true), assessment)
    private val open = assessment.gate == TrainingGate.Open && inputs.screening.answers.currentPain == HealthAnswer.NO
    fun allowed(move: Move, kind: ExtraKind = move.kind) = open && kind !in disabled &&
        (kind != ExtraKind.HOME || BioTag.FLOOR_CONTACT !in assessment.forbidden) &&
        filters.exclude(move.id, move.tags, move.equipment, move.careful) == null

    private fun balance(): Extra? {
        val options = moves.filter { it.kind == ExtraKind.BALANCE && allowed(it) }
        val done = previous.filter { it.extra.kind == ExtraKind.BALANCE && it.extra.state == ExtraState.DONE }
        val move = options.minByOrNull { m -> done.indexOfLast { it.extra.moveId == m.id } } ?: return null
        val last = done.lastOrNull { it.extra.moveId == move.id }
        val step = if (last == null) 1 else minOf(Config.maxExtraStep, last.extra.step + if (last.easy) 1 else 0)
        return Extra(move.id, move.kind, move.id, Config.extraSets, Config.extraSeconds, perSide = move.perSide, step = step)
    }

    private fun speed(plan: SessionPreview): Extra? {
        if (!open || ExtraKind.SPEED in disabled || plan.deload != null || plan.variant == SessionVariant.SHORT ||
            BioTag.HIGH_BRACING in assessment.forbidden || !assessment.allowClustersAndLoadIncrease) return null
        val today = now.atZone(zone).toLocalDate().toEpochDay()
        fun age(at: Instant) = today - at.atZone(zone).toLocalDate().toEpochDay()
        val recent = previous.filter { it.extra.kind == ExtraKind.SPEED && it.extra.state == ExtraState.DONE }
            .map { age(it.at) }.filter { it < Config.volumeDays }
        if (recent.any { it < Config.speedGap } || recent.distinct().size >= Config.speedFrequency) return null
        val warm = plan.warmup?.takeIf { it.ramp.isNotEmpty() } ?: return null
        for (slot in plan.slots) {
            if (slot.order != warm.slot.order || slot.exercise.id != warm.slot.exercise.id ||
                slot.equipmentId != warm.slot.equipmentId) continue
            val lift = slot.exercise
            if (slot.reason.code == ReasonCode.SUBSTITUTED) continue
            if (slot.targetMuscle in inputs.disabledMuscles || !lift.speed || lift.loadType !in setOf(LoadType.PLATES_ADDED, LoadType.MACHINE_STACK) ||
                filters.exclude(lift) != null || inputs.pain[lift.id]?.status == PainStatus.RETURNING) continue
            val gear = filters.equipment(lift)?.takeIf { it.id == slot.equipmentId } ?: continue
            val records = history.filter { it.status != SessionStatus.ACTIVE && it.deload == null }
                .flatMap { it.records }.filter { it.isWorkingSetOf(slot) && it.reps.size == 1 && it.loggedAt <= now }
            if (records.map { age(it.loggedAt) }.filter { it > 0 }.distinct().size < Config.speedHistory) continue
            val last = records.maxWithOrNull(compareBy(SetRecord::loggedAt, SetRecord::id)) ?: continue
            if (last.reps.single() !in Config.speedRange || last.rating !in listOf(SetRating.EASY, SetRating.OK) ||
                age(last.loggedAt) >= Config.absenceDrops.minOf { it.first }) continue
            val load = roundDown(gear, (last.loadGrams ?: continue).toLong() / Config.speedDivisor) ?: continue
            if (load <= 0) continue
            return Extra(lift.id, ExtraKind.SPEED, lift.id, Config.speedSets, reps = Config.speedReps,
                perSide = false, loadGrams = load, restSeconds = Config.speedRestSeconds)
        }
        return null
    }

    fun plan(plan: SessionPreview): List<Extra> {
        if (!open || plan.slots.isEmpty()) return emptyList()
        val muscles = plan.slots.map { it.exercise.muscle }.toSet()
        val count = if (plan.variant == SessionVariant.SHORT) Config.shortStretchCount else Config.stretchCount
        val stretches = moves.filter { m -> m.kind == ExtraKind.STRETCH && allowed(m) && m.muscles.any { it in muscles } }
            .sortedBy { m -> previous.indexOfLast { it.extra.state == ExtraState.DONE && it.extra.moveId == m.id } }
            .distinctBy { it.muscles }.take(count)
        return listOfNotNull(balance(), speed(plan)) + stretches.map {
            Extra(it.id, it.kind, it.id, Config.extraSets, Config.extraSeconds, perSide = it.perSide)
        }
    }

    // Read old open prescriptions against the current catalog. Completed
    // history retains the dose that was actually prescribed.
    fun currentDose(extra: Extra): Extra {
        if (extra.state != ExtraState.OPEN || extra.kind !in listOf(ExtraKind.BALANCE, ExtraKind.STRETCH)) return extra
        val move = moves.firstOrNull { it.id == extra.moveId && it.kind == extra.kind } ?: return extra
        return extra.copy(perSide = move.perSide)
    }

    fun visible(extra: Extra, plan: SessionPreview): Boolean {
        if (!open) return false
        if (extra.kind == ExtraKind.HOME || extra.kind == ExtraKind.POSTURE) return false
        if (extra.state != ExtraState.OPEN) return true
        if (extra.kind == ExtraKind.SPEED) return speed(plan)?.copy(id = extra.id) == extra
        return moves.any { it.id == extra.moveId && it.kind == extra.kind && allowed(it) &&
            (it.kind == ExtraKind.BALANCE || plan.slots.any { s -> s.exercise.muscle in it.muscles }) }
    }

    /** Recheck at display and completion. A saved prescription alone never authorizes a block. */
    fun visible(extra: Extra, active: ActiveSession, catalog: Map<String, Exercise>): Boolean {
        if (!visible(extra, active.preview)) return false
        if (extra.state != ExtraState.OPEN) return true
        if (active.painEvents.isNotEmpty()) return false
        val at = active.position
        val work = active.records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }
        return when (extra.kind) {
            ExtraKind.BALANCE -> at != null && !at.isWarmup && at.slotOrder == active.preview.slots.first().order &&
                work.isEmpty() && at.setIndex == 0
            ExtraKind.SPEED -> {
                val warm = active.preview.warmup ?: return false
                val records = active.records.filter { it.position.slotOrder == warm.slot.order }
                records.none { !it.position.isWarmup } && work.none { it.exerciseId == extra.moveId } &&
                    warm.ramp.indices.all { index -> records.any {
                        it.position.isWarmup && it.position.setIndex == index && it.status == SetStatus.DONE &&
                            it.exerciseId == extra.moveId && it.equipmentId == warm.slot.equipmentId
                    } }
            }
            ExtraKind.STRETCH -> at == null && moves.any { move -> move.id == extra.moveId &&
                work.any { catalog[it.exerciseId]?.muscle in move.muscles } }
            else -> false
        }
    }

    fun home(events: List<PainEvent> = emptyList(), catalog: Map<String, Exercise> = emptyMap()): HomeRound? {
        if (!open || ExtraKind.HOME in disabled) return null
        val date = now.atZone(zone).toLocalDate()
        if (events.any { it.createdAt.atZone(zone).toLocalDate() >= date }) return null
        // Only offer unloaded work in a clearly unrelated region. Floor supports and
        // stretches can load more than their catalog target muscles.
        var safe: Set<String>? = null
        for ((id, state) in inputs.pain) {
            if (state.status != PainStatus.NEEDS_CHECK && state.status != PainStatus.SUSPENDED) continue
            val lift = catalog[id] ?: return null
            val reports = events.filter { it.exerciseId == id }
            if (reports.isEmpty()) return null
            for (event in reports) {
                val options = when (event.area) {
                    BodyArea.SHOULDER, BodyArea.ELBOW, BodyArea.WRIST, BodyArea.CHEST ->
                        setOf("quad_set", "straight_leg_raise")
                    BodyArea.KNEE, BodyArea.ANKLE -> setOf("chin_tuck", "lying_chest_opener")
                    else -> return null
                }
                val loaded = lift.helpers + requireNotNull(lift.muscle)
                val unrelated = moves.filter { m -> m.id in options && m.muscles.none { it in loaded } &&
                    (m.id != "chin_tuck" || BodyMuscle.TRAPS !in loaded) }.map { it.id }.toSet()
                safe = safe?.intersect(unrelated) ?: unrelated
            }
        }
        val prefix = "home-$date-"
        val results = previous.filter { it.extra.kind == ExtraKind.HOME }
        val done = results.filter { it.extra.state == ExtraState.DONE }
        val earlier = done.filter { it.at.atZone(zone).toLocalDate() < date && !it.extra.id.startsWith(prefix) }
        val blocks = homeGroups.mapIndexedNotNull { group, options ->
            val key = "$prefix$group-"
            val saved = results.firstOrNull { it.extra.id.startsWith(key) }?.extra
            val move = moves.filter { it.id in options && safe?.contains(it.id) != false && allowed(it, ExtraKind.HOME) && (saved == null || it.id == saved.moveId) }
                .minByOrNull { m -> earlier.indexOfLast { it.extra.moveId == m.id } } ?: return@mapIndexedNotNull null
            val days = earlier.filter { it.extra.moveId == move.id && it.easy }.map { it.at.atZone(zone).toLocalDate() }.distinct()
            val step = minOf(Config.maxExtraStep, 1 + days.size / Config.homeEasyDays)
            move.drill(key + move.id, ExtraKind.HOME, step).copy(state = saved?.state ?: ExtraState.OPEN)
        }
        if (blocks.isEmpty()) return null
        val since = done.maxOfOrNull { it.at }?.let { (date.toEpochDay() - it.atZone(zone).toLocalDate().toEpochDay()).coerceAtLeast(0) }
        return HomeRound(Config.homeMinutes, blocks, since?.toInt())
    }

    /** No clock mutation. Re-evaluate the two actual neighbours and the remaining time on every read and tap. */
    fun rest(active: ActiveSession, current: List<Extra>, catalog: Map<String, Exercise>, completing: Boolean = false): Extra? {
        if (!open || ExtraKind.POSTURE in disabled || active.awaitingPainDecision || active.painEvents.isNotEmpty()) return null
        val timer = active.timer as? TimerState.Running ?: return null
        if (timer.kind != TimerKind.REST || (!completing && timer.totalSeconds < Config.minPostureRest)) return null
        val next = active.currentSlot?.exercise ?: return null
        val record = active.records.lastOrNull() ?: return null
        if (record.loggedAt != timer.startedAt || record.status != SetStatus.DONE || record.position.isWarmup ||
            record.position.slotOrder < Config.protectedLifts) return null
        val last = catalog[record.exerciseId] ?: return null
        if (filters.exclude(last) != null || filters.exclude(next) != null) return null
        // Undo can reuse a position. Only the set that started this timer
        // can authorize a confirmation after the offer has expired.
        val key = "rest-${active.id}-set-${record.id}-"
        val reserved = current.firstOrNull { it.id.startsWith(key) }
        if (reserved != null && reserved.state != ExtraState.OPEN) return null
        val used = current.filter { it.kind == ExtraKind.POSTURE && it != reserved }.groupingBy { it.moveId }.eachCount()
        val candidates = moves.filter { m ->
            (reserved == null || m.id == reserved.moveId) &&
                (m.kind == ExtraKind.POSTURE || m.id == "post_chest_stretch") && allowed(m, ExtraKind.POSTURE) &&
                (used[m.id] ?: 0) < Config.postureRests && (m.id in used || used.size < Config.maxPostureMoves) &&
                !conflicts(m.id, last) && !conflicts(m.id, next)
        }
        val back = candidates.filter { it.id != "chin_tuck" && it.id != "post_chest_stretch" }
        val neck = candidates.filter { it.id == "chin_tuck" }
        val priority = (if ("chin_tuck" !in used) neck else emptyList()) +
            (if (used.keys.all { it == "chin_tuck" || it == "post_chest_stretch" }) back else emptyList())
        val move = priority.ifEmpty { candidates }.minWithOrNull(compareBy<Move> { used[it.id] ?: 0 }
            .thenBy { m -> previous.indexOfLast { it.extra.state == ExtraState.DONE && it.extra.moveId == m.id } }) ?: return null
        val block = move.drill(key + move.id, ExtraKind.POSTURE)
        if (completing) return block.takeIf { reserved == block && now < timer.endsAt }
        return block.takeIf { now <= restOfferUntil(block, timer) }
    }
}

fun restOfferUntil(block: Extra, timer: TimerState.Running): Instant {
    val seconds = (block.seconds ?: Config.slowMoveSeconds) * (block.reps.takeIf { block.seconds != null } ?: 1) *
        (if (block.perSide) 2 else 1)
    return timer.endsAt.minusSeconds((seconds + Config.restBuffer).toLong())
}
