package tech.levian.body.di

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import tech.levian.body.contract.AppContainer
import tech.levian.body.platform.rememberRestAlerts

@Composable
fun FoundationHost(content: @Composable (AppContainer) -> Unit) {
    val application = LocalContext.current.applicationContext as GymApplication
    val real by produceState<AppContainer?>(null, application) { value = application.dependencies.await() }
    val alerts = rememberRestAlerts(application)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        real?.let { app ->
            val reminders = tech.levian.body.platform.withReminderPermission(app.reminders)
            BuildDependencies(remember(app, alerts, reminders) { app.copy(restAlerts = alerts, reminders = reminders) }, content)
        }
    }
}
