package tech.levian.body.engine

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import tech.levian.body.model.*

data class ReminderFacts(val week: WeekStatus, val trainingDay: Boolean, val trained: Boolean, val running: Boolean,
    val gateOpen: Boolean, val scheduledTime: LocalTime, val missedOn: LocalDate?, val photoDue: Boolean,
    val backupDue: Boolean)

fun ReminderSettings.isQuiet(time: LocalTime) = when {
    quietStart == quietEnd -> false
    quietStart < quietEnd -> time >= quietStart && time < quietEnd
    else -> time >= quietStart || time < quietEnd
}

/** First eligible local delivery, anchored to the scheduled workout date even when grace crosses midnight. */
fun missedReminderAt(day: LocalDate, training: LocalTime, settings: ReminderSettings, zone: ZoneId): ZonedDateTime {
    val due = maxOf(day.atTime(training).atZone(zone).plus(EngineConfig.missedDayGrace),
        day.atTime(EngineConfig.missedEvening).atZone(zone))
    if (!settings.isQuiet(due.toLocalTime())) return due
    val endDate = if (due.toLocalTime() >= settings.quietEnd) due.toLocalDate().plusDays(1) else due.toLocalDate()
    return endDate.atTime(settings.quietEnd).atZone(zone)
}

data class ReminderReceipt(val date: LocalDate, val kind: ReminderKind, val missedOn: LocalDate? = null) {
    init { require((kind == ReminderKind.MISSED) == (missedOn != null) && (missedOn == null || missedOn <= date)) }
}

fun reminderDue(settings: ReminderSettings, time: LocalTime, facts: ReminderFacts,
    sent: List<ReminderReceipt>): ReminderKind? {
    val week = facts.week
    val date = week.asOf
    val today = sent.filter { it.date == date }.map { it.kind }
    if (!facts.gateOpen || facts.running || facts.trained || week.pausedUntil != null || settings.isQuiet(time) ||
        today.size >= EngineConfig.remindersPerDay) return null
    val trainingAt = settings.trainingTime ?: facts.scheduledTime
    fun eligible(kind: ReminderKind) = kind in settings.enabled && (kind == ReminderKind.MISSED || kind !in today)
    fun weekly(kind: ReminderKind) = sent.none { it.kind == kind && it.date > date.minusWeeks(1) }
    return listOf(ReminderKind.MISSED, ReminderKind.WEEK_AT_RISK, ReminderKind.TRAINING_DAY,
        ReminderKind.PHOTO, ReminderKind.BACKUP).firstOrNull { kind ->
        eligible(kind) && when (kind) {
            ReminderKind.MISSED -> facts.missedOn != null && sent.none { it.missedOn == facts.missedOn }
            ReminderKind.WEEK_AT_RISK -> WeekReason.AT_RISK in week.reasons && time >= trainingAt
            ReminderKind.TRAINING_DAY -> week.pendingSession != null && facts.trainingDay && time >= trainingAt
            ReminderKind.PHOTO -> facts.photoDue && weekly(kind) && time >= trainingAt
            ReminderKind.BACKUP -> facts.backupDue && weekly(kind) && time >= trainingAt
        }
    }
}
