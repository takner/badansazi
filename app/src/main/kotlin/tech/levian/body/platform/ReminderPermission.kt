package tech.levian.body.platform

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import tech.levian.body.contract.ReminderRepository
import tech.levian.body.data.ReminderDelivery
import tech.levian.body.model.*

@Composable
internal fun withReminderPermission(real: ReminderRepository): ReminderRepository {
    val delivery = real as ReminderDelivery
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { delivery.refreshPermission() }
    return remember(real, request) {
        object : ReminderRepository by real {
            override suspend fun save(settings: ReminderSettings): SaveResult {
                val newlyEnabled = settings.enabled - real.settings.first().enabled
                val result = real.save(settings)
                delivery.refreshPermission()
                if (result == SaveResult.SAVED && newlyEnabled.isNotEmpty() && Build.VERSION.SDK_INT >= 33 &&
                    real.permission.first() == false) withContext(Dispatchers.Main.immediate) {
                    request.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                return result
            }
        }
    }
}
