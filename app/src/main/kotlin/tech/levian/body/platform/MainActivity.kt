package tech.levian.body.platform

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tech.levian.body.di.FoundationHost
import tech.levian.body.di.GymApplication
import tech.levian.body.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val requestedSession = mutableStateOf<Long?>(null)
    private fun readEntry(intent: Intent) {
        requestedSession.value = intent.getLongExtra(ACTIVE_SESSION_ENTRY, -1).takeIf { it > 0 }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readEntry(intent)
    }
    private val restDelivery get() = (application as GymApplication).restDelivery
    override fun onStart() {
        super.onStart()
        restDelivery.setVisible(true)
        lifecycleScope.launch(Dispatchers.IO) { (application as GymApplication).updates.onOpen() }
    }
    override fun onResume() {
        super.onResume()
        restDelivery.checkNotifications()
        lifecycleScope.launch {
            val gym = (application as GymApplication).dependencies.await()
            (gym.reminders as tech.levian.body.data.ReminderDelivery).refreshPermission()
        }
    }
    override fun onStop() {
        restDelivery.setVisible(false)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as GymApplication).trainingReminders.observe(lifecycleScope)
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        readEntry(intent)
        enableEdgeToEdge()
        setContent { FoundationHost { dependencies -> AppRoot(dependencies.copy(requestedActiveSessionId = requestedSession.value)) } }
    }
}
