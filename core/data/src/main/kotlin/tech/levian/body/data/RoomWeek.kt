package tech.levian.body.data

import java.time.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import androidx.room.withTransaction
import tech.levian.body.contract.*
import tech.levian.body.engine.*
import tech.levian.body.model.*

/** The platform claims a delivery in one Room transaction before posting its notification. */
data class ReminderSchedule(val settings: ReminderSettings, val suppressed: Boolean, val nextCheck: Instant?)
interface ReminderDelivery {
    val scheduleChanges: Flow<ReminderSchedule>
    fun refreshPermission()
    fun clockChanged()
    suspend fun claim(missedOnly: Boolean = false): ReminderMessage?
    suspend fun schedule(): ReminderSchedule
    suspend fun act(date: LocalDate, completed: Int, kind: ReminderKind, expectedMovedTo: LocalDate?, moveTo: LocalDate?): Boolean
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
    override fun clockChanged() = store.clockChanged()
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

    override suspend fun act(date: LocalDate, completed: Int, kind: ReminderKind, expectedMovedTo: LocalDate?, moveTo: LocalDate?): Boolean =
        store.db.withTransaction {
            val status = store.week()?.status ?: return@withTransaction false
            if (status.asOf != date || status.done != completed || status.movedTo != expectedMovedTo ||
                status.pendingSession == null || !allowed(date) ||
                kind !in preferences().enabled || dao.sent(date.toString()).none { it.date == date.toString() && it.receipt().kind == kind })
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

    private fun missedNotice(view: GymStore.WeekView, now: ZonedDateTime, prefs: ReminderSettings,
        schedule: OnboardingAnswer.Schedule, pauses: List<Pause>, sent: List<ReminderReceipt>): MissedNotice? {
        val today = now.toLocalDate()
        val start = today.trainingWeekStart()
        val yesterday = today.minusDays(1)
        fun due(date: LocalDate) = now >= missedReminderAt(date, schedule.time, prefs, now.zone)
        // On Saturday, recover Friday's actual closed week before considering the new one.
        val closed = if (today == start && view.status.movedTo == null && schedule.effectiveFrom != today &&
            sent.none { it.missedOn == yesterday } && due(yesterday))
            store.week(now = now, asOf = yesterday)?.takeIf { it.missed == yesterday } else null
        // A late alarm can find today's session already missed as well. Deliver the
        // older eligible occurrence first, keeping today's available for a later check.
        val pendingYesterday = if (view.missed == today && yesterday >= start && view.status.movedTo == null &&
            sent.none { it.missedOn == yesterday } && due(yesterday) &&
            pauses.none { yesterday in it.period.firstDay..it.period.lastDay })
            store.week(now = now, asOf = yesterday)?.missed?.takeIf { it == yesterday } else null
        val missed = closed?.missed ?: pendingYesterday ?: view.missed ?: return null
        if ((closed == null && missed < start) || !due(missed) || sent.any { it.missedOn == missed }) return null
        if (pauses.any { it.period.firstDay <= today && it.period.lastDay >= missed }) return null
        if (store.dao.trainedBetween(missed.atStartOfDay(now.zone).toInstant().toString(), now.toInstant().plusMillis(1).toString()))
            return null
        return MissedNotice(missed, closed?.status)
    }

    private fun sessionsToSaveStreak(week: WeekStatus, pauses: List<Pause>): Int {
        if (week.streakWeeks == 0 || WeekReason.AT_RISK !in week.reasons) return 0
        val start = week.asOf.trainingWeekStart()
        if (pauses.any { it.period.firstDay <= start.plusDays(6) && it.period.lastDay >= start }) return 0
        return (week.required - week.done - week.shields).coerceAtLeast(0)
    }

    private fun message(kind: ReminderKind, week: WeekStatus, prefs: ReminderSettings,
        pauses: List<Pause>, missed: MissedNotice?): ReminderMessage {
        val move = (1L until week.daysLeft.toLong()).map(week.asOf::plusDays).firstOrNull { day ->
            pauses.none { day in it.period.firstDay..it.period.lastDay }
        }
        return ReminderMessage(kind, week, prefs.lockScreenDetail, move, missed.takeIf { kind == ReminderKind.MISSED },
            sessionsToSaveStreak(week, pauses))
    }

    override val examples = store.observe("ReminderRow", "ReminderSent", "ActiveCursor", "Workout", "SetLog",
        "ProfileRow", "PauseRow", "MoveRow", "ProgressSettings", "ExercisePain", "EquipmentRow", "LimitRow",
        "AnswerRow", "ScreeningRow", "DeloadResponse", daily = true, scheduleDeadline = true) {
        val now = ZonedDateTime.now(store.clock)
        val view = store.week(now = now) ?: return@observe emptyMap()
        val prefs = preferences()
        val pauses = periods()
        val sent = dao.sent(view.status.asOf.minusWeeks(1).toString()).map(ReminderSent::receipt)
        val schedule = requireNotNull(store.onboarding().schedule)
        // Rebuild the most recently posted occurrence even if a second miss is already eligible.
        val latest = sent.filter { it.date == view.status.asOf && it.kind == ReminderKind.MISSED }
            .maxByOrNull { requireNotNull(it.missedOn) }
        val missed = missedNotice(view, now, prefs, schedule, pauses, sent.filterNot { it == latest })
            // A hypothetical miss can illustrate today's actual pending workout before the reminder is due.
            ?: view.status.pendingSession?.let { MissedNotice(view.missed ?: view.status.asOf, null) }
        ReminderKind.entries.filter { it != ReminderKind.MISSED || missed != null }
            .associateWith { kind -> message(kind, view.status, prefs, pauses, missed) }
    }

    override suspend fun claim(missedOnly: Boolean): ReminderMessage? = store.transaction {
        val prefs = preferences()
        if (prefs.enabled.isEmpty() || permissionCheck() != true) return@transaction null
        val now = ZonedDateTime.now(store.clock)
        val view = store.week(now = now) ?: return@transaction null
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
        val pauses = periods()
        val sent = dao.sent(today.minusWeeks(1).toString()).map(ReminderSent::receipt)
        val missed = if (ReminderKind.MISSED in prefs.enabled) missedNotice(view, now, prefs, schedule, pauses, sent) else null
        val facts = ReminderFacts(week, scheduled, false, false, true, schedule.time,
            missed?.date, photoDue, backupDue)
        val kind = reminderDue(prefs, now.toLocalTime(), facts, sent) ?: return@transaction null
        if (missedOnly && kind != ReminderKind.MISSED) return@transaction null
        dao.insert(ReminderSent.of(today, kind, missed?.date))
        message(kind, week, prefs, pauses, missed)
    }
    override suspend fun schedule() = store.transaction { scheduleSnapshot() }
    private fun nextCheck(prefs: ReminderSettings): Instant? {
        val schedule = store.onboarding().schedule
        if (prefs.enabled.isEmpty() || schedule == null) return null
        val now = ZonedDateTime.now(store.clock)
        val date = now.toLocalDate()
        val times = listOf(prefs.trainingTime ?: schedule.time, EngineConfig.missedEvening, prefs.quietEnd, prefs.quietStart)
        val checks = (-1L..1L).flatMap { offset ->
            val day = date.plusDays(offset)
            times.map { day.atTime(it).atZone(now.zone) } +
                missedReminderAt(day, schedule.time, prefs, now.zone)
        }
        return checks.filter { it > now }.minOrNull()?.toInstant()
    }
}
