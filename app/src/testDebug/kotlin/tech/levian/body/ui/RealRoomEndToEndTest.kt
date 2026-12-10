package tech.levian.body.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.contract.AppContainer
import tech.levian.body.data.openGym
import tech.levian.body.model.*

/**
 * Full end-to-end UI test against the real Room-backed AppContainer (`openGym`):
 * 1. Fresh onboarding with all health answers "No"
 * 2. Start Upper A
 * 3. Log warm-up sets, one 2+2+2 cluster set (in 3 taps), and one normal working set
 * 4. Recreate activity/UI state against a freshly opened Room container
 * 5. Resume the active session, finish it, and see it in Session History
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class RealRoomEndToEndTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-10T18:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    private lateinit var appContext: Context

    @Before fun cleanDbBefore() {
        appContext = ApplicationProvider.getApplicationContext()
        appContext.deleteDatabase("gym.db")
    }

    @After fun cleanDbAfter() {
        appContext.deleteDatabase("gym.db")
    }

    @Test fun onboardingToUpperAWithClusterNormalSetRecreateResumeFinishAndHistory() {
        val initialContainer = runBlocking { openGym(appContext, fixedClock) }
        var containerState by mutableStateOf<AppContainer>(initialContainer)
        var recreateEpoch by mutableIntStateOf(0)

        compose.setContent {
            key(recreateEpoch) {
                AppRoot(
                    dependencies = containerState,
                    darkTheme = false,
                    nowProvider = { fixedInstant },
                    armingDelayMs = 0L,
                    zoneId = ZoneOffset.UTC,
                )
            }
        }

        // Wait for Onboarding Step 1 (Disclaimer)
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("onb_disclaimer_checkbox").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("onb_disclaimer_checkbox").performClick()
        compose.onNodeWithTag("onb_continue_button").performClick()

        // Step 2: Profile (defaults are valid)
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText("۲ از ۶", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("onb_continue_button").performClick()

        // Step 3: Health — answer all health items "No"
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText("۳ از ۶", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("health_redflags_none_remaining").performScrollTo().performClick()
        compose.onNodeWithTag("health_current_pain_NO").performScrollTo().performClick()
        compose.onNodeWithTag("health_related_surgery_NO").performScrollTo().performClick()
        compose.onNodeWithTag("health_conditions_none_remaining").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("onb_continue_button").performClick()

        // Step 4: Equipment
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText("۴ از ۶", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("onb_continue_button").performClick()

        // Step 5: Training style (keep bodyweight & clusters enabled)
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText("۵ از ۶", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("onb_continue_button").performClick()

        // Step 6: Schedule -> Finish onboarding
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText("۶ از ۶", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("onb_continue_button").performClick()

        // Home screen opens with Upper A next
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("home_preview_button").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("home_preview_button").performClick()

        // Start Upper A
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("preview_start_button").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("preview_start_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("active_session_screen").fetchSemanticsNodes().isNotEmpty()
        }

        // Log all planned warm-up sets (1 light warm-up on first session without history, or 3 ramp sets)
        var warmupLogged = 0
        while (runBlocking { initialContainer.session.active.first()?.position?.isWarmup } == true) {
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("warmup_done_button").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("warmup_done_button").performClick()
            warmupLogged++
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("timer_skip").performClick()
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isEmpty()
            }
        }
        assertTrue("Expected at least 1 warm-up set", warmupLogged >= 1)

        // Now on Cluster Set 1 (2+2+2): set working weight if empty (first session has no history)
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("cluster_part_done_button").fetchSemanticsNodes().isNotEmpty()
        }
        if (runBlocking { initialContainer.session.active.first()?.target?.loadGrams } == null) {
            compose.onNodeWithTag("weight_plus").performScrollTo().performClick()
            compose.waitForIdle()
        }

        // Part 1 -> intra-cluster rest -> skip
        compose.onNodeWithTag("cluster_part_done_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("timer_skip").performClick()

        // Part 2 -> intra-cluster rest -> skip
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("cluster_part_done_button").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("cluster_part_done_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("timer_skip").performClick()

        // Part 3 -> rate OK to finish the cluster -> inter-cluster rest -> skip
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("rate_ok").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("rate_ok").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("timer_skip").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isEmpty()
        }

        // Skip remaining sets of the cluster slot so we reach the normal-set exercise (slot 1)
        compose.onNodeWithTag("session_skip_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("skip_slot_confirm_button").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("skip_slot_confirm_button").performClick()

        // Now wait until Compose has recomposed onto the normal-set exercise (slot 1)
        compose.waitUntil(5_000L) {
            val pos = runBlocking { initialContainer.session.active.first()?.position }
            pos != null && !pos.isWarmup && pos.clusterPart == null &&
                compose.onAllNodesWithTag("skip_slot_confirm_button").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithTag("rate_ok").fetchSemanticsNodes().isNotEmpty()
        }
        if (runBlocking { initialContainer.session.active.first()?.target?.loadGrams } == null) {
            compose.onNodeWithTag("weight_plus").performScrollTo().performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithTag("rate_ok").assertIsEnabled().performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Room persisted warmups + 1 cluster + 1 normal set (2 done work sets)
        val beforeRecreate = runBlocking { requireNotNull(initialContainer.session.active.first()) }
        assertEquals(2, beforeRecreate.records.count { !it.position.isWarmup && it.status == SetStatus.DONE })
        assertEquals(warmupLogged, beforeRecreate.records.count { it.position.isWarmup && it.status == SetStatus.DONE })

        // Simulate full Activity & AppContainer recreation from the real Room database!
        val reopenedContainer = runBlocking { openGym(appContext, fixedClock) }
        compose.runOnUiThread {
            containerState = reopenedContainer
            recreateEpoch++
        }
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("home_resume_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Resume active session -> verify active screen -> finish session
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("active_session_screen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("session_finish_early_button").performScrollTo().performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("summary_screen").fetchSemanticsNodes().isNotEmpty()
        }

        // Return to Home -> open History -> verify the finished Upper A session appears!
        compose.onNodeWithTag("summary_home_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("home_open_history").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("home_open_history").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("history_screen").fetchSemanticsNodes().isNotEmpty()
        }

        val sessions = runBlocking { reopenedContainer.history.sessions.first() }
        assertEquals(1, sessions.size)
        val savedSession = sessions.first()
        assertEquals(SessionType.UPPER_A, savedSession.type)
        assertEquals(2, savedSession.doneWorkSets)
        compose.onNodeWithTag("history_session_${savedSession.id}").assertIsDisplayed()
    }
}
