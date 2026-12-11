package tech.levian.body.data

import java.time.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import androidx.room.withTransaction
import tech.levian.body.contract.*
import tech.levian.body.engine.*
import tech.levian.body.model.*

/** The platform claims a delivery in one Room transaction before posting its notification. */
data class ReminderMessage(val kind: ReminderKind, val week: WeekStatus, val detail: Boolean, val moveTo: LocalDate?)
data class ReminderSchedule(val settings: ReminderSettings, val suppressed: Boolean, val nextCheck: Instant?)
interface ReminderDelivery {
    val scheduleChanges: Flow<ReminderSchedule>
    fun refreshPermission()
    suspend fun claim(): ReminderMessage?
    suspend fun schedule(): ReminderSchedule
    suspend fun act(date: LocalDate, completed: Int, kind: ReminderKind, moveTo: LocalDate?): Boolean
}

internal class RoomWeek(private val store: GymStore, private val permissionCheck: () -> Boolean?) :
    StreakRepository, ReminderRepository, ReminderDelivery {
    private val dao = store.db.days()
    private fun periods() = dao.pauses().map(PauseRow::model)
    override val pauses = store.observe("PauseRow", read = ::periods)
    override val week = store.observe("ActiveCursor", "Workout", "SetLog", "ProfileRow", "PauseRow", "MoveRow", "ProgressSettings",
        "ExercisePain", "EquipmentRow", "LimitRow", "AnswerRow", "ScreeningRow", "DeloadResponse",
        daily = true, scheduleDeadline = true) { store.week()?.status }
    override suspend fun addPause(pause: PauseDraft) = store.saveProgress {
        if (pause.lastDay < pause.firstDay) return@saveProgress SaveResult.INVALID_INPUT
        dao.put(PauseRow(kind = pause.kind, firstDay = pause.firstDay.toString(), lastDay = pause.lastDay.toString()))
        SaveResult.SAVED
    }
    override suspend fun endPause(id: Long, lastDay: LocalDate) = store.saveProgress {
        val row = dao.pauses().find { it.id == id } ?: return@saveProgress SaveResult.NOT_FOUND
        if (lastDay !in row.model().period.firstDay..row.model().period.lastDay) return@saveProgress SaveResult.INVALID_INPUT
        dao.put(row.copy(lastDay = lastDay.toString()))
        SaveResult.SAVED
    }
    private fun preferences() = dao.reminders()?.settings?.unpack<ReminderSettings>() ?: ReminderSettings()
    override val settings = store.observe("ReminderRow", read = ::preferences)
    override val permission = MutableStateFlow(permissionCheck())
    override fun refreshPermission() { permission.value = permissionCheck() }
    override suspend fun save(settings: ReminderSettings) = store.saveProgress {
        dao.put(ReminderRow(settings = settings.pack()))
        SaveResult.SAVED
    }
    override suspend fun moveSession(to: LocalDate) = store.saveProgress {
        val status = store.week()?.status ?: return@saveProgress SaveResult.NOT_FOUND
        val today = status.asOf
        if (status.pendingSession == null) return@saveProgress SaveResult.NOT_FOUND
        if (to < today || to.trainingWeekStart() != today.trainingWeekStart() ||
            periods().any { to in it.period.firstDay..it.period.lastDay }) return@saveProgress SaveResult.INVALID_INPUT
        dao.put(MoveRow(today.trainingWeekStart().toString(), to.toString(), status.done))
        SaveResult.SAVED
    }
    private fun trained(date: LocalDate) = store.dao.trainedBetween(
        date.atStartOfDay(store.clock.zone).toInstant().toString(), date.plusDays(1).atStartOfDay(store.clock.zone).toInstant().toString())
    private fun allowed(today: LocalDate) = store.dao.cursor() == null && !trained(today) &&
        periods().none { today in it.period.firstDay..it.period.lastDay } &&
        store.data.healthRules.assess(store.screening()).gate == TrainingGate.Open

    override suspend fun act(date: LocalDate, completed: Int, kind: ReminderKind, moveTo: LocalDate?): Boolean =
        store.db.withTransaction {
            val status = store.week()?.status ?: return@withTransaction false
            if (status.asOf != date || status.done != completed || status.pendingSession == null || !allowed(date) ||
                kind !in preferences().enabled || dao.sent(date.toString()).none { it.date == date.toString() && it.kind == kind })
                return@withTransaction false
            if (moveTo == null) RoomSessions(store).start(SessionVariant.SHORT, emptyMap()) is StartResult.Started
            else moveSession(moveTo) == SaveResult.SAVED
        }

    override val scheduleChanges = store.observe("ReminderRow", "Workout", "ActiveCursor", "ProfileRow", "PauseRow",
        "MoveRow", "ScreeningRow", "LimitRow", "AnswerRow", daily = true) {
        scheduleSnapshot()
    }
    private fun scheduleSnapshot(): ReminderSchedule {
        val prefs = preferences()
        val suppressed = prefs.enabled.isEmpty() || prefs.isQuiet(LocalTime.now(store.clock)) ||
            !allowed(LocalDate.now(store.clock)) || permissionCheck() != true
        return ReminderSchedule(prefs, suppressed, nextCheck(prefs))
    }

    override suspend fun claim(): ReminderMessage? = store.transaction {
        val prefs = preferences()
        if (prefs.enabled.isEmpty() || permissionCheck() != true) return@transaction null
        val view = store.week() ?: return@transaction null
        val week = view.status
        if (!allowed(week.asOf)) return@transaction null
        val schedule = requireNotNull(store.onboarding().schedule)
        val today = week.asOf
        val clock = store.clock
        val photo = store.progress.photos().maxOfOrNull { Instant.parse(it.takenAt) }
        val photoDue = photo != null && photo.atZone(clock.zone).toLocalDate()
            .plusDays(store.settings().comparisonDays.toLong()) <= today &&
            (store.settings().comparisonReminder ?: (store.progress.eatingDisorderAnswer() == HealthAnswer.NO))
        val backupDue = store.dao.closedCount() - (store.dao.backupLog()?.sessionCountAtBackup ?: 0) >= EngineConfig.backupSessionInterval
        val scheduled = week.movedTo?.let { it == today } ?: (today.dayOfWeek in schedule.days && schedule.effectiveFrom != today)
        val facts = ReminderFacts(week, scheduled, false, false, true, schedule.time,
            scheduled && view.missed == today, photoDue, backupDue)
        val sent = dao.sent(today.minusWeeks(1).toString()).map { LocalDate.parse(it.date) to it.kind }
        val kind = reminderDue(prefs, LocalTime.now(clock), facts, sent) ?: return@transaction null
        dao.insert(ReminderSent(today.toString(), kind))
        val pauses = periods()
        val move = (1L until week.daysLeft.toLong()).map(today::plusDays).firstOrNull { day ->
            pauses.none { day in it.period.firstDay..it.period.lastDay }
        }
        ReminderMessage(kind, week, prefs.lockScreenDetail, move)
    }
    override suspend fun schedule() = store.transaction { scheduleSnapshot() }
    private fun nextCheck(prefs: ReminderSettings): Instant? {
        val schedule = store.onboarding().schedule
        if (prefs.enabled.isEmpty() || schedule == null) return null
        val now = ZonedDateTime.now(store.clock)
        val date = now.toLocalDate()
        val times = listOf(prefs.trainingTime ?: schedule.time, EngineConfig.missedEvening, prefs.quietEnd, prefs.quietStart)
        val checks = (0L..1L).flatMap { offset ->
            val day = date.plusDays(offset)
            times.map { day.atTime(it).atZone(now.zone) } +
                day.atTime(schedule.time).atZone(now.zone).plus(EngineConfig.missedDayGrace)
        }
        return checks.filter { it > now }.minOrNull()?.toInstant()
    }
}
