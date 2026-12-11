package tech.levian.body.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import tech.levian.body.model.*

fun LocalDate.trainingWeekStart(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))

fun LocalDate.daysThroughFriday(): Int = 7 - (toEpochDay() - trainingWeekStart().toEpochDay()).toInt()

internal fun scheduledDates(week: LocalDate, schedule: OnboardingAnswer.Schedule, since: LocalDate,
    visits: List<LocalDate>): List<LocalDate> {
    // A preferred setup day earns a place in the plan only when the owner attended.
    val attendedSetup = since in visits
    return (0L..6L).map(week::plusDays).filter { day ->
        day.dayOfWeek in schedule.days && (day > since || day == since && attendedSetup)
    }
}

/** All closed visits count as attendance, including incomplete or painful sessions. */
fun missedTrainingDate(
    now: ZonedDateTime, schedule: OnboardingAnswer.Schedule, since: LocalDate, visits: List<LocalDate>,
    today: LocalDate = now.toLocalDate(),
    eligible: (LocalDate) -> Boolean = { true },
): LocalDate? {
    val last = maxOf(since, visits.maxOrNull() ?: since)
    val thisWeek = today.trainingWeekStart()
    // With a repeating weekly schedule, an older uncovered day can only be relevant
    // if the intervening week had no visits. That week already contains a newer miss.
    for (week in listOf(thisWeek, thisWeek.minusWeeks(1))) {
        val due = scheduledDates(week, schedule, since, visits).filter(eligible).filter {
            it <= today && now >= it.atTime(schedule.time).atZone(now.zone).plus(EngineConfig.missedDayGrace)
        }
        val weekVisits = visits.filter { it.trainingWeekStart() == week && it >= since }
        if (schedule.canReschedule && weekVisits.size >= due.size) continue
        due.lastOrNull { it > last }?.let { return it }
    }
    return null
}

fun List<PlannedSlot>.setsByMuscle() = groupBy { it.exercise.primaryMuscle }
    .mapValues { (_, slots) -> slots.sumOf { it.plannedSets } }

fun missedWeekProgress(
    today: LocalDate, since: LocalDate, schedule: OnboardingAnswer.Schedule,
    visits: List<LocalDate>, completedTypes: List<SessionType>, nextType: SessionType,
    fullPlan: (index: Int, type: SessionType) -> Map<Muscle, Int>, done: Map<Muscle, Int>,
    required: Int = scheduledDates(today.trainingWeekStart(), schedule, since, visits).size,
): MissedWeek {
    val planned = mutableMapOf<Muscle, Int>()
    repeat(required) { index ->
        val type = completedTypes.getOrNull(index) ?: SessionType.entries[
            (nextType.ordinal + index - completedTypes.size) % SessionType.entries.size]
        for ((muscle, sets) in fullPlan(index, type)) {
            planned[muscle] = planned.getOrDefault(muscle, 0) + sets
        }
    }
    val debt = planned.mapValues { (muscle, sets) -> sets - done.getOrDefault(muscle, 0) }.filterValues { it > 0 }
    return MissedWeek(debt, today.daysThroughFriday(),
        (required - completedTypes.size).coerceAtLeast(0), visits.maxOrNull()?.let { ChronoUnit.DAYS.between(it, today) })
}
