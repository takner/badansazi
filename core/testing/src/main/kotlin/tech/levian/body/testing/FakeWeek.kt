package tech.levian.body.testing

import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.levian.body.contract.*
import tech.levian.body.engine.daysThroughFriday
import tech.levian.body.engine.trainingWeekStart
import tech.levian.body.model.*

/** Each scene is a snapshot in the injected clock's training week. M shows the just-closed week. */
internal class FakeWeek(clock: Clock, scenario: FakeScenario, plan: PlanRepository) : StreakRepository, ReminderRepository {
    private val writes = Mutex()
    private val saturday = LocalDate.now(clock).trainingWeekStart()
    private val travel = PauseDraft(PauseKind.TRAVEL, saturday.plusDays(1), saturday.plusDays(3))
    private val day = when (scenario) {
        FakeScenario.MISSED_DAY -> LocalDate.now(clock)
        FakeScenario.TRAVEL_PAUSE -> travel.lastDay
        FakeScenario.SHIELD_USED -> saturday.plusDays(6)
        FakeScenario.WEEK_AT_RISK -> saturday.plusDays(5)
        else -> saturday.plusDays(2)
    }
    override val pauses = MutableStateFlow(if (scenario == FakeScenario.TRAVEL_PAUSE) listOf(Pause(1, travel)) else emptyList())
    private var nextPauseId = 2L
    private val moved = MutableStateFlow(saturday.plusDays(4).takeIf { scenario == FakeScenario.SESSION_MOVED })
    override val week = combine(pauses, moved, plan.next) { periods, movedTo, preview ->
        val missed = preview?.missedWeek.takeIf { scenario == FakeScenario.MISSED_DAY }
        val days = (0L..6L).map(saturday::plusDays)
        fun paused(date: LocalDate) = periods.any { date in it.period.firstDay..it.period.lastDay }
        val required = missed?.sessionsLeft ?: ((days.count { !paused(it) } + 1) / 2)
        val until = periods.filter { day in it.period.firstDay..it.period.lastDay }.maxOfOrNull { it.period.lastDay }
        val shield = scenario == FakeScenario.SHIELD_USED
        val done = when { missed != null -> 0; shield -> 3; else -> 2 }
        val daysLeft = day.daysThroughFriday()
        val reasons = buildList {
            add(when {
                until != null -> WeekReason.PAUSED
                shield -> WeekReason.SHIELD_USED
                done >= required -> WeekReason.COMPLETE
                required - done >= daysLeft -> WeekReason.AT_RISK
                else -> WeekReason.ON_TRACK
            })
            if (missed != null && until == null && (movedTo == null || movedTo < day)) add(WeekReason.MISSED)
            if (movedTo != null) add(WeekReason.SESSION_MOVED)
        }
        WeekStatus(done, required, daysLeft, if (shield) 6 else 5, if (shield) 0 else 1,
            missed?.remainingSets ?: mapOf(Muscle.BACK to 4), until, reasons,
            (if (missed != null) preview?.type else SessionType.LOWER_B).takeIf { done < required && !shield }, movedTo, day)
    }
    override val examples = combine(week, plan.next) { status, preview ->
        ReminderKind.entries.associateWith { kind ->
            ReminderMessage(kind, status, false, null, if (kind == ReminderKind.MISSED)
                status.pendingSession?.let { MissedNotice(preview?.missedTrainingDate ?: status.asOf, null) } else null)
        }.filterValues { it.kind != ReminderKind.MISSED || it.missed != null }
    }
    override val settings = MutableStateFlow(ReminderSettings())
    override val permission = flowOf(scenario != FakeScenario.REMINDERS_NO_PERMISSION)

    override suspend fun addPause(pause: PauseDraft): SaveResult = writes.withLock {
        if (pause.lastDay < pause.firstDay) return@withLock SaveResult.INVALID_INPUT
        pauses.value = pauses.value + Pause(nextPauseId++, pause)
        SaveResult.SAVED
    }

    override suspend fun endPause(id: Long, lastDay: LocalDate): SaveResult = writes.withLock {
        val existing = pauses.value.find { it.id == id } ?: return@withLock SaveResult.NOT_FOUND
        if (lastDay !in existing.period.firstDay..existing.period.lastDay) return@withLock SaveResult.INVALID_INPUT
        pauses.value = pauses.value.map { if (it.id == id) it.copy(period = it.period.copy(lastDay = lastDay)) else it }
        SaveResult.SAVED
    }

    override suspend fun save(settings: ReminderSettings): SaveResult = writes.withLock {
        this.settings.value = settings
        SaveResult.SAVED
    }

    override suspend fun moveSession(to: LocalDate): SaveResult = writes.withLock {
        if (week.first().pendingSession == null) return@withLock SaveResult.NOT_FOUND
        if (to !in day..saturday.plusDays(6) || pauses.value.any { to in it.period.firstDay..it.period.lastDay }) {
            return@withLock SaveResult.INVALID_INPUT
        }
        moved.value = to
        SaveResult.SAVED
    }
}
