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
    fun allowed(move: Move) = open && move.kind !in disabled &&
        filters.exclude(move.id, move.tags, move.equipment, move.careful) == null

    private fun balance(): Extra? {
        val options = moves.filter { it.kind == ExtraKind.BALANCE && allowed(it) }
        val done = previous.filter { it.extra.kind == ExtraKind.BALANCE && it.extra.state == ExtraState.DONE }
        val move = options.minByOrNull { m -> done.indexOfLast { it.extra.moveId == m.id } } ?: return null
        val last = done.lastOrNull { it.extra.moveId == move.id }
        val step = if (last == null) 1 else minOf(3, last.extra.step + if (last.easy) 1 else 0)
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
                perSide = false, loadGrams = load)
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
        if (extra.state != ExtraState.OPEN) return true
        if (extra.kind == ExtraKind.SPEED) return speed(plan)?.copy(id = extra.id) == extra
        return moves.any { it.id == extra.moveId && it.kind == extra.kind && allowed(it) &&
            (it.kind == ExtraKind.BALANCE || plan.slots.any { s -> s.exercise.muscle in it.muscles }) }
    }
}
