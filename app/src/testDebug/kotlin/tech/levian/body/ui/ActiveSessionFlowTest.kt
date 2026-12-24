package tech.levian.body.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.contract.AppContainer
import tech.levian.body.contract.CatalogRepository
import tech.levian.body.contract.FeedbackSettings
import tech.levian.body.contract.HistoryRepository
import tech.levian.body.contract.PlanRepository
import tech.levian.body.contract.RestAlerts
import tech.levian.body.contract.RestAvailability
import tech.levian.body.contract.SessionController
import tech.levian.body.contract.StorageAction
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.BundledCatalogHelper.withRealBundledMedia
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import tech.levian.body.ui.components.loadMediaDrawableSafely
import tech.levian.body.ui.format.errorMessageRes
import tech.levian.body.ui.format.messageRes
import tech.levian.body.ui.session.SessionPreviewScreen
import tech.levian.body.ui.session.WeightKeypadSheet
import tech.levian.body.ui.session.computeAvailableLoads
import tech.levian.body.ui.session.selectQuickPickLoads
import tech.levian.body.ui.theme.BadansaziTheme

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
        // Advance through 3 warmups and skip slot 0 to reach slot 1 (normal working set: chest_supported_row)
        repeat(3) {
            val active = requireNotNull(container.session.active.first())
            val pos = requireNotNull(active.position)
            container.session.logWarmup(pos, active.target?.loadGrams ?: 20_000, active.target?.reps ?: 8)
            container.timer.skip()
        }
        val clusterActive = requireNotNull(container.session.active.first())
        container.session.skipSlot(requireNotNull(clusterActive.position))
    }

    private fun startAtFirstWorkSet(container: AppContainer) = runBlocking {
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

    @Test fun restBarUsesTheLoggedIntervalAcrossDurationsAndAfterAdjustment() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtFirstWorkSet(base)
        val state = MutableStateFlow<TimerState>(TimerState.Idle)
        val activeSession = runBlocking { requireNotNull(base.session.active.first()) }
        val session = object : SessionController by base.session {
            override val active = state.map { activeSession.copy(timer = it) }
        }
        compose.setContent { AppRoot(base.copy(session = session), nowProvider = { fixedInstant }) }
        compose.onNodeWithTag("home_resume_button").performClick()
        fun checkBar(seconds: Long, elapsed: Long, kind: TimerKind) {
            val start = fixedInstant.minusSeconds(elapsed)
            state.value = TimerState.Running(kind, start.plusSeconds(seconds), start)
            val info = compose.onNodeWithTag("timer_progress").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
            assertEquals((seconds - elapsed).toFloat() / seconds, info.current, 0.001f)
        }
        for (seconds in listOf(60L, 90L, 120L)) checkBar(seconds, 0, TimerKind.REST)
        checkBar(150, 0, TimerKind.CLUSTER_INTER)
        checkBar(20, 0, TimerKind.CLUSTER_INTRA)
        checkBar(90, 15, TimerKind.REST)
        checkBar(60, 15, TimerKind.REST)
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

    @Test fun restoredPartKeepsItsLoadAndRepsUntilHealthBlocksIt() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtFirstWorkSet(base)
        val active = runBlocking { base.session.active.first()!! }
        val pattern = listOf(2, 2, 2)
        val saved = active.currentSlot!!.copy(clusterPattern = pattern, intraClusterSeconds = 20)
        val state = MutableStateFlow(active.copy(
            preview = active.preview.copy(slots = listOf(saved) + active.preview.slots.drop(1)),
            position = active.position!!.copy(clusterPart = 1),
            pendingClusterReps = listOf(2),
            target = SetTarget(40000, 2, pattern, Reason(ReasonCode.CLUSTER_IN_PROGRESS)),
        ))
        val app = base.copy(session = object : SessionController by base.session { override val active = state })
        compose.setContent { AppRoot(app, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.onNodeWithTag("weight_display").assertTextContains("۴۰", substring = true).assertIsNotEnabled()
        compose.onNodeWithTag("reps_display", useUnmergedTree = true).assertExists()
        compose.onNode(hasAnyAncestor(hasTestTag("reps_display")) and hasText("۲"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("cluster_part_done_button").assertIsEnabled()
        compose.runOnIdle { state.value = state.value.copy(target = null) }
        compose.onNodeWithTag("cluster_part_done_button").assertDoesNotExist()
        compose.onNodeWithTag("unavailable_slot").assertIsDisplayed()
        compose.onNodeWithTag("session_skip_button").assertIsEnabled()
    }

    @Test fun returningFromBackgroundReadsAFreshTargetWithoutADatabaseWrite() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtFirstWorkSet(base)
        val saved = runBlocking { base.session.active.first()!! }
        var grams = 70000
        val app = base.copy(session = object : SessionController by base.session {
            override val active = kotlinx.coroutines.flow.flow {
                emit(saved.copy(target = saved.target!!.copy(loadGrams = grams)))
            }
        })
        lateinit var lifecycle: androidx.lifecycle.LifecycleRegistry
        compose.setContent {
            lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle as androidx.lifecycle.LifecycleRegistry
            AppRoot(app, nowProvider = { fixedInstant })
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.onNodeWithTag("weight_display").assertTextContains("۷۰", substring = true)
        compose.runOnIdle { lifecycle.currentState = androidx.lifecycle.Lifecycle.State.STARTED }
        compose.runOnIdle {
            grams = 55000
            lifecycle.currentState = androidx.lifecycle.Lifecycle.State.RESUMED
        }
        compose.onNodeWithTag("weight_display").assertTextContains("۵۵", substring = true)
    }

    @Test fun unavailableSlotOffersOnlySwapAndSkipEvenDuringRest() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtFirstWorkSet(base)
        val active = runBlocking { base.session.active.first()!! }
        val state = MutableStateFlow(active.copy(target = null,
            timer = TimerState.Running(TimerKind.REST, fixedInstant.plusSeconds(90), fixedInstant)))
        val app = base.copy(session = object : SessionController by base.session { override val active = state })
        compose.setContent { AppRoot(app, nowProvider = { fixedInstant }) }
        compose.onNodeWithTag("home_resume_button").performClick()
        fun checkUnavailable() {
            compose.onNodeWithTag("unavailable_slot").assertIsDisplayed()
            compose.onNodeWithTag("session_swap_button").assertIsDisplayed().assertIsEnabled()
            compose.onNodeWithTag("session_skip_button").assertIsDisplayed().assertIsEnabled()
            for (tag in listOf("exercise_media_stage", "youtube_button", "weight_display", "reps_display",
                "pain_button", "session_logged_sets_button", "rate_ok", "rest_timer_dock", "set_subtitle")) {
                compose.onNodeWithTag(tag, useUnmergedTree = true).assertDoesNotExist()
            }
            active.currentSlot!!.exercise.cuesFa.forEach { compose.onNodeWithText(it, substring = true).assertDoesNotExist() }
        }
        checkUnavailable()
        compose.runOnIdle { state.value = state.value.copy(timer = TimerState.Idle) }
        checkUnavailable()
    }

    @Test fun newFirstSlotLogsAnOrdinarySetInOneTap() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtFirstWorkSet(container)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        // First slot is now a simple 3-set exercise logged in one tap
        compose.onNodeWithTag("rate_ok").performClick()
        compose.waitForIdle()

        val active = runBlocking { requireNotNull(container.session.active.first()) }
        val doneWorkSets = active.records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }
        assertEquals(1, doneWorkSets.size)
        assertEquals(1, doneWorkSets.single().reps.size)
        assertEquals(SetRating.OK, doneWorkSets.single().rating)
        assertTrue(active.pendingClusterReps.isEmpty())
        assertEquals(1, active.position?.setIndex)
        compose.onNodeWithTag("rest_timer_dock").assertIsDisplayed()
    }

    @Test fun painFlowStopsExerciseAndSwapsWithNewRevision() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtFirstWorkSet(container)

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
        compose.onNodeWithTag("confirm_finish_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("summary_screen").assertIsDisplayed()
    }

    @Test fun homeFinishCanBeDismissedAndRequiresConfirmationEvenAfterSkippingAllRemainingSlots() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(container)
        runBlocking {
            val at = requireNotNull(container.session.active.first()?.position)
            container.session.logSet(at, 40000, 8, SetRating.OK)
            while (true) {
                val position = container.session.active.first()?.position ?: break
                assertEquals(LogResult.Saved(position), container.session.skipSlot(position))
            }
        }
        compose.setContent { AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_finish_active_button").performScrollTo().performClick()
        compose.onNode(hasAnyAncestor(hasTestTag("finish_session_sheet")) and hasText("۱ از ", substring = true)).assertIsDisplayed()
        compose.onNodeWithText("ادامه می‌دهم").performClick()
        compose.onNodeWithTag("finish_session_sheet").assertDoesNotExist()
        compose.onNodeWithTag("home_resume_button").assertIsDisplayed()
        compose.onNodeWithTag("home_finish_active_button").performClick()
        compose.onNodeWithText("پایان جلسه").performClick()
        compose.onNodeWithTag("summary_screen").assertIsDisplayed()
        assertEquals(1, runBlocking { container.history.sessions.first().first().doneWorkSets })
    }

    @Test fun fullyLoggedWorkoutFinishesDirectly() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtFirstWorkSet(container)
        runBlocking {
            while (true) {
                val active = requireNotNull(container.session.active.first())
                val at = active.position ?: break
                val target = requireNotNull(active.target)
                val grams = requireNotNull(target.loadGrams)
                val result = when (at.clusterPart) {
                    null -> container.session.logSet(at, grams, target.reps, SetRating.OK)
                    target.clusterPattern?.lastIndex -> container.session.finishCluster(at, grams, target.reps, SetRating.OK)
                    else -> container.session.logClusterPart(at, grams, target.reps)
                }
                assertEquals(LogResult.Saved(at), result)
                container.timer.skip()
            }
        }
        compose.setContent { AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.onNodeWithTag("finish_session_button").performClick()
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

    @Test fun visibleWorkControlsLight() = checkControls(false)
    @Test fun visibleWorkControlsDark() = checkControls(true)

    @Test fun visibleWorkControlsAfterRestWithoutNotifications() = checkControls(false, afterRest = true)

    private fun checkControls(dark: Boolean, afterRest: Boolean = false) {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        startAtNormalSlot(base)
        val slot = runBlocking { base.session.active.first()!!.currentSlot!! }
        val prior = SetRecord(1, SetPosition(999, slot.order, false, 0, null), slot.exercise.id, slot.equipmentId,
            slot.exercise.loadType, 42500, List(10) { 12 }, SetRating.HARD, 1, SetStatus.DONE, fixedInstant)
        val container = base.copy(history = object : HistoryRepository by base.history {
            override fun exercise(id: String) = flowOf(listOf(prior))
        })
        val app = if (!afterRest) container else container.copy(
            session = object : SessionController by base.session {
                override val active = base.session.active.map { it?.copy(timer = TimerState.Finished(TimerKind.REST)) }
            },
            restAlerts = object : RestAlerts {
                override val availability = flowOf(RestAvailability.NOTIFICATIONS_DISABLED)
                override val settings = flowOf(FeedbackSettings(true, true))
                override fun setSound(enabled: Boolean) {}
                override fun setVibration(enabled: Boolean) {}
                override fun enableNotifications() {}
            },
        )
        compose.setContent {
            // MainActivity reserves the system bars on a three-button navigation device.
            Box(if (afterRest) Modifier.fillMaxSize().padding(top = 24.dp, bottom = 48.dp) else Modifier) {
                AppRoot(app, darkTheme = dark, nowProvider = { fixedInstant }, armingDelayMs = 0L)
            }
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        if (afterRest) {
            compose.onNodeWithTag("enable_notifications_button").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            compose.onNodeWithText("زمان استراحت تمام شد", substring = true).assertIsDisplayed()
        }
        compose.onNodeWithTag("last_record_line").assertHeightIsAtLeast(30.dp)
        for (tag in listOf("weight_plus", "weight_minus", "reps_plus", "reps_minus", "youtube_button",
                "exercise_title", "weight_display", "reps_display", "rate_easy", "rate_ok", "rate_hard",
                "session_swap_button", "session_skip_button", "session_logged_sets_button", "pain_button")) {
            val node = compose.onNodeWithTag(tag)
            node.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            assertEquals(tag, node.getUnclippedBoundsInRoot(), node.getBoundsInRoot())
        }
    }

    @Test fun noPlayerBeforeTap() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        startAtNormalSlot(base)
        compose.setContent { AppRoot(base, nowProvider = { fixedInstant }) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.onNodeWithTag("exercise_media_stage").assertExists()
        compose.onNodeWithTag("youtube_iframe_container").assertDoesNotExist()
        compose.onNodeWithTag("exercise_expand").performClick()
        compose.onNodeWithTag("exercise_detail_screen").assertIsDisplayed()
        compose.onNodeWithTag("youtube_iframe_container").assertDoesNotExist()
    }

    @Test fun animatedWebpNormalSetFitsWithoutScrollingAt360x800() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        startAtNormalSlot(base)

        compose.setContent {
            AppRoot(base, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("exercise_media_animated", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Local animation + Weight + Reps + all 3 Rating buttons must be present cleanly
        compose.onNodeWithTag("exercise_media_animated", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("weight_display").assertIsDisplayed()
        compose.onNodeWithTag("reps_display").assertIsDisplayed()
        compose.onNodeWithTag("rate_easy").assertIsDisplayed()
        compose.onNodeWithTag("rate_ok").assertIsDisplayed()
        compose.onNodeWithTag("rate_hard").assertIsDisplayed()
    }

    @Test fun removeAnimationsRendersStillFrameForAnimatedWebp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val webpFile = SyntheticWebpHelper.createTwoFrameAnimatedWebp(File(context.cacheDir, "synth_still.webp"))
        val stillDrawable = loadMediaDrawableSafely(context, webpFile.absolutePath, stillOnly = true)
        assertTrue("Expected still BitmapDrawable when remove animations is on", stillDrawable is BitmapDrawable)

        val base = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        startAtNormalSlot(base)
        compose.setContent {
            AppRoot(base, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = true)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("exercise_media_animated", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("exercise_media_animated", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("exercise_media_still", useUnmergedTree = true).assertExists()
    }

    @Test fun api26FallbackDecodesRealBundledWebpStillFramesAndCorruptFallsBackToPlaceholder() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val wide = loadMediaDrawableSafely(context, "media/barbell_bench_press.webp", stillOnly = false, apiLevel = 26)
        assertTrue("Expected BitmapDrawable still frame on API 26 for 448x328 asset", wide is BitmapDrawable)
        val tall = loadMediaDrawableSafely(context, "media/hanging_knee_raise.webp", stillOnly = false, apiLevel = 27)
        assertTrue("Expected BitmapDrawable still frame on API 27 for 384x412 asset", tall is BitmapDrawable)

        val corruptFile = File(context.cacheDir, "corrupt_anim.webp").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        assertNull(loadMediaDrawableSafely(context, corruptFile.absolutePath, stillOnly = false, apiLevel = 26))
        assertNull(loadMediaDrawableSafely(context, corruptFile.absolutePath, stillOnly = false))
    }

    @Test fun previewRendersDynamicWarmupActivitiesAndPainFollowUps() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val rawPreview = runBlocking { requireNotNull(base.plan.next.first()) }
        val equipment = runBlocking { base.equipment.equipment.first() }
        val preview = rawPreview.copy(
            warmup = WarmupPlan(
                slot = rawPreview.slots.first(),
                activities = listOf(WarmupActivity.STANDING_MARCH),
                cardioMinutes = 5,
                ramp = listOf(SetTarget(20_000, 8, null, Reason(ReasonCode.WARMUP))),
            ),
            painFollowUps = listOf(
                PainFollowUp(1, "chest_supported_row", PainFollowUpKind.ASK_IF_STILL_IN_PAIN),
            ),
        )

        compose.setContent {
            BadansaziTheme {
                SessionPreviewScreen(
                    preview = preview,
                    swaps = emptyMap(),
                    equipment = equipment,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    errorMessage = null,
                    exerciseName = { id -> base.catalog.exercise(id)?.nameFa ?: id },
                    equipmentName = { type -> equipment.firstOrNull { it.type == type }?.nameFa ?: type },
                    onSelectVariant = {},
                    onRequestSwap = {},
                    onStart = {},
                    onBack = {},
                )
            }
        }

        compose.onNodeWithTag("preview_warmup_card").assertIsDisplayed()
        compose.onNodeWithText("درجا زدن ایستاده", substring = true).assertIsDisplayed()
        compose.onNodeWithText("تردمیل", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("preview_pain_followups").assertIsDisplayed()
    }

    @Test fun lastTimeStripMatchesCurrentSetIndexNotNewestSet() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(base)
        // Log set 0 so active session moves to setIndex = 1 on chest_supported_row
        runBlocking {
            val active = requireNotNull(base.session.active.first())
            base.session.logSet(requireNotNull(active.position), 12_500, 8, SetRating.OK)
            base.timer.skip()
        }

        val pastRecordsDescending = listOf(
            SetRecord(
                id = 503L,
                position = SetPosition(99L, 1, false, 2, null),
                exerciseId = "chest_supported_row",
                equipmentId = "dumbbell",
                loadType = LoadType.PER_HAND,
                loadGrams = 20_000,
                reps = listOf(6),
                rating = SetRating.HARD,
                estimatedRir = 1,
                status = SetStatus.DONE,
                loggedAt = fixedInstant.minusSeconds(100),
            ),
            SetRecord(
                id = 502L,
                position = SetPosition(99L, 1, false, 1, null),
                exerciseId = "chest_supported_row",
                equipmentId = "dumbbell",
                loadType = LoadType.PER_HAND,
                loadGrams = 15_000,
                reps = listOf(9),
                rating = SetRating.EASY,
                estimatedRir = 4,
                status = SetStatus.DONE,
                loggedAt = fixedInstant.minusSeconds(200),
            ),
            SetRecord(
                id = 501L,
                position = SetPosition(99L, 1, false, 0, null),
                exerciseId = "chest_supported_row",
                equipmentId = "dumbbell",
                loadType = LoadType.PER_HAND,
                loadGrams = 10_000,
                reps = listOf(12),
                rating = SetRating.OK,
                estimatedRir = 2,
                status = SetStatus.DONE,
                loggedAt = fixedInstant.minusSeconds(300),
            ),
        )
        val container = base.copy(
            history = object : HistoryRepository by base.history {
                override fun exercise(id: String): Flow<List<SetRecord>> = flowOf(pastRecordsDescending)
            },
        )

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        // Current set is setIndex = 1, so "دفعهٔ قبل" must show set 1 (15 kg x 9 EASY), NOT newest set 2 (20 kg)
        compose.onNodeWithTag("last_record_line")
            .assertTextContains("۱۵ کیلو", substring = true)
            .assertTextContains("۹", substring = true)
            .assertTextContains("آسان", substring = true)
    }

    @Test fun finishFailureKeepsSessionActiveAndOffersRetry() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(base)
        var attempts = 0
        val flakySession = object : SessionController by base.session {
            override suspend fun finish(): SessionSummary? {
                attempts++
                return if (attempts == 1) null else base.session.finish()
            }
        }
        val container = base.copy(session = flakySession)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("session_finish_early_button").performScrollTo().performClick()
        compose.onNodeWithTag("confirm_finish_button").performClick()
        compose.waitForIdle()

        // First finish returned null -> stays on ActiveSession with error banner & retry button
        compose.onNodeWithTag("active_session_screen").assertIsDisplayed()
        compose.onNodeWithTag("session_feedback_banner").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("retry_finish_button").performScrollTo().performClick()
        compose.waitForIdle()

        // Second attempt succeeds -> Summary screen opens
        compose.onNodeWithTag("summary_screen").assertIsDisplayed()
        assertEquals(2, attempts)
    }

    @Test fun storageFailuresFlowShowsCalmBannerAndDismisses() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val failures = MutableSharedFlow<StorageAction>(extraBufferCapacity = 4)
        val container = base.copy(storageFailures = failures)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.waitForIdle()

        failures.tryEmit(StorageAction.FINISH)
        compose.waitForIdle()
        compose.onNodeWithTag("storage_failure_banner").assertIsDisplayed()

        compose.onNodeWithTag("dismiss_storage_failure_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("storage_failure_banner").assertDoesNotExist()
    }

    @Test fun restAlertsBannerShowsAndTriggersEnableNotifications() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(base)
        val availability = MutableStateFlow(RestAvailability.NOTIFICATIONS_DISABLED)
        var enableClicks = 0
        val alerts = object : RestAlerts {
            override val availability: Flow<RestAvailability> = availability
            override val settings: Flow<FeedbackSettings> = MutableStateFlow(FeedbackSettings(true, true))
            override fun setSound(enabled: Boolean) {}
            override fun setVibration(enabled: Boolean) {}
            override fun enableNotifications() { enableClicks++ }
        }
        val container = base.copy(restAlerts = alerts)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("rest_availability_banner").assertIsDisplayed()
        compose.onNodeWithTag("enable_notifications_button").performClick()
        compose.waitForIdle()
        assertEquals(1, enableClicks)

        availability.value = RestAvailability.START_RESTRICTED
        compose.waitForIdle()
        compose.onNodeWithTag("rest_availability_banner").assertIsDisplayed()
        compose.onNodeWithTag("enable_notifications_button").assertDoesNotExist()
    }

    @Test fun resumeConfirmationRequiredPromptsBeforeContinuing() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        startAtNormalSlot(base)
        val oldSessionController = object : SessionController by base.session {
            override val active: Flow<ActiveSession?> = base.session.active.map { s ->
                s?.copy(resumeConfirmationRequired = true)
            }
        }
        val container = base.copy(session = oldSessionController)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("old_session_confirm_card").assertIsDisplayed()
        compose.onNodeWithTag("rate_ok").assertDoesNotExist()

        compose.onNodeWithTag("confirm_old_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("old_session_confirm_card").assertDoesNotExist()
        compose.onNodeWithTag("rate_ok").assertIsDisplayed()
    }

    @Test fun painFollowUpActionsCallPlanRepository() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val raw = runBlocking { requireNotNull(base.plan.next.first()) }
        val previewWithFollowUps = raw.copy(
            painFollowUps = listOf(
                PainFollowUp(1, "chest_supported_row", PainFollowUpKind.ASK_IF_STILL_IN_PAIN),
                PainFollowUp(2, "seated_dumbbell_shoulder_press", PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN),
            ),
        )
        var stillInPainAnswer: Pair<String, Boolean>? = null
        var reactivatedId: String? = null
        val trackingPlan = object : PlanRepository by base.plan {
            override val next: Flow<SessionPreview?> = flowOf(previewWithFollowUps)
            override suspend fun preview(variant: SessionVariant): SessionPreview = previewWithFollowUps
            override suspend fun answerStillInPain(exerciseId: String, yes: Boolean) {
                stillInPainAnswer = exerciseId to yes
            }
            override suspend fun reactivateManually(exerciseId: String) {
                reactivatedId = exerciseId
            }
        }
        val container = base.copy(plan = trackingPlan)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("pain_followup_no_chest_supported_row").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("chest_supported_row" to false, stillInPainAnswer)

        compose.onNodeWithTag("pain_followup_reactivate_seated_dumbbell_shoulder_press").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("seated_dumbbell_shoulder_press", reactivatedId)
    }

    @Test fun exerciseUnavailableAndStorageActionsMapToNonBlankPersian() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue(ctx.getString(LogFailure.EXERCISE_UNAVAILABLE.messageRes()).isNotBlank())
        for (action in StorageAction.entries) {
            assertTrue(ctx.getString(action.messageRes()).isNotBlank())
        }
    }

    @Test fun weightKeypadFitsAbove48dpNavBarWithoutScrollingAt360x800() {
        val barbell = Equipment("barbell", "barbell", "هالتر", true, stepGrams = 2_500, minGrams = 20_000, maxGrams = 300_000, barWeightGrams = 20_000)
        compose.setContent {
            BadansaziTheme {
                // Simulate a 48dp system navigation bar at the bottom of a 360x800 screen
                Box(Modifier.fillMaxSize().padding(bottom = 48.dp)) {
                    WeightKeypadSheet(
                        initialStoredGrams = null,
                        loadType = LoadType.TOTAL,
                        equipment = barbell,
                        implementCount = 1,
                        dumbbellMode = DumbbellEntryMode.PER_HAND,
                        onConfirmStoredGrams = {},
                        onDismiss = {},
                    )
                }
            }
        }

        // Entire keypad + chips + confirm button in fixed footer must be visible without scrolling
        compose.onNodeWithTag("keypad_value_display").assertIsDisplayed()
        compose.onNodeWithTag("keypad_quick_chips_row").assertIsDisplayed()
        compose.onNodeWithTag("key_1").assertIsDisplayed()
        compose.onNodeWithTag("key_0").assertIsDisplayed()
        compose.onNodeWithTag("key_BACK").assertIsDisplayed()
        compose.onNodeWithTag("weight_keypad_sheet_footer").assertIsDisplayed()
        compose.onNodeWithTag("keypad_confirm_button").assertIsDisplayed()
    }

    @Test fun quickPickLoadsStartAtEmptyBarWithoutHistoryAndCentreWithHistory() {
        val barbell = Equipment("barbell", "barbell", "هالتر", true, stepGrams = 2_500, minGrams = 20_000, maxGrams = 300_000, barWeightGrams = 20_000)
        val all = computeAvailableLoads(barbell)

        // No history -> lightest loads starting with empty 20kg bar (never 90..105kg)
        val noHistory = selectQuickPickLoads(all, initialStoredGrams = null, count = 9)
        assertEquals(20_000, noHistory.first())
        assertEquals(40_000, noHistory.last())

        // With history (70kg) -> centred on 70kg
        val withHistory = selectQuickPickLoads(all, initialStoredGrams = 70_000, count = 9)
        assertTrue(70_000 in withHistory)
        assertTrue(withHistory.first() < 70_000)
        assertTrue(withHistory.last() > 70_000)

        // UI check: barbell with no history shows 20kg chip first and never 95kg
        compose.setContent {
            BadansaziTheme {
                WeightKeypadSheet(
                    initialStoredGrams = null,
                    loadType = LoadType.TOTAL,
                    equipment = barbell,
                    implementCount = 1,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    onConfirmStoredGrams = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithTag("quick_load_20000").assertIsDisplayed()
        compose.onNodeWithTag("quick_load_95000").assertDoesNotExist()
    }

    @Test fun weightAboveEquipmentMaxAsksConfirmationOnceThenAccepts() {
        val barbell = Equipment("barbell", "barbell", "هالتر", true, stepGrams = 2_500, minGrams = 20_000, maxGrams = 300_000, barWeightGrams = 20_000)
        var confirmedGrams: Int? = null
        compose.setContent {
            BadansaziTheme {
                WeightKeypadSheet(
                    initialStoredGrams = null,
                    loadType = LoadType.TOTAL,
                    equipment = barbell,
                    implementCount = 1,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    onConfirmStoredGrams = { confirmedGrams = it },
                    onDismiss = {},
                )
            }
        }

        // Type 440 kg (above barbell max 300 kg)
        compose.onNodeWithTag("key_4").performClick()
        compose.onNodeWithTag("key_4").performClick()
        compose.onNodeWithTag("key_0").performClick()
        compose.waitForIdle()

        // First tap asks once instead of accepting silently
        compose.onNodeWithTag("keypad_confirm_button").performClick()
        compose.waitForIdle()
        assertNull(confirmedGrams)
        compose.onNodeWithTag("keypad_high_weight_confirm")
            .assertIsDisplayed()
            .assertTextContains("۴۴۰ کیلو؟ مطمئنی؟", substring = true)

        // Second tap accepts the real entered weight
        compose.onNodeWithTag("keypad_confirm_button").performClick()
        compose.waitForIdle()
        assertEquals(440_000, confirmedGrams)
    }

    @Test fun warmupSubtitleUsesRealWarmupRampCountInsteadOfHardcodedThree() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        runBlocking { base.session.start(SessionVariant.FULL, emptyMap()) }
        val oneRampController = object : SessionController by base.session {
            override val active: Flow<ActiveSession?> = base.session.active.map { s ->
                s?.copy(
                    preview = s.preview.copy(
                        warmup = WarmupPlan(
                            slot = s.preview.slots.first(),
                            activities = listOf(WarmupActivity.STANDING_MARCH),
                            cardioMinutes = 5,
                            ramp = listOf(SetTarget(null, 8, null, Reason(ReasonCode.LIGHT_WARMUP))),
                        ),
                    ),
                )
            }
        }
        val container = base.copy(session = oneRampController)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("set_subtitle").assertTextContains("گرم‌کردن ۱ از ۱", substring = true)
    }
}
