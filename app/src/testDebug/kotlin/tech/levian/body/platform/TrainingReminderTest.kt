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
import tech.levian.body.ui.AppRoutes
import tech.levian.body.ui.format.reminderText
import tech.levian.body.R
import tech.levian.body.data.*
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(application = OfflineGymApplication::class, sdk = [35])
class TrainingReminderTest {
    @Test fun eachReminderBodyKeepsItsDestinationEvenAfterAnotherIsPosted() {
        val app = RuntimeEnvironment.getApplication()
        val routes = mapOf(ReminderKind.TRAINING_DAY to AppRoutes.HOME, ReminderKind.MISSED to AppRoutes.HOME,
            ReminderKind.WEEK_AT_RISK to AppRoutes.HOME, ReminderKind.PHOTO to AppRoutes.PHOTOS,
            ReminderKind.BACKUP to AppRoutes.BACKUP)
        val pending = ReminderKind.entries.associateWith { reminderBodyIntent(app, it) }
        for ((kind, tap) in pending) {
            tap.send()
            val intent = Shadows.shadowOf(app).nextStartedActivity
            assertEquals(MainActivity::class.java.name, intent.component!!.className)
            assertEquals(routes.getValue(kind), intent.getStringExtra(AppRoutes.EXTRA_ROUTE))
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        }
    }

    @Test fun allThreeCollapsedLeadsUseTheLargestDebtAndOnlyActualStreaks() {
        val app = RuntimeEnvironment.getApplication()
        val leads = mutableSetOf<String>()
        repeat(3) { index ->
            val missed = LocalDate.parse("2026-12-13").plusDays(index.toLong())
            val week = WeekStatus(1,4,3,5,1,mapOf(Muscle.BACK to 2, Muscle.QUADS to 13),
                null,listOf(WeekReason.AT_RISK),SessionType.LOWER_A,null,missed.plusDays(1))
            fun text(status: WeekStatus, needed: Int) = reminderText(app,ReminderMessage(ReminderKind.MISSED,
                status,false,null,MissedNotice(missed,null),needed))
            val full = text(week,2)
            val lead = full.substringBefore('.')
            assertTrue(lead.contains("دیروز") && lead.contains("پایین‌تنه") && lead.contains("۱۳ ست چهارسر"))
            assertTrue(full.contains("با ۲ جلسه") && full.contains("۵ هفته‌ای"))
            leads.add(lead)
            val plain = text(week.copy(debt=emptyMap(),streakWeeks=0),0)
            assertFalse(plain.contains("ست ") || plain.contains("زنجیره"))
        }
        assertEquals(3,leads.size)
    }
    @Test fun bootAfterFridayQuietHoursReportsTheOldWeekWithoutWorkoutActions() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as OfflineGymApplication
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifications = app.getSystemService(NotificationManager::class.java)
        Shadows.shadowOf(notifications).setNotificationsEnabled(true)
        val saturday = Clock.fixed(Instant.parse("2026-12-19T08:17:00Z"),ZoneOffset.UTC)
        val setup = openGym(app,Clock.offset(saturday,Duration.ofDays(-11)))
        startTestWorkout(setup)
        setup.session.finish()
        setup.onboarding.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.FRIDAY),LocalTime.of(20,0),true))
        setup.reminders.save(ReminderSettings(setOf(ReminderKind.MISSED)))
        val gym = openGym(app,saturday)
        TrainingReminders(app) { gym }.receive(Intent(Intent.ACTION_BOOT_COMPLETED))
        val posted = notifications.activeNotifications.single().notification
        assertEquals("هفتهٔ پیش با ۰ جلسه از ۱ جلسه بسته شد.",posted.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertTrue(posted.actions.isNullOrEmpty())
    }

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
        assertTrue(notification.flags and Notification.FLAG_LOCAL_ONLY != 0)
        assertTrue(notification.publicVersion.flags and Notification.FLAG_LOCAL_ONLY != 0)
        assertEquals(Notification.VISIBILITY_PRIVATE,notification.visibility)
        assertEquals(app.getString(R.string.gym_reminder_public),notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertTrue(notification.publicVersion.actions.isNullOrEmpty())
        assertEquals(2,notification.actions.size)
        val week = requireNotNull(gym.streak.week.first())
        val actual = notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        fun fa(n: Int) = java.text.NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("fa-IR")).format(n)
        assertTrue(actual.contains(app.getString(R.string.gym_days_through_friday,fa(week.daysLeft))))
        assertEquals(week.streakWeeks > 0, actual.contains("زنجیره"))
        val collapsed = notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertEquals(actual.substringBefore('.') + ".",collapsed)
        assertTrue(collapsed.contains("امروز"))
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
