package tech.levian.body.platform

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import tech.levian.body.contract.RestAlerts
import tech.levian.body.di.GymApplication

@Composable
internal fun rememberRestAlerts(application: GymApplication): RestAlerts {
    val delivery = application.restDelivery
    val feedback = application.restFeedback
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        delivery.checkNotifications()
    }
    return remember(application, request) {
        object : RestAlerts {
            override val availability = delivery.availability
            override val settings = feedback.choices
            override fun setSound(enabled: Boolean) { feedback.sound = enabled }
            override fun setVibration(enabled: Boolean) { feedback.vibration = enabled }
            override fun enableNotifications() {
                if (Build.VERSION.SDK_INT >= 33 && application.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED && !feedback.askedForNotifications) {
                    feedback.askedForNotifications = true
                    request.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, application.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        application.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        delivery.checkNotifications()
                    } catch (_: SecurityException) {
                        delivery.checkNotifications()
                    }
                }
            }
        }
    }
}
