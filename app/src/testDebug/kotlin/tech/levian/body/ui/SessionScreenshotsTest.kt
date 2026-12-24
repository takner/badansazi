package tech.levian.body.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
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
import tech.levian.body.ui.BundledCatalogHelper.withRealBundledMedia
import tech.levian.body.ui.session.SessionPreviewScreen
import tech.levian.body.ui.session.SessionSummaryScreen
import tech.levian.body.ui.theme.BadansaziTheme

/**
 * Roborazzi visual verification matrix across every B4 session state in Light & Dark themes,
 * at 360x800 and 412x915, and at 130% font scale.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class SessionScreenshotsTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-10T18:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    private fun awaitRealMedia() {
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("exercise_media_animated", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    private fun seedNormalSet(container: AppContainer) = runBlocking {
        container.session.start(SessionVariant.FULL, emptyMap())
        repeat(3) {
            val active = requireNotNull(container.session.active.first())
            container.session.logWarmup(requireNotNull(active.position), active.target?.loadGrams ?: 20_000, active.target?.reps ?: 8)
            container.timer.skip()
        }
        val clusterActive = requireNotNull(container.session.active.first())
        container.session.skipSlot(requireNotNull(clusterActive.position))
    }

    private fun seedFirstWorkSet(container: AppContainer) = runBlocking {
        container.session.start(SessionVariant.FULL, emptyMap())
        repeat(3) {
            val active = requireNotNull(container.session.active.first())
            container.session.logWarmup(requireNotNull(active.position), active.target?.loadGrams ?: 20_000, active.target?.reps ?: 8)
            container.timer.skip()
        }
    }

    private fun seedThirdSet(container: AppContainer) = runBlocking {
        seedFirstWorkSet(container)
        repeat(2) {
            val active = requireNotNull(container.session.active.first())
            container.session.logSet(requireNotNull(active.position), requireNotNull(active.target?.loadGrams), 8, SetRating.OK)
            container.timer.skip()
        }
    }

    private fun seedRestTimer(container: AppContainer) = runBlocking {
        seedNormalSet(container)
        val active = requireNotNull(container.session.active.first())
        container.session.logSet(requireNotNull(active.position), requireNotNull(active.target?.loadGrams), active.target?.reps ?: 8, SetRating.OK)
    }

    private fun seedSummary(container: AppContainer): SessionSummary = runBlocking {
        container.session.start(SessionVariant.SHORT, emptyMap())
        repeat(3) {
            val active = requireNotNull(container.session.active.first())
            container.session.logWarmup(requireNotNull(active.position), active.target?.loadGrams ?: 20_000, active.target?.reps ?: 8)
            container.timer.skip()
        }
        // Log 2 sets on bench
        repeat(2) {
            val active = requireNotNull(container.session.active.first())
            container.session.logSet(requireNotNull(active.position), requireNotNull(active.target?.loadGrams), 8, SetRating.OK)
            container.timer.skip()
        }
        // Skip remaining set on slot 0, log 2 sets on slot 1, report pain on slot 1
        val posCluster = requireNotNull(container.session.active.first()?.position)
        container.session.skipSlot(posCluster)
        val posRow = requireNotNull(container.session.active.first())
        container.session.logSet(requireNotNull(posRow.position), requireNotNull(posRow.target?.loadGrams), 10, SetRating.OK)
        container.timer.skip()
        val posRow2 = requireNotNull(container.session.active.first())
        container.session.logSet(requireNotNull(posRow2.position), requireNotNull(posRow2.target?.loadGrams), 10, SetRating.HARD)
        container.timer.skip()
        val posShoulder = requireNotNull(container.session.active.first())
        container.session.reportPain(requireNotNull(posShoulder.position), BodyArea.SHOULDER, "کشش خفیف در بالا بردن")
        requireNotNull(container.session.finish())
    }

    // --- Home & Interrupted Resume ---
    @Test fun homeResumeLight360() {
        val container = fakeApp(FakeScenario.INTERRUPTED_SESSION, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-home-resume-light-360x800.png")
    }

    @Test fun homeResumeDark360() {
        val container = fakeApp(FakeScenario.INTERRUPTED_SESSION, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-home-resume-dark-360x800.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w412dp-h915dp-port-mdpi")
    fun homeResumeLight412() {
        val container = fakeApp(FakeScenario.INTERRUPTED_SESSION, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-home-resume-light-412x915.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun progressionDropChoiceDark130() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedNormalSet(base)
        val active = runBlocking { requireNotNull(base.session.active.first()) }
        val question = DropQuestion(DropOption(12_500, 8, 3), DropOption(10_000, 8, 2))
        var chosen: DropChoice? = null
        val controller = object : tech.levian.body.contract.SessionController by base.session {
            override val active = kotlinx.coroutines.flow.flowOf(active.copy(target = active.target!!.copy(
                dropQuestion = question, reason = Reason(ReasonCode.REPEATED_MISS))))
            override suspend fun answerDrop(at: SetPosition, question: DropQuestion, choice: DropChoice): LogResult {
                chosen = choice
                return LogResult.Saved(at)
            }
        }
        val container = base.copy(session = controller)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }) }
        compose.onNodeWithTag("home_resume_button").performClick()
        val button = compose.onNodeWithTag("drop_choice_lighter")
        button.performScrollTo()
        compose.onRoot().captureRoboImage("src/test/screenshots/d1-drop-dark-130.png")
        button.performClick()
        org.junit.Assert.assertEquals(DropChoice.LIGHTER, chosen)
    }

    @Test
    @Config(fontScale = 1.3f)
    fun progressionDeloadChoiceLight130() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val raw = runBlocking { requireNotNull(base.plan.next.first()) }
        val offer = DeloadOffer(1, DeloadCause.HARD_SETS_AND_REGRESSIONS)
        val state = kotlinx.coroutines.flow.MutableStateFlow(raw.copy(deloadOffer = offer))
        val plan = object : tech.levian.body.contract.PlanRepository by base.plan {
            override val next = state
            override suspend fun preview(variant: SessionVariant) = state.value
            override suspend fun answerDeload(offer: DeloadOffer, accept: Boolean): Boolean {
                org.junit.Assert.assertEquals(state.value.deloadOffer, offer)
                state.value = raw.copy(deload = offer.cause.takeIf { accept })
                return true
            }
        }
        val container = base.copy(plan = plan)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }) }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/d1-deload-light-130.png")
        compose.onNodeWithTag("deload_accept_button").performScrollTo().performClick()
        org.junit.Assert.assertEquals(offer.cause, state.value.deload)
    }

    // --- Session Preview ---
    @Test fun previewLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-preview-light-360x800.png")
    }

    @Test fun previewDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-preview-dark-360x800.png")
    }

    // --- Standing Warm-up & Ramp-up ---
    @Test fun warmupLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        runBlocking { container.session.start(SessionVariant.FULL, emptyMap()) }
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-warmup-light-360x800.png")
    }

    @Test fun warmupDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        runBlocking { container.session.start(SessionVariant.FULL, emptyMap()) }
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-warmup-dark-360x800.png")
    }

    // --- Normal Set (real bundled media, 360x800, 412x915, Light, Dark, 130% Font Scale) ---
    @Test fun normalSetLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-normal-set-light-360x800.png")
    }

    @Test fun normalSetDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-normal-set-dark-360x800.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w412dp-h915dp-port-mdpi")
    fun normalSetLight412() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-normal-set-light-412x915.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w412dp-h915dp-port-mdpi")
    fun normalSetDark412() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-normal-set-dark-412x915.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun normalSetLight130() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-normal-set-light-130-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun normalSetDark130() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-normal-set-dark-130-360x800.png")
    }

    @Test fun thirdOrdinarySetLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedThirdSet(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-third-ordinary-set-light-360x800.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w412dp-h915dp-port-mdpi")
    fun thirdOrdinarySetDark412() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedThirdSet(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-third-ordinary-set-dark-412x915.png")
    }

    // Model the saved state from 0.3 without changing how a new plan starts.
    private fun showRecoveredLastPart(dark: Boolean, afterRest: Boolean = false) {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedFirstWorkSet(base)
        val work = runBlocking { requireNotNull(base.session.active.first()) }
        val pattern = listOf(2, 2, 2)
        val saved = requireNotNull(work.currentSlot).copy(clusterPattern = pattern, plannedSets = 4, intraClusterSeconds = 20)
        val restored = work.copy(
            preview = work.preview.copy(slots = listOf(saved) + work.preview.slots.drop(1)),
            position = requireNotNull(work.position).copy(clusterPart = 2),
            timer = if (afterRest) TimerState.Finished(TimerKind.CLUSTER_INTRA) else work.timer,
            pendingClusterReps = listOf(2, 2),
            target = SetTarget(50000, 2, pattern, Reason(ReasonCode.CLUSTER_IN_PROGRESS)),
        )
        val container = base.copy(session = object : SessionController by base.session {
            override val active = flowOf(restored)
        })
        compose.setContent {
            Box(if (afterRest) Modifier.fillMaxSize().padding(top = 24.dp, bottom = 48.dp) else Modifier) {
                AppRoot(container, darkTheme = dark, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false)
            }
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onNodeWithTag("cluster_progress_strip").assertIsDisplayed()
        compose.onNodeWithTag("weight_display").assertIsNotEnabled()
        compose.onNodeWithTag("reps_display").assertIsDisplayed()
        compose.onNodeWithTag("rate_ok").assertIsEnabled()
    }

    @Test fun recoveredClusterFitsAfterRestWithSystemBars() {
        showRecoveredLastPart(false, afterRest = true)
        for (tag in listOf("exercise_title", "weight_display", "reps_display", "reps_plus", "reps_minus",
                "rate_easy", "rate_ok", "rate_hard")) {
            val node = compose.onNodeWithTag(tag).assertIsDisplayed()
            assertEquals(tag, node.getUnclippedBoundsInRoot(), node.getBoundsInRoot())
        }
    }

    @Test fun clusterPart3Light360() {
        showRecoveredLastPart(false)
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-cluster-part3-light-360x800.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w412dp-h915dp-port-mdpi")
    fun clusterPart3Dark412() {
        showRecoveredLastPart(true)
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-cluster-part3-dark-412x915.png")
    }

    @Test fun secondWorkingSetWithoutHistoryLight360() {
        val container = fakeApp(FakeScenario.NO_HISTORY, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        runBlocking {
            val at = requireNotNull(container.session.active.first()?.position)
            container.session.logSet(at, 40000, 8, SetRating.OK)
            container.timer.skip()
        }
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = true) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-second-working-set-light-360x800.png")
        compose.onNodeWithTag("rate_ok").performClick()
        val active = runBlocking { requireNotNull(container.session.active.first()) }
        org.junit.Assert.assertEquals(2, active.doneWorkSets)
        org.junit.Assert.assertEquals(40000, active.records.last().loadGrams)
    }

    @Test
    @Config(fontScale = 1.3f)
    fun finishConfirmationDark130() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedRestTimer(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }) }
        compose.onNodeWithTag("home_finish_active_button").performClick()
        compose.onNodeWithTag("finish_session_sheet").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-finish-confirm-dark-130-360x800.png")
    }

    // --- Rest Timer ---
    @Test fun restTimerLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedRestTimer(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-rest-timer-light-360x800.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w412dp-h915dp-port-mdpi")
    fun restTimerDark412() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedRestTimer(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-rest-timer-dark-412x915.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun restTimerDark130() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedRestTimer(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-rest-timer-dark-130-360x800.png")
    }

    // --- Weight Keypad (No-History First Time) ---
    @Test fun weightKeypadLight360() {
        val container = fakeApp(FakeScenario.NO_HISTORY, fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("weight_display").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-keypad-light-360x800.png")
    }

    @Test fun weightKeypadDark360() {
        val container = fakeApp(FakeScenario.NO_HISTORY, fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("weight_display").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-keypad-dark-360x800.png")
    }

    // --- Pain Sheet & Substitute Sheet ---
    @Test fun painSheetLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("pain_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-pain-sheet-light-360x800.png")
    }

    @Test fun painSheetDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("pain_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-pain-sheet-dark-360x800.png")
    }

    @Test fun substituteSheetLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onNodeWithTag("session_swap_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-substitute-light-360x800.png")
    }

    @Test fun substituteSheetDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false) }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onNodeWithTag("session_swap_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-substitute-dark-360x800.png")
    }

    // --- Edit Set Sheet ---
    @Test fun editSetSheetLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        seedRestTimer(container)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("timer_edit_last").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-edit-set-light-360x800.png")
    }

    // --- Save Failure State ---
    @Test fun saveFailureLight360() {
        val container = fakeApp(FakeScenario.SAVE_FAILURE, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("warmup_done_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-save-failure-light-360x800.png")
    }

    @Test fun saveFailureDark360() {
        val container = fakeApp(FakeScenario.SAVE_FAILURE, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_resume_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("warmup_done_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-save-failure-dark-360x800.png")
    }

    // --- Session Summary ---
    @Test fun summaryLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val summary = seedSummary(container)
        val equipment = runBlocking { container.equipment.equipment.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                SessionSummaryScreen(
                    summary = summary,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    exerciseLookup = container.catalog::exercise,
                    equipmentLookup = { id -> equipment.firstOrNull { it.id == id } },
                    onBackHome = {},
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-summary-light-360x800.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w412dp-h915dp-port-mdpi")
    fun summaryDark412() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val summary = seedSummary(container)
        val equipment = runBlocking { container.equipment.equipment.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                SessionSummaryScreen(
                    summary = summary,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    exerciseLookup = container.catalog::exercise,
                    equipmentLookup = { id -> equipment.firstOrNull { it.id == id } },
                    onBackHome = {},
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-summary-dark-412x915.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun summaryLight130() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val summary = seedSummary(container)
        val equipment = runBlocking { container.equipment.equipment.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                SessionSummaryScreen(
                    summary = summary,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    exerciseLookup = container.catalog::exercise,
                    equipmentLookup = { id -> equipment.firstOrNull { it.id == id } },
                    onBackHome = {},
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-summary-light-130-360x800.png")
    }

    // --- Real Bundled Animated WebP Centerpiece (416x324 chest_supported_row.webp) + WarmupPlan/PainFollowUp ---
    @Test fun normalSetAnimatedWebpLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent {
            AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-animated-webp-light-360x800.png")
    }

    @Test fun normalSetAnimatedWebpDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        seedNormalSet(container)
        compose.setContent {
            AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false)
        }
        compose.onNodeWithTag("home_resume_button").performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-animated-webp-dark-360x800.png")
    }

    @Test fun previewWithWarmupAndPainFollowUpLight360() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val raw = runBlocking { requireNotNull(base.plan.next.first()) }
        val equipment = runBlocking { base.equipment.equipment.first() }
        val preview = raw.copy(
            warmup = WarmupPlan(
                slot = raw.slots.first(),
                activities = listOf(WarmupActivity.TREADMILL_WALK, WarmupActivity.STANDING_MARCH),
                cardioMinutes = 5,
                ramp = listOf(
                    SetTarget(20_000, 8, null, Reason(ReasonCode.WARMUP)),
                    SetTarget(30_000, 5, null, Reason(ReasonCode.WARMUP)),
                    SetTarget(40_000, 3, null, Reason(ReasonCode.WARMUP)),
                ),
            ),
            painFollowUps = listOf(
                PainFollowUp(2, "seated_dumbbell_shoulder_press", PainFollowUpKind.ASK_IF_STILL_IN_PAIN),
            ),
        )
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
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
        compose.onRoot().captureRoboImage("src/test/screenshots/b4-preview-warmup-pain-light-360x800.png")
    }
}
