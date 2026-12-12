package tech.levian.body.platform

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import androidx.lifecycle.lifecycleScope
import tech.levian.body.ui.AppRoutes
import tech.levian.body.ui.format.reminderText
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
                if (state.suppressed || previous != null && previous != state.settings) notifications.cancel(NOTICE)
                previous = state.settings
                // Reopening the app must not replace a late alarm before its miss has been checked.
                if (!state.suppressed && ReminderKind.MISSED in state.settings.enabled)
                    delivery.claim(missedOnly = true)?.let(::show)
                schedule(delivery.schedule().nextCheck)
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
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED)
            delivery.clockChanged()
        if (intent.action == MOVE) {
            val date = intent.localDate("date")
            val target = intent.localDate("move")
            val kind = intent.reminderKind()
            if (date != null && target != null && kind != null &&
                delivery.act(date, intent.getIntExtra("done", -1), kind, intent.localDate("movedFrom"), target)) {
                notifications.cancel(NOTICE)
            }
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
            .setLocalOnly(true)
            .setContentTitle(app.getString(R.string.gym_reminder)).setAutoCancel(true)
        val notice = builder().setContentIntent(reminderBodyIntent(app, message.kind))
        val text = reminderText(app, message)
        notice.setContentText(if (message.missed != null) text.substringBefore('.') + "." else text).setStyle(Notification.BigTextStyle().bigText(text))
        if (message.detail) notice.setVisibility(Notification.VISIBILITY_PUBLIC)
        else notice.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(builder()
            .setContentText(app.getString(R.string.gym_reminder_public)).build())
        if (message.missed?.closedWeek == null && message.kind in setOf(ReminderKind.TRAINING_DAY, ReminderKind.MISSED, ReminderKind.WEEK_AT_RISK)) {
            fun token(intent: Intent): Intent {
                val week = message.week
                // Extras are excluded from PendingIntent identity. Keep older taps tied to their own workout.
                val occurrence = android.net.Uri.Builder().scheme("badansazi").authority("reminder")
                    .appendPath(message.kind.name).appendPath(week.asOf.toString()).appendPath(week.done.toString())
                    .appendPath(week.movedTo?.toString().orEmpty()).appendPath(message.missed?.date?.toString().orEmpty())
                    .build()
                return intent.setData(occurrence).putExtra("kind", message.kind.name)
                    .putExtra("date", week.asOf.toString()).putExtra("done", week.done)
                    .putExtra("movedFrom", week.movedTo?.toString())
            }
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

internal fun reminderBodyIntent(context: Context, kind: ReminderKind): PendingIntent {
    val route = when (kind) {
        ReminderKind.PHOTO -> AppRoutes.PHOTOS
        ReminderKind.BACKUP -> AppRoutes.BACKUP
        ReminderKind.MISSED, ReminderKind.TRAINING_DAY, ReminderKind.WEEK_AT_RISK -> AppRoutes.HOME
    }
    val intent = Intent(context, MainActivity::class.java).putExtra(AppRoutes.EXTRA_ROUTE, route)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(context, NOTICE + kind.ordinal, intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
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
                (gym.reminders as ReminderDelivery).act(date, intent.getIntExtra("done", -1), kind, intent.localDate("movedFrom"), null)
            val home = Intent(this@ShortWorkoutActivity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val id = if (started) gym.session.active.first()?.id else null
            home.putExtra(AppRoutes.EXTRA_ROUTE, if (id != null) AppRoutes.SHORT_SESSION else AppRoutes.HOME)
            if (id != null) home.putExtra(ACTIVE_SESSION_ENTRY, id)
            startActivity(home)
            finish()
        }
    }
}
