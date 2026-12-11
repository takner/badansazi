package tech.levian.body.engine

import java.time.LocalDate
import java.time.ZonedDateTime
import tech.levian.body.model.*

data class Attendance(val date: LocalDate, val completed: Boolean)
data class ShieldBalance(val streak: Int = 0, val shields: Int = EngineConfig.initialShields,
    val fullWeeks: Int = 0, val result: WeekReason? = null)

fun closeWeek(previous: ShieldBalance, required: Int, done: Int, paused: Boolean): ShieldBalance {
    val missing = required - done
    return when {
        required == 0 || (paused && missing > 0) -> previous.copy(result = WeekReason.PAUSED)
        missing <= 0 -> {
            val full = previous.fullWeeks + 1
            val earned = full % EngineConfig.shieldEarnWeeks == 0 && previous.shields < EngineConfig.maxShields
            ShieldBalance(previous.streak + 1, previous.shields + if (earned) 1 else 0, full,
                if (earned) WeekReason.SHIELD_EARNED else WeekReason.COMPLETE)
        }
        missing <= previous.shields -> previous.copy(streak = previous.streak + 1, shields = previous.shields - missing,
            result = WeekReason.SHIELD_USED)
        else -> previous.copy(streak = 0, result = WeekReason.STREAK_RESET)
    }
}

data class WeekCalculation(val status: WeekStatus, val missed: LocalDate?)

/** Replays closed training weeks from persisted attendance, including visits made by earlier versions. */
fun trainingWeek(now: ZonedDateTime, since: LocalDate, schedule: OnboardingAnswer.Schedule,
    visits: List<Attendance>, pauses: List<PauseDraft>, movedTo: LocalDate?, next: SessionType,
    previousSchedules: Map<LocalDate, OnboardingAnswer.Schedule> = emptyMap()): WeekCalculation {
    val today = now.toLocalDate()
    val current = today.trainingWeekStart()
    fun paused(day: LocalDate) = pauses.any { day in it.firstDay..it.lastDay }
    val schedules = java.util.TreeMap(previousSchedules).apply { put(since, schedule) }
    val history = visits.filter { it.date in schedules.firstKey()..today }.groupBy { it.date.trainingWeekStart() }
    fun scheduleFor(week: LocalDate) = schedules.floorEntry(week.plusDays(6))
    fun quota(week: LocalDate): Int {
        // A changed schedule starts a partial week. Finished weeks retain their own schedule.
        val (start, effective) = scheduleFor(week) ?: return 0
        val dates = (0L..6L).map(week::plusDays)
        val preferred = scheduledDates(week, effective, start, history[week].orEmpty().map { it.date })
        return minOf(preferred.size, (dates.count { it >= start && !paused(it) } + 1) / 2)
    }
    var week = schedules.firstKey().trainingWeekStart()
    var balance = ShieldBalance()
    while (week < current) {
        val first = requireNotNull(scheduleFor(week)).key
        val completed = history[week].orEmpty().count { it.completed && it.date >= first }
        balance = closeWeek(balance, quota(week), completed,
            pauses.any { it.firstDay <= week.plusDays(6) && it.lastDay >= week })
        week = week.plusWeeks(1)
    }
    val required = quota(current)
    val done = history[current].orEmpty().count { it.completed && it.date >= since }
    val left = 7 - (today.toEpochDay() - current.toEpochDay()).toInt()
    val until = pauses.filter { today in it.firstDay..it.lastDay }.maxOfOrNull { it.lastDay }
    val move = movedTo?.takeIf { it.trainingWeekStart() == current && done < required && !paused(it) }
    val dates = visits.map { it.date }
    val missed = when {
        until != null || done >= required || today in dates -> null
        move != null -> move.takeIf { it < today || it == today && now >= today.atTime(schedule.time)
            .atZone(now.zone).plus(EngineConfig.missedDayGrace) }
        else -> missedTrainingDate(now, schedule, since, dates) { !paused(it) }
    }
    val reasons = buildList {
        add(when {
            until != null -> WeekReason.PAUSED
            required == 0 -> WeekReason.ON_TRACK
            done >= required -> WeekReason.COMPLETE
            required - done >= left -> WeekReason.AT_RISK
            else -> WeekReason.ON_TRACK
        })
        balance.result?.takeIf { it in setOf(WeekReason.SHIELD_USED, WeekReason.SHIELD_EARNED, WeekReason.STREAK_RESET) }?.let(::add)
        if (missed != null) add(WeekReason.MISSED)
        if (move != null) add(WeekReason.SESSION_MOVED)
    }
    return WeekCalculation(WeekStatus(done, required, left, balance.streak, balance.shields, emptyMap(), until,
        reasons, next.takeIf { done < required }, move, today), missed)
}
