package tech.levian.body.platform

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import tech.levian.body.contract.RestTimer
import tech.levian.body.model.TimerState

internal enum class RestAvailability { AVAILABLE, NOTIFICATIONS_DISABLED, START_RESTRICTED }

/** The activity and the started service share one observer and one completion signal. */
internal class RestDelivery(
    private val context: Context,
    private val timer: suspend () -> RestTimer,
    private val playFeedback: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refresh = MutableStateFlow(0L)
    private var observer: Job? = null
    private var visible = false
    private var requested = false
    private var service: RestTimerService? = null
    private var state: TimerState? = null
    private val available = MutableStateFlow(RestAvailability.NOTIFICATIONS_DISABLED)
    val availability = available.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observe() {
        if (observer == null) observer = scope.launch {
            val stored = timer()
            refresh.flatMapLatest { stored.state }.collect(::changed)
        }
    }

    fun setVisible(value: Boolean) {
        visible = value
        if (value) {
            checkNotifications()
            observe()
            refreshDeadline()
        }
        reconcile()
    }

    fun checkNotifications() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val granted = android.os.Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val enabled = granted && manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(RestTimerService.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        available.value = if (enabled) RestAvailability.AVAILABLE else RestAvailability.NOTIFICATIONS_DISABLED
        reconcile()
    }

    /** A wakeup or time change re-reads Room. A canceled alarm cannot finish a newer rest. */
    fun refreshDeadline() { refresh.value++ }

    /** Keep the wakeup callback alive through the Room read and feedback, even with the display off. */
    suspend fun onWakeup(instance: RestTimerService) = withContext(Dispatchers.Main.immediate) {
        if (service !== instance) return@withContext
        val previous = state
        val persisted = timer().state.first()
        if (service === instance && previous == state) {
            instance.alarmDelivered()
            changed(persisted)
        }
    }

    private fun changed(next: TimerState) {
        val previous = state
        state = next
        if (previous is TimerState.Running && next is TimerState.Finished &&
            (visible || (service != null && available.value == RestAvailability.AVAILABLE))) playFeedback()
        reconcile()
    }

    private fun reconcile() {
        val running = state as? TimerState.Running
        val attached = service
        if (state == null) return
        if (running == null || available.value != RestAvailability.AVAILABLE) {
            attached?.finishService()
            return
        }
        if (attached != null) {
            attached.show(running)
        } else if (visible && !requested) {
            requested = true
            try {
                context.startForegroundService(Intent(context, RestTimerService::class.java))
            } catch (_: IllegalStateException) {
                startDenied()
            } catch (_: SecurityException) {
                startDenied()
            }
        }
    }

    private fun startDenied() {
        requested = false
        available.value = RestAvailability.START_RESTRICTED
    }

    fun attach(instance: RestTimerService) {
        requested = false
        service = instance
        observe()
        checkNotifications()
        refreshDeadline()
    }

    fun detach(instance: RestTimerService) {
        if (service === instance) service = null
    }

    fun promotionDenied(instance: RestTimerService) {
        detach(instance)
        startDenied()
    }
}
