package tech.levian.body.platform

import android.Manifest
import android.app.*
import android.content.Intent
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import tech.levian.body.R
import tech.levian.body.data.*
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(application = OfflineGymApplication::class, sdk = [35])
class TrainingReminderTest {
    @Test fun alarmsRebuildPrivateNotificationFromRoomAndMoveThePendingSessionOnce() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as OfflineGymApplication
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val monday = LocalDate.parse("2026-12-14")
        val clock = Clock.fixed(monday.atTime(19,0).toInstant(ZoneOffset.UTC),ZoneOffset.UTC)
        val setup = openGym(app,Clock.offset(clock,Duration.ofDays(-3)))
        startTestWorkout(setup)
        setup.session.finish()
        val gym = openGym(app,clock)
        val reminders = TrainingReminders(app) { gym }
        val alarms = Shadows.shadowOf(app.getSystemService(AlarmManager::class.java))
        val notifications = app.getSystemService(NotificationManager::class.java)
        Shadows.shadowOf(notifications).setNotificationsEnabled(true)
        reminders.receive(Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        val prefs = ReminderSettings(setOf(ReminderKind.MISSED),LocalTime.NOON)
        gym.reminders.save(prefs)
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED)) {
            reminders.receive(Intent(action))
            assertEquals(1,alarms.scheduledAlarms.size)
            assertNotEquals(ShadowAlarmManager.WINDOW_EXACT,alarms.scheduledAlarms.single().windowLengthMs)
        }
        val notification = notifications.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE,notification.visibility)
        assertEquals(app.getString(R.string.gym_reminder_public),notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertTrue(notification.publicVersion.actions.isNullOrEmpty())
        assertEquals(2,notification.actions.size)
        val week = requireNotNull(gym.streak.week.first())
        val actual = notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        fun fa(n: Int) = java.text.NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("fa-IR")).format(n)
        assertTrue(actual.contains(app.getString(R.string.gym_reminder_progress,fa(week.done),fa(week.required),fa(week.daysLeft))))
        assertTrue(actual.contains(app.getString(R.string.gym_reminder_streak,fa(week.streakWeeks),fa(week.shields))))
        val debt = week.debt.maxBy { it.value }
        assertTrue(actual.contains(fa(debt.value)))
        val move = Shadows.shadowOf(notification.actions.last().actionIntent).savedIntent
        repeat(2) { reminders.receive(move) }
        assertEquals(monday.plusDays(1),gym.streak.week.first()!!.movedTo)
        assertEquals(week.done,gym.streak.week.first()!!.done)
        assertTrue(notifications.activeNotifications.isEmpty())
        gym.reminders.save(ReminderSettings())
        reminders.receive(Intent(Intent.ACTION_TIME_CHANGED))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
}
