package tech.levian.body.ui

import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.contract.AppContainer
import tech.levian.body.contract.SessionController
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.format.errorMessageRes
import tech.levian.body.ui.format.messageRes

/**
 * Functional Compose UI tests for B4 active session behaviors:
 * - one-tap log
 * - double tap protection (no duplicate records)
 * - 2+2+2 cluster in three taps
 * - pain flow with updated SetPosition.revision swap
 * - failed save (never marks set saved, shows Persian error, retry succeeds)
 * - undo, edit, skip, finish summary, and complete LogResult/LogFailure Persian strings
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class ActiveSessionFlowTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-10T18:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    private fun startAtNormalSlot(container: AppContainer) = runBlocking {
        container.session.start(SessionVariant.FULL, emptyMap())
        // Advance through 3 warmups and skip slot 0 (cluster) to reach slot 1 (normal working set: chest_supported_row)
        repeat(3) {
            val active = requireNotNull(container.session.active.first())
            val pos = requireNotNull(active.position)
            container.session.logWarmup(pos, active.target?.loadGrams ?: 20_000, active.target?.reps ?: 8)
            container.timer.skip()
        }
        val clusterActive = requireNotNull(container.session.active.first())
        container.session.skipSlot(requireNotNull(clusterActive.position))
    }

    private fun startAtClusterSet(container: AppContainer) = runBlocking {
        container.session.start(SessionVariant.FULL, emptyMap())
        repeat(3) {
            val active = requireNotNull(container.session.active.first())
            val pos = requireNotNull(active.position)
            container.session.logWarmup(pos, active.target?.loadGrams ?: 20_000, active.target?.reps ?: 8)
            container.timer.skip()
        }
    }

    @Test fun oneTapLogSavesNormalSetAndStartsRestTimer() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(container)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        // Verify prefilled normal working set is shown, then log with ONE tap on "مناسب"
        compose.onNodeWithTag("rate_ok").assertIsEnabled().performClick()
        compose.waitForIdle()

        val active = runBlocking { requireNotNull(container.session.active.first()) }
        val doneWorkSets = active.records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }
        assertEquals(1, doneWorkSets.size)
        assertEquals(SetRating.OK, doneWorkSets.single().rating)
        assertEquals(1, active.position?.setIndex)
        compose.onNodeWithTag("rest_timer_dock").assertIsDisplayed()
    }

    @Test fun doubleTapLogsOnlyOneRecord() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(base)
        val loggedPositions = mutableListOf<SetPosition>()
        val spySession = object : SessionController by base.session {
            override suspend fun logSet(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating): LogResult {
                loggedPositions += at
                return base.session.logSet(at, loadGrams, reps, rating)
            }
        }
        val container = base.copy(session = spySession)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        val renderedBefore = runBlocking { requireNotNull(container.session.active.first()?.position) }

        // Tap once via UI
        compose.onNodeWithTag("rate_ok").performClick()
        compose.waitForIdle()

        // Also simulate an out-of-band duplicate call with the exact same rendered SetPosition
        val duplicateResult = runBlocking {
            container.session.logSet(renderedBefore, 12_500, 8, SetRating.OK)
        }
        assertTrue(duplicateResult is LogResult.AlreadyLogged)

        val active = runBlocking { requireNotNull(container.session.active.first()) }
        val doneWorkSets = active.records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }
        assertEquals(1, doneWorkSets.size)
        assertEquals(renderedBefore, loggedPositions.first())
    }

    @Test fun clusterCompletedInThreeTaps() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtClusterSet(container)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        // Tap 1: Cluster part 1 of 3
        compose.onNodeWithTag("cluster_part_done_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("rest_timer_dock").assertIsDisplayed()
        assertEquals(listOf(2), runBlocking { container.session.active.first()?.pendingClusterReps })

        // Skip 20s intra-cluster rest
        compose.onNodeWithTag("timer_skip").performClick()
        compose.waitForIdle()

        // Tap 2: Cluster part 2 of 3
        compose.onNodeWithTag("cluster_part_done_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("rest_timer_dock").assertIsDisplayed()
        assertEquals(listOf(2, 2), runBlocking { container.session.active.first()?.pendingClusterReps })

        // Skip 20s intra-cluster rest
        compose.onNodeWithTag("timer_skip").performClick()
        compose.waitForIdle()

        // Tap 3: Final part logs reps + rating for the whole cluster in one tap
        compose.onNodeWithTag("rate_ok").performClick()
        compose.waitForIdle()

        val active = runBlocking { requireNotNull(container.session.active.first()) }
        val doneWorkSets = active.records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }
        assertEquals(1, doneWorkSets.size)
        assertEquals(listOf(2, 2, 2), doneWorkSets.single().reps)
        assertEquals(SetRating.OK, doneWorkSets.single().rating)
        assertTrue(active.pendingClusterReps.isEmpty())
        assertEquals(1, active.position?.setIndex)
        compose.onNodeWithTag("rest_timer_dock").assertIsDisplayed()
    }

    @Test fun painFlowStopsExerciseAndSwapsWithNewRevision() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtClusterSet(container)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        // Open pain sheet via fixed top-bar button
        compose.onNodeWithTag("pain_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("pain_sheet").assertIsDisplayed()

        // Pick shoulder and submit
        compose.onNodeWithTag("pain_area_SHOULDER").performClick()
        compose.onNodeWithTag("pain_submit_button").performClick()
        compose.waitForIdle()

        val afterPain = runBlocking { requireNotNull(container.session.active.first()) }
        assertEquals(1, afterPain.painEvents.size)
        assertEquals(BodyArea.SHOULDER, afterPain.painEvents.single().area)
        assertTrue(afterPain.awaitingPainDecision)
        assertEquals(1, afterPain.position?.revision)

        // Substitute sheet opens automatically with allowed substitute; tap dumbbell_bench_press
        compose.onNodeWithTag("substitute_sheet").assertIsDisplayed()
        compose.onNodeWithTag("sub_select_dumbbell_bench_press").performClick()
        compose.waitForIdle()

        val afterSwap = runBlocking { requireNotNull(container.session.active.first()) }
        assertFalse(afterSwap.awaitingPainDecision)
        assertEquals("dumbbell_bench_press", afterSwap.currentSlot?.exercise?.id)
        assertEquals(2, afterSwap.position?.revision)
    }

    @Test fun failedSaveShowsPersianErrorAndDoesNotMarkSetSavedUntilRetrySucceeds() {
        val container = fakeApp(FakeScenario.SAVE_FAILURE, fixedClock)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        val initialPos = runBlocking { requireNotNull(container.session.active.first()?.position) }

        // First tap triggers SAVE_FAILURE
        compose.onNodeWithTag("warmup_done_button").performClick()
        compose.waitForIdle()

        // Set MUST NOT be marked saved and error banner + retry button MUST be shown
        val afterFail = runBlocking { requireNotNull(container.session.active.first()) }
        assertTrue(afterFail.records.isEmpty())
        assertEquals(initialPos, afterFail.position)
        compose.onNodeWithTag("session_feedback_banner").assertIsDisplayed()
        compose.onNodeWithTag("retry_save_button").assertIsDisplayed()

        // Retry succeeds and advances position
        compose.onNodeWithTag("retry_save_button").performClick()
        compose.waitForIdle()

        val afterRetry = runBlocking { requireNotNull(container.session.active.first()) }
        assertEquals(1, afterRetry.records.size)
        assertEquals(1, afterRetry.position?.setIndex)
        compose.onNodeWithTag("rest_timer_dock").assertIsDisplayed()
    }

    @Test fun undoEditAndFinishSessionWorkEndToEnd() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(container)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        // Log set 1
        compose.onNodeWithTag("rate_ok").performClick()
        compose.waitForIdle()

        // Undo while resting -> restores set 0 and removes record
        compose.onNodeWithTag("timer_undo").performClick()
        compose.waitForIdle()
        val afterUndo = runBlocking { requireNotNull(container.session.active.first()) }
        assertEquals(0, afterUndo.position?.setIndex)
        assertEquals(0, afterUndo.records.count { !it.position.isWarmup && it.status == SetStatus.DONE })

        // Log set 1 again, then edit it from timer dock
        compose.onNodeWithTag("rate_ok").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("timer_edit_last").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("edit_set_sheet").assertIsDisplayed()
        compose.onNodeWithTag("edit_reps_plus_0").performClick()
        compose.onNodeWithTag("edit_save_button").performClick()
        compose.waitForIdle()

        val afterEdit = runBlocking { requireNotNull(container.session.active.first()) }
        val edited = afterEdit.records.last { !it.position.isWarmup && it.status == SetStatus.DONE }
        assertEquals(listOf(9), edited.reps)
        assertEquals(1, afterEdit.position?.setIndex) // Current set position unchanged (SES-10)

        // Skip rest and finish early -> navigates to Summary
        compose.onNodeWithTag("timer_skip").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("session_finish_early_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("summary_screen").assertIsDisplayed()
    }

    @Test fun everyLogFailureAndLogResultMapsToNonBlankPersianString() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val pos = SetPosition(1L, 0, false, 0, null, 0)

        LogFailure.entries.forEach { failure ->
            val msg = context.getString(failure.messageRes())
            assertTrue("Missing message for $failure", msg.isNotBlank())
        }
        assertNull(LogResult.Saved(pos).errorMessageRes())
        assertTrue(context.getString(requireNotNull(LogResult.AlreadyLogged(pos).errorMessageRes())).isNotBlank())
        assertTrue(context.getString(requireNotNull(LogResult.StalePosition(pos).errorMessageRes())).isNotBlank())
    }
}
