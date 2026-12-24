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
        return Extra(move.id, move.kind, move.id, Config.extraSets, Config.extraSeconds, step = step)
    }

    private fun speed(plan: SessionPreview): Extra? {
        if (!open || ExtraKind.SPEED in disabled || plan.deload != null || plan.variant == SessionVariant.SHORT ||
            BioTag.HIGH_BRACING in assessment.forbidden || !assessment.allowClustersAndLoadIncrease) return null
        val today = now.atZone(zone).toLocalDate().toEpochDay()
        fun age(at: Instant) = today - at.atZone(zone).toLocalDate().toEpochDay()
        val recent = previous.filter { it.extra.kind == ExtraKind.SPEED && it.extra.state == ExtraState.DONE }
            .map { age(it.at) }.filter { it < Config.volumeDays }
        if (recent.any { it < Config.speedGap } || recent.distinct().size >= Config.speedFrequency) return null
        for (slot in plan.slots) {
            val lift = slot.exercise
            if (!lift.speed || lift.loadType !in setOf(LoadType.PLATES_ADDED, LoadType.MACHINE_STACK) ||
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
            Extra(it.id, it.kind, it.id, Config.extraSets, Config.extraSeconds)
        }
    }

    fun visible(extra: Extra, plan: SessionPreview): Boolean {
        if (!open) return false
        if (extra.kind == ExtraKind.HOME || extra.kind == ExtraKind.POSTURE) return false
        if (extra.state != ExtraState.OPEN) return true
        if (extra.kind == ExtraKind.SPEED) return speed(plan)?.copy(id = extra.id) == extra
        return moves.any { it.id == extra.moveId && it.kind == extra.kind && allowed(it) &&
            (it.kind == ExtraKind.BALANCE || plan.slots.any { s -> s.exercise.muscle in it.muscles }) }
    }

    fun home(): HomeRound? {
        if (!open || ExtraKind.HOME in disabled) return null
        val date = now.atZone(zone).toLocalDate()
        val prefix = "home-$date-"
        val results = previous.filter { it.extra.kind == ExtraKind.HOME }
        val done = results.filter { it.extra.state == ExtraState.DONE }
        val earlier = done.filter { it.at.atZone(zone).toLocalDate() < date && !it.extra.id.startsWith(prefix) }
        val blocks = homeGroups.mapIndexedNotNull { group, options ->
            val key = "$prefix$group-"
            val saved = results.firstOrNull { it.extra.id.startsWith(key) }?.extra
            val move = moves.filter { it.id in options && allowed(it, ExtraKind.HOME) && (saved == null || it.id == saved.moveId) }
                .minByOrNull { m -> earlier.indexOfLast { it.extra.moveId == m.id } } ?: return@mapIndexedNotNull null
            val days = earlier.filter { it.extra.moveId == move.id && it.easy }.map { it.at.atZone(zone).toLocalDate() }.distinct()
            val step = minOf(Config.maxExtraStep, 1 + days.size / Config.homeEasyDays)
            drill(key + move.id, move.id, ExtraKind.HOME, step).copy(state = saved?.state ?: ExtraState.OPEN)
        }
        if (blocks.isEmpty()) return null
        val since = done.maxOfOrNull { it.at }?.let { (date.toEpochDay() - it.atZone(zone).toLocalDate().toEpochDay()).coerceAtLeast(0) }
        return HomeRound(Config.homeMinutes, blocks, since?.toInt())
    }

    /** No clock mutation. Re-evaluate the two actual neighbours and the remaining time on every read and tap. */
    fun rest(active: ActiveSession, current: List<Extra>, catalog: Map<String, Exercise>): Extra? {
        if (!open || ExtraKind.POSTURE in disabled || active.awaitingPainDecision || active.painEvents.isNotEmpty()) return null
        val timer = active.timer as? TimerState.Running ?: return null
        if (timer.kind != TimerKind.REST || timer.totalSeconds < Config.minPostureRest) return null
        val next = active.currentSlot?.exercise ?: return null
        val record = active.records.lastOrNull() ?: return null
        if (record.loggedAt != timer.startedAt || record.status != SetStatus.DONE || record.position.isWarmup ||
            record.position.slotOrder < Config.protectedLifts) return null
        val last = catalog[record.exerciseId] ?: return null
        if (filters.exclude(last) != null || filters.exclude(next) != null) return null
        val key = "rest-${active.id}-${record.position.slotOrder}-${record.position.setIndex}-"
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
        val block = drill(key + move.id, move.id, ExtraKind.POSTURE)
        val seconds = (block.seconds ?: Config.slowMoveSeconds) * (block.reps.takeIf { block.seconds != null } ?: 1) *
            (if (block.perSide) 2 else 1)
        // A reserved drill may already be underway. Its completion still needs the buffer.
        val start = if (reserved == null) now else timer.startedAt
        return block.takeIf { start.plusSeconds((seconds + Config.restBuffer).toLong()) <= timer.endsAt &&
            now.plusSeconds(Config.restBuffer.toLong()) <= timer.endsAt }
    }
}
