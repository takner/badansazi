package tech.levian.body.platform

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.di.GymApplication

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class RestControlsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun startWorkout() = runBlocking {
        val application = compose.activity.application as GymApplication
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        compose.runOnUiThread { application.restDelivery.checkNotifications() }
        val app = application.dependencies.await()
        startTestWorkout(app)
        compose.waitUntil(timeoutMillis = 5000) { compose.onAllNodesWithText("فعال کردن اعلان تایمر").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun activeSessionWithNotificationPermissionDenied() {
        startWorkout()
        compose.onNodeWithText("فعال کردن اعلان تایمر").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/rest-permission.png")
    }

    @Test @Config(qualifiers = "+night", fontScale = 1.3f)
    fun independentFeedbackChoicesAtLargeFont() {
        startWorkout()
        compose.onNodeWithText("تنظیمات استراحت").performClick()
        compose.onNodeWithText("صدای پایان استراحت").assertIsDisplayed()
        compose.onNodeWithText("لرزش پایان استراحت").assertIsDisplayed()
        compose.onNode(isDialog()).captureRoboImage("src/test/screenshots/rest-feedback-dark-large.png")
    }
}
