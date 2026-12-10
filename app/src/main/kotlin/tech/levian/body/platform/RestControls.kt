package tech.levian.body.platform

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.di.GymApplication

/** Permission is requested in context, after the owner chooses to enable background alerts. */
@Composable
internal fun RestControls(application: GymApplication, app: AppContainer) {
    val session by app.session.active.collectAsState(initial = null)
    if (session == null) return
    val delivery = application.restDelivery
    val availability by delivery.availability.collectAsState()
    var settings by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        delivery.checkNotifications()
    }
    val prefs = application.restFeedback
    val button = Modifier.heightIn(min = 56.dp)
    if (availability == RestAvailability.START_RESTRICTED) Text(stringResource(R.string.timer_restricted))
    if (availability == RestAvailability.NOTIFICATIONS_DISABLED) {
        Text(stringResource(R.string.timer_in_app))
        TextButton(onClick = {
            if (Build.VERSION.SDK_INT >= 33 && application.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                    !prefs.askedForNotifications) {
                prefs.askedForNotifications = true
                request.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                application.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, application.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }, modifier = button) { Text(stringResource(R.string.timer_enable)) }
    }
    TextButton(onClick = { settings = true }, modifier = button) { Text(stringResource(R.string.timer_settings)) }
    if (settings) {
        var sound by remember { mutableStateOf(prefs.sound) }
        var vibrate by remember { mutableStateOf(prefs.vibration) }
        AlertDialog(onDismissRequest = { settings = false }, title = { Text(stringResource(R.string.timer_settings)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(sound, {
                            prefs.sound = it
                            sound = it
                        })
                        Text(stringResource(R.string.timer_sound))
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(vibrate, {
                            prefs.vibration = it
                            vibrate = it
                        })
                        Text(stringResource(R.string.timer_vibration))
                    }
                }
            },
            confirmButton = { TextButton({ settings = false }) { Text(stringResource(R.string.timer_done)) } })
    }
}
