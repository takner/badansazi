package tech.levian.body.platform

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import kotlinx.coroutines.runBlocking
import tech.levian.body.R
import tech.levian.body.di.GymApplication
import tech.levian.body.model.TimerState

class RestTimerService : Service() {
    internal companion object {
        const val CHANNEL = "workout_rest"
        const val NOTIFICATION = 101
    }
    private val delivery get() = (application as GymApplication).restDelivery
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val alarmThread = HandlerThread("rest-deadline")
    private lateinit var alarmHandler: Handler
    private val wakeup = AlarmManager.OnAlarmListener {
        // This callback runs on alarmThread. Complete delivery before Android releases its wakeup.
        runBlocking { delivery.onWakeup(this@RestTimerService) }
    }
    private var displayed: TimerState.Running? = null
    private val timeChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = delivery.refreshDeadline()
    }

    override fun onCreate() {
        super.onCreate()
        alarmThread.start()
        alarmHandler = Handler(alarmThread.looper)
        val channel = NotificationChannel(CHANNEL, getString(R.string.timer_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setSound(null, null)
        channel.enableVibration(false)
        manager.createNotificationChannel(channel)
        // TIME_SET is a protected system broadcast.
        registerReceiver(timeChanges, IntentFilter(Intent.ACTION_TIME_CHANGED))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notification(displayed)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION, notification)
            }
        } catch (_: IllegalStateException) {
            delivery.promotionDenied(this)
            finishService()
            return START_NOT_STICKY
        } catch (_: SecurityException) {
            delivery.promotionDenied(this)
            finishService()
            return START_NOT_STICKY
        }
        delivery.attach(this)
        return START_NOT_STICKY
    }

    private fun notification(rest: TimerState.Running?): Notification {
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setLocalOnly(true)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.timer_channel))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .apply {
                if (rest != null) {
                    setWhen(rest.endsAt.toEpochMilli())
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                    setShowWhen(true)
                }
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }.build()
    }

    internal fun alarmDelivered() { displayed = null }

    internal fun show(rest: TimerState.Running) {
        if (rest == displayed) return
        displayed = rest
        try {
            manager.notify(NOTIFICATION, notification(rest))
        } catch (_: SecurityException) {
            delivery.promotionDenied(this)
            finishService()
            return
        }
        alarms.cancel(wakeup)
        val end = rest.endsAt.toEpochMilli()
        // Android 12/13 restrict the listener overload too. The service's deadline observer
        // also runs on these versions when the OS defers the inexact wakeup.
        if (Build.VERSION.SDK_INT < 31 || Build.VERSION.SDK_INT >= 34 || alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExact(AlarmManager.RTC_WAKEUP, end, "workout-rest", wakeup, alarmHandler)
                return
            } catch (_: SecurityException) {
                // Exact access may change between the capability check and scheduling.
            }
        }
        alarms.set(AlarmManager.RTC_WAKEUP, end, "workout-rest", wakeup, alarmHandler)
    }

    internal fun finishService() {
        delivery.detach(this)
        displayed = null
        alarms.cancel(wakeup)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        delivery.detach(this)
        alarms.cancel(wakeup)
        alarmThread.quitSafely()
        unregisterReceiver(timeChanges)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?) = null
}
