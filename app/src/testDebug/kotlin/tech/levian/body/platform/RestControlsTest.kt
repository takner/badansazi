package tech.levian.body.platform

import android.Manifest
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.activity.compose.setContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tech.levian.body.contract.*
import tech.levian.body.di.GymApplication

@RunWith(RobolectricTestRunner::class)
@Config(application = OfflineGymApplication::class, sdk = [35])
class RestControlsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun alertsExposePermissionAndIndependentFeedbackChoices() {
        val application = RuntimeEnvironment.getApplication() as GymApplication
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        lateinit var alerts: RestAlerts
        compose.runOnUiThread { compose.activity.setContent {
            val current = rememberRestAlerts(application)
            SideEffect { alerts = current }
        } }
        compose.runOnIdle {
            application.restDelivery.checkNotifications()
            alerts.setSound(false)
            alerts.setVibration(true)
            runBlocking {
                assertEquals(RestAvailability.NOTIFICATIONS_DISABLED, alerts.availability.first())
                assertEquals(FeedbackSettings(false, true), alerts.settings.first())
            }
        }
    }
}
