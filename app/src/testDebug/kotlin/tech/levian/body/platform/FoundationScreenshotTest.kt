package tech.levian.body.platform

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Record with :app:recordRoborazziDebug and compare with :app:verifyRoborazziDebug. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = OfflineGymApplication::class, sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class FoundationScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun foundationInPersian() {
        compose.waitUntil(10_000L) { compose.onAllNodes(androidx.compose.ui.test.hasText("راه‌اندازی اولیه")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("انتخاب وضعیت آزمایشی").performClick()
        compose.onNodeWithText("بالاتنه الف").performClick()
        compose.onNodeWithText("بالاتنه الف").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/foundation.png")
    }

    @Test
    @Config(qualifiers = "+night", fontScale = 1.3f)
    fun interruptedSessionAtLargeFont() {
        compose.waitUntil(10_000L) { compose.onAllNodes(androidx.compose.ui.test.hasText("راه‌اندازی اولیه")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("انتخاب وضعیت آزمایشی").performClick()
        compose.onNodeWithText("جلسهٔ نیمه‌تمام").performClick()
        compose.onNodeWithText("ادامهٔ جلسه").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/interrupted-dark-large.png")
    }
}
