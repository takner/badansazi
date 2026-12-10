package tech.levian.body.platform

import tech.levian.body.contract.RestAvailability

import android.Manifest
import android.app.*
import android.content.pm.ServiceInfo
import android.os.Looper
import android.os.VibratorManager
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowToneGenerator
import tech.levian.body.contract.RestTimer
import tech.levian.body.di.GymApplication
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RestServiceTest {
    private val app = RuntimeEnvironment.getApplication() as GymApplication
    private val notificationManager = app.getSystemService(NotificationManager::class.java)
    private val alarms = Shadows.shadowOf(app.getSystemService(AlarmManager::class.java))
    private val running = TimerState.Running(TimerKind.CLUSTER_INTRA, Instant.now().plusSeconds(20), Instant.now())
    private val source = object : RestTimer {
        override val state = MutableStateFlow<TimerState>(TimerState.Idle)
        override suspend fun adjust(seconds: Int) {}
        override suspend fun skip() { state.value = TimerState.Idle }
    }
    private var signals = 0
    private val delivery = RestDelivery(app, { source }) { signals++ }
    private fun drain() = Shadows.shadowOf(Looper.getMainLooper()).idle()
    private fun grant() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Shadows.shadowOf(notificationManager).setNotificationsEnabled(true)
    }

    @Test fun deniedPermissionKeepsInAppSignalAndSkipsBackgroundService() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        delivery.setVisible(true)
        source.state.value = running
        drain()
        assertEquals(RestAvailability.NOTIFICATIONS_DISABLED, delivery.availability.value)
        assertNull(Shadows.shadowOf(app).nextStartedService)
        source.state.value = TimerState.Finished(running.kind)
        drain()
        assertEquals(1, signals)
        delivery.refreshDeadline()
        drain()
        assertEquals(1, signals)
        source.state.value = running
        drain()
        delivery.setVisible(false)
        source.state.value = TimerState.Finished(running.kind)
        drain()
        assertEquals(1, signals)
    }

    @Test fun reopeningWithLiveDeadlineRequestsServiceAndExpiredDeadlineIsSilent() {
        grant()
        source.state.value = TimerState.Finished(TimerKind.REST)
        delivery.setVisible(true)
        drain()
        assertNull(Shadows.shadowOf(app).nextStartedService)
        assertEquals(0, signals)
        source.state.value = running
        drain()
        assertEquals(RestTimerService::class.java.name, Shadows.shadowOf(app).nextStartedService.component!!.className)
        source.state.value = TimerState.Idle
        drain()
        assertEquals(0, signals)
    }

    @Test fun committedSetStartsAServiceAndAdjustedDeadlineSignalsWithActivityStopped() {
        grant()
        val gym = runBlocking { app.dependencies.await() }
        app.restDelivery.setVisible(true)
        runBlocking {
            startTestWorkout(gym)
            val point = requireNotNull(gym.session.active.first()?.position)
            assertEquals(LogResult.Saved(point), gym.session.logWarmup(point, 10000, 8))
        }
        // Robolectric records the request. Deliver it to the same service Android would start.
        awaitCondition { Shadows.shadowOf(app).peekNextStartedService()?.component?.className == RestTimerService::class.java.name }
        val controller = Robolectric.buildService(RestTimerService::class.java).create()
        val service = controller.get()
        service.onStartCommand(Shadows.shadowOf(app).nextStartedService, 0, 1)
        val deadline = (runBlocking { gym.timer.state.first() } as TimerState.Running).endsAt
        awaitCondition { alarms.scheduledAlarms.any { it.tag == "workout-rest" && it.triggerAtMs == deadline.toEpochMilli() } }
        app.restDelivery.setVisible(false)
        runBlocking { gym.timer.adjust(-90) }
        awaitCondition { Shadows.shadowOf(service).isStoppedBySelf }
        assertEquals(1, ShadowToneGenerator.getPlayedTones().size)
        assertTrue(alarms.scheduledAlarms.none { it.tag == "workout-rest" })
        assertEquals(1, runBlocking { gym.session.active.first() }!!.records.size)
        controller.destroy()
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val limit = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < limit) {
            drain()
            Thread.sleep(5)
        }
        assertTrue(condition())
    }

    @Test fun foregroundNotificationAndWakeupFollowOnlyTheLatestDeadline() {
        grant()
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val controller = Robolectric.buildService(RestTimerService::class.java).create()
        val service = controller.get()
        service.onStartCommand(null, 0, 1)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.foregroundServiceType)
        service.show(running)
        val extended = running.copy(endsAt = running.endsAt.plusSeconds(30))
        service.show(extended)
        val alarm = alarms.scheduledAlarms.single { it.tag == "workout-rest" }
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
        assertEquals(extended.endsAt.toEpochMilli(), alarm.triggerAtMs)
        assertEquals(ShadowAlarmManager.WINDOW_EXACT, alarm.windowLengthMs)
        val notification = Shadows.shadowOf(notificationManager).getNotification(RestTimerService.NOTIFICATION)
        assertEquals(extended.endsAt.toEpochMilli(), notification.`when`)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        service.finishService()
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
        assertTrue(alarms.scheduledAlarms.none { it.tag == "workout-rest" })
        controller.destroy()
    }

    @Test @Config(sdk = [33])
    fun olderAndroidWithoutExactAccessUsesAnInexactWakeup() {
        grant()
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val controller = Robolectric.buildService(RestTimerService::class.java).create()
        controller.get().show(running)
        val wakeup = alarms.scheduledAlarms.single { it.tag == "workout-rest" }
        assertNotEquals(ShadowAlarmManager.WINDOW_EXACT, wakeup.windowLengthMs)
        controller.destroy()
    }

    @Test fun soundAndVibrationCanBeMutedIndependentlyAndPersist() {
        val feedback = RestFeedback(app)
        val vibrator = app.getSystemService(VibratorManager::class.java).defaultVibrator
        feedback.vibration = false
        feedback.sound = true
        RestFeedback(app).play()
        assertEquals(1, ShadowToneGenerator.getPlayedTones().size)
        assertFalse(Shadows.shadowOf(vibrator).isVibrating)
        feedback.sound = false
        feedback.vibration = true
        RestFeedback(app).play()
        assertEquals(1, ShadowToneGenerator.getPlayedTones().size)
        assertTrue(Shadows.shadowOf(vibrator).isVibrating)
    }
}
