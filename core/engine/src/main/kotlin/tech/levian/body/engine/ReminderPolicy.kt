package tech.levian.body.engine

import java.time.LocalDate
import java.time.LocalTime
import tech.levian.body.model.*

data class ReminderFacts(val week: WeekStatus, val trainingDay: Boolean, val trained: Boolean, val running: Boolean,
    val gateOpen: Boolean, val scheduledTime: LocalTime, val missedToday: Boolean, val photoDue: Boolean,
    val backupDue: Boolean)

fun ReminderSettings.isQuiet(time: LocalTime) = when {
    quietStart == quietEnd -> false
    quietStart < quietEnd -> time >= quietStart && time < quietEnd
    else -> time >= quietStart || time < quietEnd
}

fun reminderDue(settings: ReminderSettings, time: LocalTime, facts: ReminderFacts,
    sent: List<Pair<LocalDate, ReminderKind>>): ReminderKind? {
    val week = facts.week
    val date = week.asOf
    val today = sent.filter { it.first == date }.map { it.second }
    if (!facts.gateOpen || facts.running || facts.trained || week.pausedUntil != null || settings.isQuiet(time) ||
        today.size >= EngineConfig.remindersPerDay) return null
    val trainingAt = settings.trainingTime ?: facts.scheduledTime
    fun eligible(kind: ReminderKind) = kind in settings.enabled && kind !in today
    fun weekly(kind: ReminderKind) = sent.none { it.second == kind && it.first > date.minusWeeks(1) }
    return listOf(ReminderKind.MISSED, ReminderKind.WEEK_AT_RISK, ReminderKind.TRAINING_DAY,
        ReminderKind.PHOTO, ReminderKind.BACKUP).firstOrNull { kind ->
        eligible(kind) && when (kind) {
            ReminderKind.MISSED -> facts.missedToday && time >= EngineConfig.missedEvening
            ReminderKind.WEEK_AT_RISK -> WeekReason.AT_RISK in week.reasons && time >= trainingAt
            ReminderKind.TRAINING_DAY -> week.pendingSession != null && facts.trainingDay && time >= trainingAt
            ReminderKind.PHOTO -> facts.photoDue && weekly(kind) && time >= trainingAt
            ReminderKind.BACKUP -> facts.backupDue && weekly(kind) && time >= trainingAt
        }
    }
}
