package tech.levian.body.engine

import java.time.ZoneId
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import tech.levian.body.model.*

private val weights = mapOf(IndicatorKind.WEIGHT to EngineConfig.weightShare,
    IndicatorKind.WAIST to EngineConfig.waistShare, IndicatorKind.STRENGTH to EngineConfig.strengthShare)

private fun indicator(kind: IndicatorKind, span: Span, current: Int?, count: Int, at: Instant?,
    tolerance: Int, stale: Boolean = false, lift: LiftSeries? = null): Indicator {
    if (current == null) return Indicator(kind, null, span, null, IndicatorState.NOT_ENOUGH_DATA, count, at, lift)
    val delta = current.toDouble() - span.start
    val distance = span.target.toDouble() - span.start
    val fromTarget = abs(current.toDouble() - span.target)
    val ratio = when {
        distance != 0.0 -> delta / distance
        tolerance > 0 -> 1 - (fromTarget - tolerance) / (2 * tolerance.toDouble())
        current == span.target -> 1.0
        else -> 0.0
    }
    val state = when {
        stale -> IndicatorState.STALE
        distance == 0.0 -> if (fromTarget <= tolerance) IndicatorState.IN_RANGE else IndicatorState.OUT_OF_RANGE
        ratio < 0 -> IndicatorState.OPPOSITE_DIRECTION
        ratio > 1 && fromTarget > tolerance -> IndicatorState.PASSED_TARGET
        else -> IndicatorState.OK
    }
    return Indicator(kind, current, span, ratio.coerceIn(0.0, 1.0), state, count, at, lift)
}

private fun weightIndicator(span: Span, records: List<Measurement>, tolerance: Int, today: LocalDate, zone: ZoneId): Indicator {
    val weights = records.filter { it.kind == MeasureKind.WEIGHT }.sortedByDescending { it.at }
    val dates = weights.map { it.at.atZone(zone).toLocalDate() }
    // Both boundaries move monotonically backwards, even across years of sparse weigh-ins.
    var end = 0
    fun window(start: Int, day: LocalDate): List<Measurement> {
        val oldest = day.minusDays(EngineConfig.weighInDays - 1)
        end = maxOf(end, start)
        while (end < dates.size && dates[end] >= oldest) end++
        return weights.subList(start, end)
    }
    val recent = window(0, today)
    val stale = recent.size < EngineConfig.minWeighIns
    val samples = if (stale) weights.indices.asSequence().map { window(it, dates[it]) }
        .firstOrNull { it.size >= EngineConfig.minWeighIns } ?: recent else recent
    val mean = samples.takeIf { it.size >= EngineConfig.minWeighIns }?.map { it.value }?.average()?.roundToInt()
    return indicator(IndicatorKind.WEIGHT, span, mean, samples.size, samples.firstOrNull()?.at, tolerance, stale)
}

private fun liftIndicator(series: LiftSeries, span: Span, history: List<SessionSummary>): Indicator {
    val attempts = history.filter { it.status == SessionStatus.COMPLETED }.mapNotNull { session ->
        val slot = session.plannedSlots.singleOrNull { it.order == 0 && it.exercise.id == series.exerciseId &&
            it.equipmentId == series.equipmentId && it.exercise.loadType == series.loadType } ?: return@mapNotNull null
        val pattern = slot.clusterPattern
        val expectedSets = if (pattern != null) EngineConfig.clusterSets else EngineConfig.ordinarySets
        if (slot.plannedSets < expectedSets) return@mapNotNull null
        val work = session.records.filter { it.isWorkingSetOf(slot) && it.position.slotOrder == slot.order }
            .sortedBy { it.position.setIndex }
        val valid = if (pattern != null) {
            work.size == EngineConfig.clusterSets && work.withIndex().none { (index, record) ->
                record.position.setIndex != index || record.reps.size != pattern.size || record.loadGrams == null ||
                    pattern.indices.any { record.reps[it] < pattern[it] }
            }
        } else {
            work.size == slot.plannedSets && work.withIndex().none { (index, record) ->
                record.position.setIndex != index || record.reps.size != 1 || record.loadGrams == null ||
                    record.reps.single() < slot.exercise.repMin
            }
        }
        if (!valid) return@mapNotNull null
        val load = requireNotNull(work.first().loadGrams)
        if (work.any { it.loadGrams != load }) return@mapNotNull null
        if (series.loadType == LoadType.BODYWEIGHT && !BodyweightMode.of(span.target).matches(load)) return@mapNotNull null
        load to work.maxOf { it.loggedAt }
    }
    val best = attempts.maxWithOrNull(compareBy({ it.first }, { it.second }))
    return indicator(IndicatorKind.STRENGTH, span, best?.first, attempts.size, best?.second, 0, lift = series)
}

fun goalReport(goal: Goal, measurements: List<Measurement>, history: List<SessionSummary>,
    keyLifts: List<LiftSeries>, now: Instant, zone: ZoneId, visible: Boolean): GoalReport {
    if (!visible) return GoalReport(emptyList(), emptyList(), null, emptyMap(), numbersHidden = true)
    val records = measurements.filter { it.at <= now }
    val lifts = keyLifts.mapNotNull { series ->
        val baselineStation = goal.liftStations[series.exerciseId]
        if (baselineStation != null && baselineStation != series) return@mapNotNull null
        goal.keyLifts[series.exerciseId]?.let { liftIndicator(series, it, history) }
    }
    val indicators = buildList {
        goal.weight?.let { add(weightIndicator(it, records, goal.maintainToleranceGrams ?: EngineConfig.weightToleranceGrams, now.atZone(zone).toLocalDate(), zone)) }
        fun circumference(kind: MeasureKind, type: IndicatorKind, span: Span) {
            val latest = records.filter { it.kind == kind }.maxByOrNull { it.at }
            add(indicator(type, span, latest?.value, if (latest == null) 0 else 1, latest?.at, EngineConfig.circumferenceToleranceMm))
        }
        goal.waist?.let { circumference(MeasureKind.WAIST, IndicatorKind.WAIST, it) }
        goal.arm?.let { circumference(MeasureKind.ARM, IndicatorKind.ARM, it) }
        if (goal.keyLifts.isNotEmpty()) {
            val available = lifts.mapNotNull { it.progress }
            add(Indicator(IndicatorKind.STRENGTH, null, null, available.takeIf { it.isNotEmpty() }?.average(),
                if (available.isEmpty()) IndicatorState.NOT_ENOUGH_DATA else IndicatorState.OK,
                available.size, lifts.mapNotNull { it.measuredAt }.maxOrNull()))
        }
    }
    val included = indicators.filter { it.progress != null && it.kind in weights }
    val overall = if (included.isEmpty()) null else (100 * included.sumOf { weights.getValue(it.kind) * it.progress!! } /
        included.sumOf { weights.getValue(it.kind) }).roundToInt()
    return GoalReport(indicators, lifts, overall, weights, numbersHidden = false)
}
