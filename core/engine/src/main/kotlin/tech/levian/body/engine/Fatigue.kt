package tech.levian.body.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import tech.levian.body.model.*

data class DeloadDecision(val offer: DeloadOffer, val accept: Boolean)
data class DeloadState(val offer: DeloadOffer? = null, val active: DeloadCause? = null)

private fun SessionSummary.trainingTime() = records.filter { it.status == SetStatus.DONE && !it.position.isWarmup }
    .maxOfOrNull { it.loggedAt } ?: endedAt

fun deloadState(history: List<SessionSummary>, decision: DeloadDecision?, now: Instant, zone: ZoneId, flexibleVisits: Boolean = false): DeloadState {
    val completed = history.filter { it.status == SessionStatus.COMPLETED }.sortedByDescending { it.id }
    val latest = completed.firstOrNull() ?: return DeloadState()
    if (decision != null) {
        val cycle = completed.filter { it.id > decision.offer.afterSessionId }
        val first = cycle.minOfOrNull { it.startedAt }
        val withinWeek = flexibleVisits && decision.accept && first != null &&
            now.atZone(zone).toLocalDate().toEpochDay() - first.atZone(zone).toLocalDate().toEpochDay() < EngineConfig.volumeDays
        if (cycle.size < EngineConfig.deloadSessions || withinWeek)
            return DeloadState(active = decision.offer.cause.takeIf { decision.accept })
    }

    val regular = completed.takeWhile { it.deload == null }
    val cause = when {
        consecutiveWeeks(regular, completed.getOrNull(regular.size)?.trainingTime(), now, zone) -> DeloadCause.TRAINING_WEEKS
        fatigued(regular.take(EngineConfig.fatigueWindow)) -> DeloadCause.HARD_SETS_AND_REGRESSIONS
        else -> return DeloadState()
    }
    return DeloadState(offer = DeloadOffer(latest.id, cause))
}

private fun consecutiveWeeks(history: List<SessionSummary>, lastDeload: Instant?, now: Instant, zone: ZoneId): Boolean {
    fun week(at: Instant) = at.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))
    val counts = history.groupingBy { week(it.trainingTime()) }.eachCount()
    val current = week(now)
    val last = if ((counts[current] ?: 0) >= EngineConfig.trainingWeekSessions) current else current.minusWeeks(1)
    val first = last.minusWeeks(EngineConfig.deloadWeeks - 1L)
    if (lastDeload != null && week(lastDeload) >= first) return false
    return (0 until EngineConfig.deloadWeeks).all { (counts[last.minusWeeks(it.toLong())] ?: 0) >= EngineConfig.trainingWeekSessions }
}

private data class Series(val exercise: String, val equipment: String, val type: LoadType, val parts: Int, val sign: Int)
private data class Result(val grams: Int, val reps: Long)

private fun fatigued(window: List<SessionSummary>): Boolean {
    if (window.size < EngineConfig.fatigueWindow) return false
    val performances = window.map { session ->
        session.records.filter { !it.position.isWarmup && it.status == SetStatus.DONE && it.rating != null }
    }
    val rated = performances.flatten()
    if (rated.isEmpty() || rated.count { it.rating == SetRating.HARD } * 100L < rated.size.toLong() * EngineConfig.fatigueHardPercent) return false

    // Compare the last two performances in each series. Mixed working loads have no single comparable load.
    val series = mutableMapOf<Series, MutableList<Result?>>()
    performances.forEachIndexed { index, records ->
        records.groupBy {
            val sign = if (it.loadType == LoadType.BODYWEIGHT) it.loadGrams?.compareTo(0) ?: 0 else 0
            Series(it.exerciseId, it.equipmentId, it.loadType, it.reps.size, sign)
        }.forEach { (key, sets) ->
            val grams = sets.map { it.loadGrams }.distinct().singleOrNull()
            val pain = window[index].painEvents.any { it.exerciseId == key.exercise }
            series.getOrPut(key) { mutableListOf() }.add(grams?.takeUnless { pain }?.let {
                Result(it, sets.sumOf { set -> set.reps.sumOf(Int::toLong) })
            })
        }
    }
    val regressions = series.filterValues { values ->
        val latest = values.firstOrNull()
        val previous = values.getOrNull(1)
        latest != null && previous != null && latest.grams <= previous.grams && latest.reps < previous.reps
    }.keys.map { it.exercise }.distinct()
    return regressions.size >= EngineConfig.fatigueRegressions
}
