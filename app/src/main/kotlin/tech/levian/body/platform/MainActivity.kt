package tech.levian.body.platform

import android.os.Bundle
import android.content.Intent
import android.view.View
import androidx.compose.runtime.mutableStateOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.Modifier
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tech.levian.body.di.FoundationHost
import tech.levian.body.di.GymApplication
import tech.levian.body.ui.AppEntry
import tech.levian.body.ui.AppRoute
import tech.levian.body.ui.AppRoutes
import tech.levian.body.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val pendingEntry = mutableStateOf<AppEntry?>(null)

    private fun readEntry(extras: Bundle?) {
        val id = extras?.getLong(ACTIVE_SESSION_ENTRY)?.takeIf { it > 0 }
        val route = AppRoute.fromWireName(extras?.getString(AppRoutes.EXTRA_ROUTE))
            ?: id?.let { AppRoute.SHORT_SESSION } ?: return
        pendingEntry.value = AppEntry(route, id)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingEntry.value?.let { entry ->
            outState.putString(AppRoutes.EXTRA_ROUTE, entry.route.wireName)
            entry.requestedActiveSessionId?.let { outState.putLong(ACTIVE_SESSION_ENTRY, it) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readEntry(intent.extras)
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
        // Recents may relaunch the original notification intent without a saved bundle.
        if (savedInstanceState != null) readEntry(savedInstanceState)
        else if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) readEntry(intent.extras)
        enableEdgeToEdge()
        // Constrain the host itself so scrolling controls and their touch targets end above system navigation.
        val host = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(host) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContent {
            Box(Modifier.consumeWindowInsets(WindowInsets.navigationBars)) {
                FoundationHost { dependencies ->
                    AppRoot(dependencies, entry = pendingEntry.value, onEntryConsumed = { consumed ->
                        if (pendingEntry.value === consumed) pendingEntry.value = null
                    })
                }
            }
        }
    }
}
