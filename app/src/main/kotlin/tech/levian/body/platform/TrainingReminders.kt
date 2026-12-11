package tech.levian.body.platform

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import androidx.lifecycle.lifecycleScope
import tech.levian.body.ui.format.labelRes
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.data.ReminderDelivery
import tech.levian.body.data.ReminderMessage
import tech.levian.body.di.GymApplication
import tech.levian.body.model.*

internal const val ACTIVE_SESSION_ENTRY = "tech.levian.body.ACTIVE_SESSION_ENTRY"
private const val ALARM = "tech.levian.body.REMINDER_CHECK"
private const val MOVE = "tech.levian.body.REMINDER_MOVE"
private const val CHANNEL = "training_reminders"
private const val NOTICE = 930
private val fa = Locale.forLanguageTag("fa-IR")

internal class TrainingReminders(private val app: GymApplication,
    private val dependencies: suspend () -> AppContainer = { app.dependencies.await() }) {
    private val lock = Mutex()
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    private fun alarm() = PendingIntent.getBroadcast(app, NOTICE,
        Intent(app, ReminderReceiver::class.java).setAction(ALARM), flags)

    fun observe(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            val delivery = dependencies().reminders as ReminderDelivery
            var previous: ReminderSettings? = null
            delivery.scheduleChanges.collect { state -> lock.withLock {
                if (state.suppressed || previous != state.settings) notifications.cancel(NOTICE)
                previous = state.settings
                schedule(state.nextCheck)
            } }
        }
    }

    private fun schedule(at: java.time.Instant?) {
        if (at == null) alarms.cancel(alarm())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), alarm())
    }

    suspend fun receive(intent: Intent) = lock.withLock {
        val gym = dependencies()
        val delivery = gym.reminders as ReminderDelivery
        delivery.refreshPermission()
        if (intent.action == MOVE) {
            val date = intent.localDate("date")
            val target = intent.localDate("move")
            val kind = intent.reminderKind()
            if (date != null && target != null && kind != null) delivery.act(date, intent.getIntExtra("done", -1), kind, target)
            notifications.cancel(NOTICE)
        } else {
            if (delivery.schedule().suppressed) notifications.cancel(NOTICE)
            else delivery.claim()?.let(::show)
        }
        schedule(delivery.schedule().nextCheck)
    }

    @SuppressLint("MissingPermission") // claim checks the OS setting before recording this delivery.
    private fun show(message: ReminderMessage) {
        notifications.createNotificationChannel(NotificationChannel(CHANNEL,
            app.getString(R.string.gym_reminder), NotificationManager.IMPORTANCE_DEFAULT))
        fun builder() = Notification.Builder(app, CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(app.getString(R.string.gym_reminder)).setAutoCancel(true)
        val notice = builder().setContentIntent(PendingIntent.getActivity(app, NOTICE,
            Intent(app, MainActivity::class.java), flags))
        val text = reminderText(app, message)
        notice.setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        if (message.detail) notice.setVisibility(Notification.VISIBILITY_PUBLIC)
        else notice.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(builder()
            .setContentText(app.getString(R.string.gym_reminder_public)).build())
        if (message.kind in setOf(ReminderKind.TRAINING_DAY, ReminderKind.MISSED, ReminderKind.WEEK_AT_RISK)) {
            fun token(intent: Intent) = intent.putExtra("kind", message.kind.name).putExtra("date", message.week.asOf.toString()).putExtra("done", message.week.done)
            notice.addAction(Notification.Action.Builder(null, app.getString(R.string.gym_reminder_short),
                PendingIntent.getActivity(app, NOTICE + 1, token(Intent(app, ShortWorkoutActivity::class.java)), flags)).build())
            message.moveTo?.let { target ->
                val intent = token(Intent(app, ReminderReceiver::class.java).setAction(MOVE)).putExtra("move", target.toString())
                val label = app.getString(R.string.gym_reminder_move, target.dayOfWeek.getDisplayName(TextStyle.FULL, fa))
                notice.addAction(Notification.Action.Builder(null, label, PendingIntent.getBroadcast(app, NOTICE + 2, intent, flags)).build())
            }
        }
        notifications.notify(NOTICE, notice.build())
    }
}

internal fun reminderText(context: Context, message: ReminderMessage): String {
    fun number(i: Int) = java.text.NumberFormat.getIntegerInstance(fa).format(i)
    val week = message.week
    val lead = when (message.kind) {
        ReminderKind.TRAINING_DAY -> R.string.gym_reminder_training
        ReminderKind.MISSED -> R.string.gym_reminder_missed
        ReminderKind.WEEK_AT_RISK -> R.string.gym_reminder_risk
        ReminderKind.PHOTO -> return context.getString(R.string.gym_reminder_photo)
        ReminderKind.BACKUP -> return context.getString(R.string.gym_reminder_backup)
    }
    return buildList {
        add(context.getString(lead))
        add(context.getString(R.string.gym_reminder_progress, number(week.done), number(week.required), number(week.daysLeft)))
        week.pendingSession?.let { add(context.getString(R.string.gym_reminder_next, context.getString(it.labelRes()))) }
        if (message.kind == ReminderKind.MISSED) {
            week.debt.filterValues { it > 0 }.maxByOrNull { it.value }?.let { (muscle, sets) ->
                add(context.getString(R.string.gym_reminder_debt, context.getString(muscle.labelRes()), number(sets)))
            }
            add(context.getString(R.string.gym_reminder_streak, number(week.streakWeeks), number(week.shields)))
        }
    }.joinToString(" ")
}

private fun Intent.reminderKind() = ReminderKind.entries.find { it.name == getStringExtra("kind") }
private fun Intent.localDate(key: String) = getStringExtra(key)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as GymApplication
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { app.trainingReminders.receive(intent) } finally { pending.finish() }
        }
    }
}

/** Only an immutable notification PendingIntent can launch this private activity. */
class ShortWorkoutActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val gym = (application as GymApplication).dependencies.await()
            val date = intent.localDate("date")
            val kind = intent.reminderKind()
            val started = date != null && kind != null &&
                (gym.reminders as ReminderDelivery).act(date, intent.getIntExtra("done", -1), kind, null)
            val home = Intent(this@ShortWorkoutActivity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (started) gym.session.active.first()?.id?.let { home.putExtra(ACTIVE_SESSION_ENTRY, it) }
            startActivity(home)
            finish()
        }
    }
}
