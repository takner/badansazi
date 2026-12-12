package tech.levian.body.ui.format

import android.content.Context
import java.time.format.TextStyle
import java.util.Locale
import tech.levian.body.R
import tech.levian.body.model.ReminderKind
import tech.levian.body.model.ReminderMessage

private val fa = Locale.forLanguageTag("fa-IR")

internal fun Context.daysThroughFridayText(days: Int) =
    getString(R.string.gym_days_through_friday, formatPersianInt(days))

internal fun reminderText(context: Context, message: ReminderMessage): String {
    fun number(i: Int) = java.text.NumberFormat.getIntegerInstance(fa).format(i)
    val week = message.week
    val missed = message.missed
    if (missed != null) {
        missed.closedWeek?.let { return context.getString(R.string.gym_missed_closed, number(it.done), number(it.required)) }
        val session = context.getString(requireNotNull(week.pendingSession).labelRes())
        val whenFa = when (missed.date) {
            week.asOf -> context.getString(R.string.gym_missed_today)
            week.asOf.minusDays(1) -> context.getString(R.string.gym_missed_yesterday)
            else -> missed.date.dayOfWeek.getDisplayName(TextStyle.FULL, fa)
        }
        val largest = week.debt.filterValues { it > 0 }.entries.sortedBy { it.key.ordinal }.maxByOrNull { it.value }
        val variant = Math.floorMod(missed.date.toEpochDay(), 3L).toInt()
        val lead = if (largest == null) {
            val titles = listOf(R.string.gym_missed_session_a, R.string.gym_missed_session_b, R.string.gym_missed_session_c)
            context.getString(titles[variant], session, whenFa)
        } else {
            val titles = listOf(R.string.gym_missed_loss_a, R.string.gym_missed_loss_b, R.string.gym_missed_loss_c)
            context.getString(titles[variant], session, whenFa, number(largest.value), context.getString(largest.key.labelRes()))
        }
        return buildList {
            add(lead)
            add(context.daysThroughFridayText(week.daysLeft))
            if (message.sessionsToSaveStreak > 0) add(context.getString(R.string.gym_missed_save,
                number(message.sessionsToSaveStreak), number(week.streakWeeks)))
            else if (week.streakWeeks > 0) add(context.getString(R.string.gym_missed_alive, number(week.streakWeeks)))
        }.joinToString(" ")
    }
    val lead = when (message.kind) {
        ReminderKind.TRAINING_DAY -> context.getString(R.string.gym_reminder_training)
        ReminderKind.MISSED -> error("A missed reminder requires an occurrence")
        ReminderKind.WEEK_AT_RISK -> if (message.sessionsToSaveStreak > 0) context.getString(R.string.gym_missed_save,
            number(message.sessionsToSaveStreak), number(week.streakWeeks))
            else context.getString(R.string.gym_reminder_risk, number(week.required - week.done))
        ReminderKind.PHOTO -> return context.getString(R.string.gym_reminder_photo)
        ReminderKind.BACKUP -> return context.getString(R.string.gym_reminder_backup)
    }
    return buildList {
        add(lead)
        add(context.getString(R.string.gym_reminder_progress, number(week.done), number(week.required)))
        add(context.daysThroughFridayText(week.daysLeft))
        week.pendingSession?.let { add(context.getString(R.string.gym_reminder_next, context.getString(it.labelRes()))) }
    }.joinToString(" ")
}
