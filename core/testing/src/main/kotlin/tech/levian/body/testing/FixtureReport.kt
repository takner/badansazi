package tech.levian.body.testing

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import tech.levian.body.model.*

private val weights = mapOf(IndicatorKind.WEIGHT to 0.4, IndicatorKind.WAIST to 0.2, IndicatorKind.STRENGTH to 0.4)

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

private fun weightIndicator(span: Span, records: List<Measurement>, tolerance: Int, clock: Clock): Indicator {
    val weights = records.filter { it.kind == MeasureKind.WEIGHT }.sortedByDescending { it.at }
    fun day(record: Measurement) = record.at.atZone(clock.zone).toLocalDate()
    fun window(end: LocalDate) = weights.filter { day(it) in end.minusDays(6)..end }
    val recent = window(LocalDate.now(clock))
    val stale = recent.size < 3
    val samples = if (stale) weights.asSequence().map(::day).distinct().map(::window)
        .firstOrNull { it.size >= 3 } ?: recent else recent
    val mean = samples.takeIf { it.size >= 3 }?.map { it.value }?.average()?.roundToInt()
    return indicator(IndicatorKind.WEIGHT, span, mean, samples.size, samples.firstOrNull()?.at, tolerance, stale)
}

private fun liftIndicator(id: String, span: Span, sessions: List<SessionSummary>): Indicator {
    // Keep the most recent station and load type separate from records on other equipment.
    val sets = sessions.filter { it.status == SessionStatus.COMPLETED }.mapNotNull { session ->
        val slot = session.plannedSlots.singleOrNull { it.exercise.id == id } ?: return@mapNotNull null
        val pattern = slot.clusterPattern ?: return@mapNotNull null
        val work = session.records.filter { it.isWorkingSetOf(slot) }.sortedBy { it.position.setIndex }
        if (work.size != 4 || work.map { it.position.setIndex } != (0..3).toList() ||
            work.any { it.reps != pattern || it.loadGrams == null }) return@mapNotNull null
        work
    }.sortedByDescending { it.last().loggedAt }
    val station = sets.firstOrNull()?.first()
    val series = LiftSeries(id, station?.equipmentId, station?.loadType)
    val comparable = sets.filter { it.first().equipmentId == station?.equipmentId && it.first().loadType == station.loadType }
    val best = comparable.maxByOrNull { work -> work.minOf { requireNotNull(it.loadGrams) } }
    return indicator(IndicatorKind.STRENGTH, span, best?.minOf { requireNotNull(it.loadGrams) },
        comparable.size, best?.last()?.loggedAt, 0, lift = series)
}

internal fun fixtureReport(goal: Goal, records: List<Measurement>, history: List<SessionSummary>,
    clock: Clock, visible: Boolean): GoalReport {
    if (!visible) return GoalReport(emptyList(), emptyList(), null, emptyMap(), numbersHidden = true)
    val lifts = goal.keyLifts.map { (id, span) -> liftIndicator(id, span, history) }
    val indicators = buildList {
        goal.weight?.let { add(weightIndicator(it, records, goal.maintainToleranceGrams ?: 1000, clock)) }
        fun circumference(kind: MeasureKind, type: IndicatorKind, span: Span) {
            val latest = records.filter { it.kind == kind }.maxByOrNull { it.at }
            add(indicator(type, span, latest?.value, if (latest == null) 0 else 1, latest?.at, 10))
        }
        goal.waist?.let { circumference(MeasureKind.WAIST, IndicatorKind.WAIST, it) }
        goal.arm?.let { circumference(MeasureKind.ARM, IndicatorKind.ARM, it) }
        if (lifts.isNotEmpty()) {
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
