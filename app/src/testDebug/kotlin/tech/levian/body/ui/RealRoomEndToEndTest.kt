package tech.levian.body.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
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
import tech.levian.body.platform.MainActivity
import tech.levian.body.platform.OfflineGymApplication
import tech.levian.body.ui.components.loadMediaDrawableSafely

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

    @Test fun homeRechecksRealScheduleOnResumeAfter29Days() {
        var now = fixedInstant
        val clock = object : Clock() {
            override fun instant() = now
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId) = fixed(now, zone)
        }
        val gym = runBlocking {
            openGym(appContext, clock).also {
                seedOnboarding(it, allNoHealthAnswers())
                assertTrue(it.session.start(SessionVariant.SHORT, emptyMap()) is StartResult.Started)
                assertEquals(SessionStatus.INCOMPLETE, it.session.finish()!!.status)
            }
        }
        lateinit var lifecycle: androidx.lifecycle.LifecycleRegistry
        compose.setContent {
            lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle as androidx.lifecycle.LifecycleRegistry
            AppRoot(gym, nowProvider = clock::instant, zoneId = clock.zone)
        }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("home_missed_day_card").assertDoesNotExist()
        compose.runOnIdle {
            lifecycle.currentState = androidx.lifecycle.Lifecycle.State.STARTED
        }
        compose.runOnIdle {
            now = now.plus(java.time.Duration.ofDays(29))
            lifecycle.currentState = androidx.lifecycle.Lifecycle.State.RESUMED
        }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("home_missed_day_card").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("از آخرین جلسه‌ات ۲۹ روز گذشته است.").assertExists()
        compose.onNodeWithTag("missed_day_full_button").assertExists()
        compose.onNodeWithTag("missed_day_short_button").performScrollTo().performClick()
        compose.onNodeWithTag("preview_start_button").assertExists()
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

        fun skipTimerUi(stepLabel: String) {
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitForIdle()
            compose.onNodeWithTag("timer_skip").performClick()
            val cleared = runCatching {
                compose.waitUntil(5_000L) {
                    compose.onAllNodesWithTag("timer_skip").fetchSemanticsNodes().isEmpty()
                }
            }.isSuccess
            if (!cleared) {
                val dbTimer = runBlocking { initialContainer.timer.state.first() }
                val dbPos = runBlocking { initialContainer.session.active.first()?.position }
                fail("timer_skip did not disappear at $stepLabel; dbTimer=$dbTimer, dbPos=$dbPos")
            }
        }

        // Log all planned warm-up sets (1 light warm-up on first session without history, or 3 ramp sets)
        var warmupLogged = 0
        while (runBlocking { initialContainer.session.active.first()?.position?.isWarmup } == true) {
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("warmup_done_button").fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitForIdle()
            compose.onNodeWithTag("warmup_done_button").performClick()
            warmupLogged++
            skipTimerUi("warmup_$warmupLogged")
        }
        assertTrue("Expected at least 1 warm-up set", warmupLogged >= 1)

        // Now on Cluster Set 1 (2+2+2): set working weight if empty (first session has no history)
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("cluster_part_done_button").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        if (runBlocking { initialContainer.session.active.first()?.target?.loadGrams } == null) {
            compose.onNodeWithTag("weight_plus").performScrollTo().performClick()
            compose.waitForIdle()
        }

        // Part 1 -> intra-cluster rest -> skip
        compose.onNodeWithTag("cluster_part_done_button").assertIsEnabled().performClick()
        skipTimerUi("cluster_part_1")

        // Part 2 -> intra-cluster rest -> skip
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("cluster_part_done_button").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("cluster_part_done_button").assertIsEnabled().performClick()
        skipTimerUi("cluster_part_2")

        // Part 3 -> rate OK to finish the cluster -> inter-cluster rest -> skip
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("rate_ok").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("rate_ok").performClick()
        skipTimerUi("cluster_part_3")

        // The next cluster is ready without another weight entry.
        compose.onNodeWithText("وزنهٔ ست قبلی همین جلسه").assertExists()
        compose.onNodeWithText("اولین ثبت این حرکت").assertDoesNotExist()
        compose.onNodeWithTag("cluster_part_done_button").assertIsEnabled().performClick()
        skipTimerUi("cluster_2_part_1")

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
        compose.onNode(hasAnyAncestor(hasTestTag("finish_session_sheet")) and hasText("۲ از ", substring = true)).assertIsDisplayed()
        compose.onNodeWithText("ادامه می‌دهم").performClick()
        assertEquals(beforeRecreate.records, runBlocking { reopenedContainer.session.active.first()!!.records })
        compose.onNodeWithTag("session_finish_early_button").performScrollTo().performClick()
        compose.onNodeWithTag("confirm_finish_button").performClick()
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

    @Test fun delayedSessionObserverCannotMoveTheTimerSkipTarget() {
        val real = runBlocking {
            openGym(appContext, fixedClock).also { gym ->
                seedOnboarding(gym, allNoHealthAnswers())
                assertTrue(gym.session.start(SessionVariant.FULL, emptyMap()) is StartResult.Started)
                while (true) {
                    val at = requireNotNull(gym.session.active.first()?.position)
                    if (!at.isWarmup) break
                    assertEquals(LogResult.Saved(at), gym.session.logWarmup(at, 5000, 8))
                    gym.timer.skip()
                }
            }
        }
        val delayed = kotlinx.coroutines.flow.MutableStateFlow(realSession(real))
        val session = object : tech.levian.body.contract.SessionController by real.session {
            override val active = delayed
        }
        val container = real.copy(session = session)
        compose.setContent { AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.waitUntil(5_000L) { compose.onAllNodesWithTag("home_resume_button").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("home_resume_button").performClick()
        val original = requireNotNull(delayed.value.position)
        runBlocking { assertEquals(LogResult.Saved(original), real.session.logClusterPart(original, 20_000, 2)) }

        // Room has committed rest, but the UI still has the previous cursor.
        assertTrue(runBlocking { real.timer.state.first() } is TimerState.Running)
        compose.onNodeWithTag("timer_skip").assertDoesNotExist()
        delayed.value = realSession(real)
        compose.onNodeWithTag("timer_undo").assertIsDisplayed()
        compose.onNodeWithTag("timer_skip").performClick()
        compose.waitUntil(5_000L) { runBlocking { real.timer.state.first() } == TimerState.Idle }
        delayed.value = realSession(real)
        compose.onNodeWithTag("timer_skip").assertDoesNotExist()
        assertEquals(original.copy(clusterPart = 1), delayed.value.position)
    }

    private fun realSession(real: AppContainer) = runBlocking { requireNotNull(real.session.active.first()) }

    private fun allNoHealthAnswers(): HealthAnswers = HealthAnswers(
        conditions = HealthTag.entries.associateWith { HealthAnswer.NO },
        redFlags = RedFlag.entries.associateWith { HealthAnswer.NO },
        relatedSurgery = HealthAnswer.NO,
        currentPain = HealthAnswer.NO,
    )

    private suspend fun seedOnboarding(container: AppContainer, answers: HealthAnswers) {
        val defaultGear = container.equipment.equipment.first()
        container.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant))
        container.onboarding.save(
            OnboardingAnswer.Profile(
                goal = GoalType.PERFORMANCE,
                ageYears = 30,
                experience = Experience.INTERMEDIATE,
                durationMinutes = 60,
            ),
        )
        container.onboarding.save(OnboardingAnswer.Health(answers))
        container.onboarding.save(OnboardingAnswer.Gym(defaultGear, DumbbellEntryMode.PER_HAND))
        container.onboarding.save(OnboardingAnswer.TrainingStyle(bodyweight = true, clusters = true))
        container.onboarding.save(
            OnboardingAnswer.Schedule(
                days = setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY),
                time = LocalTime.of(18, 0),
                canReschedule = true,
            ),
        )
    }

    /**
     * Completes enough sets of the active session so finish() records SessionStatus.COMPLETED,
     * advancing the real Room planner through all four session types.
     */
    private suspend fun completeCurrentSession(container: AppContainer): SessionSummary {
        var safety = 0
        while (safety++ < 120) {
            val active = container.session.active.first() ?: break
            val pos = active.position ?: break
            val slot = active.currentSlot ?: break
            val load = active.target?.loadGrams ?: if (slot.exercise.loadType == LoadType.BODYWEIGHT) 0 else 20_000
            val reps = active.target?.reps ?: slot.exercise.repMin
            val pattern = slot.clusterPattern
            when {
                pos.isWarmup -> container.session.logWarmup(pos, load, reps)
                pos.clusterPart != null && pattern != null && pos.clusterPart!! < pattern.lastIndex ->
                    container.session.logClusterPart(pos, load, reps)
                pos.clusterPart != null -> container.session.finishCluster(pos, load, reps, SetRating.OK)
                else -> container.session.logSet(pos, load, reps, SetRating.OK)
            }
            container.timer.skip()
            // Once at least half the planned work sets are done, we can finish as COMPLETED
            val after = container.session.active.first() ?: break
            val doneWork = after.records.count { !it.position.isWarmup && it.status == SetStatus.DONE }
            val plannedWork = after.preview.slots.sumOf { it.plannedSets }
            if (doneWork * 2 >= plannedWork && after.pendingClusterReps.isEmpty()) break
        }
        return requireNotNull(container.session.finish()).also { summary ->
            assertEquals(SessionStatus.COMPLETED, summary.status)
        }
    }

    @Test fun allFourSessionTypesPreviewStartHaveMediaAndCuesAndEveryExercisePageOpens() {
        val container = runBlocking {
            openGym(appContext, fixedClock).also { seedOnboarding(it, allNoHealthAnswers()) }
        }
        compose.setContent {
            AppRoot(
                dependencies = container,
                darkTheme = false,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                reduceMotion = false,
                zoneId = ZoneOffset.UTC,
            )
        }

        val seenTypes = mutableSetOf<SessionType>()
        val openedExerciseIds = mutableSetOf<String>()

        repeat(4) {
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("home_preview_button").fetchSemanticsNodes().isNotEmpty()
            }
            val expectedPreview = runBlocking { requireNotNull(container.plan.next.first()) }
            assertTrue("Expected slots for ${expectedPreview.type}", expectedPreview.slots.isNotEmpty())
            seenTypes += expectedPreview.type

            // Open Preview in UI
            compose.onNodeWithTag("home_preview_button").performClick()
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("preview_start_button").fetchSemanticsNodes().isNotEmpty()
            }

            // Every slot must have real bundled animated media, decodable asset, non-empty cues, and a working exercise page
            for (slot in expectedPreview.slots) {
                val ex = slot.exercise
                assertTrue("Expected non-empty Persian cues for ${ex.id}", ex.cuesFa.isNotEmpty())
                val media = container.catalog.media(ex.id)
                assertTrue("Expected bundled Animated media for ${ex.id}", media is ExerciseMedia.Animated)
                val path = (media as ExerciseMedia.Animated).path
                assertNotNull("Expected decodable asset $path", loadMediaDrawableSafely(appContext, path, stillOnly = true))

                compose.onNodeWithTag("preview_exercise_${ex.id}").performScrollTo().performClick()
                compose.waitUntil(5_000L) {
                    compose.onAllNodesWithTag("exercise_detail_screen").fetchSemanticsNodes().isNotEmpty() &&
                        compose.onAllNodesWithTag("exercise_media_animated").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("exercise_cues_card").performScrollTo().assertIsDisplayed()
                openedExerciseIds += ex.id

                compose.onNodeWithTag("exercise_detail_back").performClick()
                compose.waitUntil(5_000L) {
                    compose.onAllNodesWithTag("preview_screen").fetchSemanticsNodes().isNotEmpty()
                }
            }

            // Start the session from Preview in UI and verify ActiveSessionScreen renders
            compose.onNodeWithTag("preview_start_button").performClick()
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("active_session_screen").fetchSemanticsNodes().isNotEmpty()
            }

            // Complete and finish the session so the planner advances to the next of the 4 session types
            runBlocking { completeCurrentSession(container) }
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
            }
        }

        assertEquals(
            setOf(SessionType.UPPER_A, SessionType.LOWER_A, SessionType.UPPER_B, SessionType.LOWER_B),
            seenTypes,
        )
        assertTrue("Expected multiple distinct exercises verified across all 4 sessions", openedExerciseIds.size >= 16)
    }

    @Test fun singleHealthYesOrUnknownBlocksAllUiRoutesFromStartingSession() {
        val baseNo = allNoHealthAnswers()
        val blockingCases = listOf(
            "redFlag_YES" to baseNo.copy(redFlags = baseNo.redFlags + (RedFlag.EXERTIONAL_CHEST_PAIN to HealthAnswer.YES)),
            "redFlag_UNKNOWN" to baseNo.copy(redFlags = baseNo.redFlags + (RedFlag.EXERTIONAL_CHEST_PAIN to HealthAnswer.UNKNOWN)),
            "condition_YES" to baseNo.copy(conditions = baseNo.conditions + (HealthTag.LOWER_BACK to HealthAnswer.YES)),
            "condition_UNKNOWN" to baseNo.copy(conditions = baseNo.conditions + (HealthTag.SHOULDER to HealthAnswer.UNKNOWN)),
            "currentPain_YES" to baseNo.copy(currentPain = HealthAnswer.YES),
            "currentPain_UNKNOWN" to baseNo.copy(currentPain = HealthAnswer.UNKNOWN),
            "relatedSurgery_YES" to baseNo.copy(relatedSurgery = HealthAnswer.YES),
            "relatedSurgery_UNKNOWN" to baseNo.copy(relatedSurgery = HealthAnswer.UNKNOWN),
        )

        var activeContainer by mutableStateOf<AppContainer?>(null)
        var epoch by mutableIntStateOf(0)

        compose.setContent {
            activeContainer?.let { deps ->
                key(epoch) {
                    AppRoot(
                        dependencies = deps,
                        darkTheme = false,
                        nowProvider = { fixedInstant },
                        armingDelayMs = 0L,
                        zoneId = ZoneOffset.UTC,
                    )
                }
            }
        }

        for ((label, answers) in blockingCases) {
            appContext.deleteDatabase("gym.db")
            val container = runBlocking {
                openGym(appContext, fixedClock).also { seedOnboarding(it, answers) }
            }
            compose.runOnUiThread {
                activeContainer = container
                epoch++
            }
            compose.waitUntil(5_000L) {
                compose.onAllNodesWithTag("closed_gate_card").fetchSemanticsNodes().isNotEmpty()
            }

            // Confirm NO route in the UI can preview or start a session
            compose.onNodeWithTag("closed_gate_card").assertIsDisplayed()
            compose.onNodeWithTag("home_preview_button").assertDoesNotExist()
            compose.onNodeWithTag("home_short_button").assertDoesNotExist()
            compose.onNodeWithTag("home_resume_button").assertDoesNotExist()
            compose.onNodeWithTag("preview_start_button").assertDoesNotExist()
            compose.onNodeWithTag("active_session_screen").assertDoesNotExist()

            // Confirm repository/controller level enforces the same closed gate
            val gate = runBlocking { container.health.gate.first() }
            assertNotEquals("Gate must stay closed for $label", TrainingGate.Open, gate)
            assertNull("Plan preview must be null for $label", runBlocking { container.plan.next.first() })
            val startResult = runBlocking { container.session.start(SessionVariant.FULL, emptyMap()) }
            assertTrue("Expected StartResult.GateClosed for $label, got $startResult", startResult is StartResult.GateClosed)
        }
    }
}

/**
 * Verifies a fresh launch through the real MainActivity + GymApplication wiring (not fakes,
 * using OfflineGymApplication only to prevent live network calls during JVM tests)
 * reaches the first onboarding screen cleanly without crashing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = OfflineGymApplication::class, sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class RealAppLaunchEndToEndTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun freshMainActivityLaunchWithRealGymApplicationReachesOnboarding() {
        compose.waitUntil(10_000L) {
            compose.onAllNodesWithTag("onb_disclaimer_checkbox").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("راه‌اندازی اولیه").assertIsDisplayed()
        compose.onNodeWithTag("onb_disclaimer_checkbox").assertIsDisplayed()
        compose.onNodeWithTag("onb_continue_button").assertIsNotEnabled()
    }
}
