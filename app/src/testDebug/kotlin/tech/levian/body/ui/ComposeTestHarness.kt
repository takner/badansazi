package tech.levian.body.ui

import android.app.Application
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.robolectric.Shadows

/**
 * Registers ComponentActivity with Robolectric's ShadowPackageManager so createComposeRule()
 * works without changing app/build.gradle.kts or AndroidManifest.xml (owned by Worker A).
 */
class ComposeTestHarness {
    val compose: ComposeContentTestRule = createComposeRule()

    private val registerActivity = object : TestWatcher() {
        override fun starting(description: Description) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val info = ActivityInfo().apply {
                packageName = app.packageName
                name = ComponentActivity::class.java.name
                theme = android.R.style.Theme_Material_Light_NoActionBar
            }
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(info)
        }
    }

    val rule: TestRule = RuleChain.outerRule(registerActivity).around(compose)
}
