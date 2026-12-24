package tech.levian.body.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.Notification
import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import org.robolectric.Robolectric
import org.robolectric.Shadows
import tech.levian.body.platform.startTestWorkout
import tech.levian.body.platform.ACTIVE_SESSION_ENTRY
import tech.levian.body.platform.ShortWorkoutActivity
import tech.levian.body.platform.ReminderReceiver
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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
import tech.levian.body.contract.EquipmentRepository
import tech.levian.body.contract.HealthRepository
import tech.levian.body.contract.OnboardingRepository
import tech.levian.body.data.ReminderDelivery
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

    private fun tinyValidJpeg(): ByteArray {
        val bmp = android.graphics.Bitmap.createBitmap(120, 160, android.graphics.Bitmap.Config.ARGB_8888)
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun captureStartPhoto() {
        waitForTag("photo_camera_screen")
        compose.onNodeWithTag("photo_start_badge").assertIsDisplayed()
        compose.onNodeWithTag("camera_timer_0").performScrollTo().performClick()
        compose.onNodeWithTag("camera_capture_button").performClick()
        waitForTag("photo_review_save_button")
        compose.onNodeWithTag("photo_review_save_button").performClick()
    }

    private fun answerNoAndContinue() {
        compose.onNodeWithTag("health_redflags_none_remaining").performScrollTo().performClick()
        compose.onNodeWithTag("health_current_pain_NO").performScrollTo().performClick()
        compose.onNodeWithTag("health_related_surgery_NO").performScrollTo().performClick()
        compose.onNodeWithTag("health_conditions_none_remaining").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("onb_continue_button").performClick()
    }

    @Test fun independentRoomObserversCannotExposeATemporaryEquipmentButton() {
        val real = runBlocking {
            openGym(appContext, fixedClock).also {
                it.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant))
                it.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 30, Experience.INTERMEDIATE, 60))
            }
        }
        // Hold notifications, not writes. The profile observer can see a committed
        // questionnaire before the independent health observer publishes its gate.
        val steps = MutableStateFlow(runBlocking { real.onboarding.state.first() })
        val gates = MutableStateFlow(runBlocking { real.health.gate.first() })
        val onboarding = object : OnboardingRepository by real.onboarding {
            override val state = steps
        }
        val health = object : HealthRepository by real.health {
            override val gate = gates
        }
        val gear = MutableSharedFlow<List<Equipment>>(replay = 1)
        val equipment = object : EquipmentRepository by real.equipment {
            override val equipment = gear
        }
        val container = real.copy(onboarding = onboarding, health = health, equipment = equipment)
        compose.setContent { AppRoot(container, nowProvider = fixedClock::instant) }
        waitForTag("health_questionnaire_form")
        answerNoAndContinue()
        compose.waitUntil(5_000L) { runBlocking { real.onboarding.state.first().health != null } }
        val saved = runBlocking { real.onboarding.state.first() }
        assertEquals(OnboardingStep.EQUIPMENT, saved.currentStep)
        compose.onNodeWithTag("dumbbell_mode_both_hands").assertDoesNotExist()

        steps.value = saved
        compose.onNodeWithTag("closed_gate_card").assertDoesNotExist()
        compose.onNodeWithTag("dumbbell_mode_both_hands").assertDoesNotExist()
        gates.value = runBlocking { real.health.gate.first() }
        compose.onNodeWithTag("dumbbell_mode_both_hands").assertDoesNotExist()
        val defaults = runBlocking { real.equipment.equipment.first() }
        assertTrue(defaults.isNotEmpty())
        assertTrue(gear.tryEmit(defaults))
        compose.onNodeWithTag("dumbbell_mode_both_hands").assertIsDisplayed().performClick()
        compose.onNodeWithTag("onb_continue_button").performClick()
        compose.waitUntil(5_000L) { runBlocking { real.onboarding.state.first().gym != null } }
        val afterGym = runBlocking { real.onboarding.state.first() }
        assertEquals(OnboardingStep.TRAINING_STYLE, afterGym.currentStep)
        assertEquals(DumbbellEntryMode.BOTH_HANDS, afterGym.gym?.dumbbellMode)
        assertEquals(defaults, afterGym.gym?.items)
        compose.onNodeWithTag("onb_style_bodyweight").assertDoesNotExist()
        steps.value = afterGym
        compose.onNodeWithTag("onb_style_bodyweight").assertIsDisplayed()
    }

    @Test fun onboardingToUpperAWithClusterNormalSetRecreateResumeFinishAndHistory() {
        val initialContainer = runBlocking { openGym(appContext, fixedClock) }
        var containerState by mutableStateOf<AppContainer>(initialContainer)
        var recreateEpoch by mutableIntStateOf(0)
        val sampleJpeg = tinyValidJpeg()

        compose.setContent {
            key(recreateEpoch) {
                AppRoot(
                    dependencies = containerState,
                    darkTheme = false,
                    nowProvider = { fixedInstant },
                    armingDelayMs = 0L,
                    zoneId = ZoneOffset.UTC,
                    initialCameraPermissionGranted = true,
                    cameraPreviewOverride = { _, registerCapture ->
                        registerCapture { onBytes -> onBytes(sampleJpeg) }
                    },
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
        answerNoAndContinue()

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

        // Start Upper A with the suggested photo
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("preview_start_button").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("preview_start_button").performClick()
        captureStartPhoto()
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

        // Now on Set 1 of 3 (simple 3-set plan, no clusters): set working weight if empty
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("rate_ok").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        if (runBlocking { initialContainer.session.active.first()?.target?.loadGrams } == null) {
            compose.onNodeWithTag("weight_plus").performScrollTo().performClick()
            compose.waitForIdle()
        }

        // Set 1 -> rate OK -> rest -> skip
        compose.onNodeWithTag("rate_ok").assertIsEnabled().performClick()
        skipTimerUi("set_1")

        // The next set is ready without another weight entry.
        compose.onNodeWithText("وزنهٔ ست قبلی همین جلسه").assertExists()
        compose.onNodeWithText("اولین ثبت این حرکت").assertDoesNotExist()

        // Skip remaining sets of slot 0 so we reach slot 1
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

    private fun click(tag: String) {
        waitForTag(tag)
        val scrollable = hasTestTag(tag) and hasAnyAncestor(hasScrollAction())
        if (compose.onAllNodes(scrollable).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithTag(tag).performScrollTo()
        }
        compose.onNodeWithTag(tag).performClick()
    }

    @Test fun foodFiltersSwapsLogsAndMorningTrainingSurviveReopen() {
        var gym by mutableStateOf(runBlocking {
            openGym(appContext, fixedClock).also { seedOnboarding(it, allNoHealthAnswers()) }
        })
        compose.setContent { key(gym) { AppRoot(gym, nowProvider = fixedClock::instant, zoneId = fixedClock.zone) } }
        // The preview and week cards load above Food and move its tap target.
        fun openFood(label: Int) {
            waitForTag("home_preview_button")
            waitForTag("home_open_streak_button")
            val button = hasTestTag("home_open_food_button") and hasText(appContext.getString(label))
            compose.waitUntil(5000) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
            click("home_open_food_button")
        }
        openFood(tech.levian.body.R.string.home_food_setup_btn)
        click("food_window_start_plus")
        click("food_setup_next_button")
        click("food_allergen_DAIRY")
        click("food_setup_next_button")
        click("food_setup_save_button")

        fun readDay() = runBlocking { requireNotNull(gym.food.today.first()) }
        fun checkMeals(day: FoodDay) {
            assertEquals(2, day.meals.size)
            day.meals.forEachIndexed { index, meal ->
                val dish = requireNotNull(meal.dish)
                compose.onNodeWithTag("food_meal_dish_name_$index").assertTextContains(dish.nameFa)
                assertTrue(meal.alternatives.isNotEmpty())
                (meal.alternatives + dish).forEach { option ->
                    assertTrue(option.portions.isNotEmpty())
                    assertTrue(option.portions.all { Allergen.DAIRY !in requireNotNull(it.food.allergens) })
                }
            }
        }
        waitForTag("food_meal_dish_name_0")
        val initial = readDay()
        checkMeals(initial)
        assertEquals(MealMoment.BEFORE_TRAINING, initial.meals.first().moment)
        val replacement = initial.meals.first().alternatives.first()
        click("food_swap_0_${replacement.id}")
        compose.waitUntil(5000) { readDay().meals.first().dish == replacement }
        compose.waitUntil(5000) {
            compose.onAllNodes(hasTestTag("food_meal_dish_name_0") and hasText(replacement.nameFa))
                .fetchSemanticsNodes().isNotEmpty()
        }
        click("food_meal_log_btn_0")
        click("food_log_sheet_save_button")
        val log = runBlocking { gym.food.log(initial.date).first { it.isNotEmpty() }.single() }
        assertEquals(replacement.id, log.dishId)
        click("food_today_edit_setup")
        repeat(18) { click("food_training_time_minus") }
        compose.onNodeWithTag("food_training_time_value").assertTextContains("۰۹:۰۰", substring = true)
        click("food_setup_next_button")
        click("food_setup_next_button")
        click("food_setup_save_button")
        waitForTag("food_timing_choices_card")
        val morning = readDay()
        assertEquals(LocalTime.of(9, 0), morning.trainingTime)
        assertEquals(MealMoment.AFTER_TRAINING, morning.meals.first().moment)
        checkMeals(morning)
        click("food_day_choice_${morning.choices.indexOf(DayChoice.KeepPlan)}")
        compose.waitUntil(5000) { readDay().choices.isEmpty() }
        val reopened = runBlocking { openGym(appContext, fixedClock) }
        compose.runOnIdle { gym = reopened }
        openFood(tech.levian.body.R.string.home_food_open_btn)
        waitForTag("food_meal_dish_name_0")
        checkMeals(readDay())
        assertEquals(LocalTime.of(9, 0), readDay().trainingTime)
        assertEquals(setOf(Allergen.DAIRY), runBlocking { gym.food.profile.first()!!.allergens })
        compose.onNodeWithTag("food_log_delete_${log.id}").performScrollTo().assertIsDisplayed()
        assertEquals(log, runBlocking { gym.food.log(morning.date).first().single() })
    }

    @Test fun weekMoveAndPauseUseTheSameRoomCalendar() {
        val gym = runBlocking {
            val setup = openGym(appContext, Clock.offset(fixedClock, java.time.Duration.ofDays(-7)))
            seedOnboarding(setup, allNoHealthAnswers())
            openGym(appContext, fixedClock)
        }
        compose.setContent { AppRoot(gym, nowProvider = fixedClock::instant, zoneId = fixedClock.zone) }
        val today = fixedInstant.atZone(fixedClock.zone).toLocalDate()
        // Week and preview arrive independently. The missed-day card above
        // the week strip moves its tap target when the preview arrives last.
        waitForTag("missed_day_move_button")
        click("home_open_streak_button")
        click("streak_move_session_button")
        click("move_day_${today.plusDays(1)}")
        waitForTag("move_session_saved_banner")
        assertEquals(today.plusDays(1), runBlocking { gym.streak.week.first()!!.movedTo })
        click("move_session_done_button")
        waitForTag("streak_moved_banner")
        click("streak_add_pause_button")
        click("pause_kind_TRAVEL")
        click("pause_save_button")
        val pause = runBlocking { gym.streak.pauses.first { it.isNotEmpty() }.single() }
        assertEquals(PauseKind.TRAVEL, pause.period.kind)
        // The Room row can arrive before the save sheet closes and the
        // refreshed week shifts the pause list down below both banners.
        waitForTag("streak_feedback_banner")
        waitForTag("streak_paused_banner")
        click("streak_end_pause_${pause.id}")
        click("pause_end_confirm_button")
        compose.waitUntil(5000) { runBlocking { gym.streak.pauses.first().single().period.lastDay == today } }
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
        runBlocking { assertEquals(LogResult.Saved(original), real.session.logSet(original, 20_000, 8, SetRating.OK)) }

        // Room has committed rest, but the UI still has the previous cursor.
        assertTrue(runBlocking { real.timer.state.first() } is TimerState.Running)
        compose.onNodeWithTag("timer_skip").assertDoesNotExist()
        delayed.value = realSession(real)
        compose.onNodeWithTag("timer_undo").assertIsDisplayed()
        compose.onNodeWithTag("timer_skip").performClick()
        compose.waitUntil(5_000L) { runBlocking { real.timer.state.first() } == TimerState.Idle }
        delayed.value = realSession(real)
        compose.onNodeWithTag("timer_skip").assertDoesNotExist()
        assertEquals(original.copy(setIndex = 1), delayed.value.position)
    }

    private fun waitForTag(tag: String) = compose.waitUntil(10_000L) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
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
        val sampleJpeg = tinyValidJpeg()
        compose.setContent {
            AppRoot(
                dependencies = container,
                darkTheme = false,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                reduceMotion = false,
                zoneId = ZoneOffset.UTC,
                initialCameraPermissionGranted = true,
                cameraPreviewOverride = { _, registerCapture ->
                    registerCapture { onBytes -> onBytes(sampleJpeg) }
                },
            )
        }

        val seenTypes = mutableSetOf<SessionType>()
        val openedExerciseIds = mutableSetOf<String>()

        repeat(4) { index ->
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

            // Every slot has verified video or the designated search link, non-empty cues, 3 normal sets, and a working exercise page
            for (slot in expectedPreview.slots) {
                val ex = slot.exercise
                assertEquals(3, slot.plannedSets)
                assertNull(slot.clusterPattern)
                if (ex.id == "hanging_leg_raise") assertTrue(ex.youtube is YoutubeLink.Search)
                else assertTrue("Expected verified YouTube video for ${ex.id}", ex.youtube is YoutubeLink.Verified)
                assertTrue("Expected non-empty Persian cues for ${ex.id}", ex.cuesFa.isNotEmpty())

                compose.onNodeWithTag("preview_exercise_${ex.id}").performScrollTo().performClick()
                compose.waitUntil(5_000L) {
                    compose.onAllNodesWithTag("exercise_detail_screen").fetchSemanticsNodes().isNotEmpty() &&
                        compose.onAllNodesWithTag("exercise_media_animated", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("exercise_cues_card").performScrollTo().assertIsDisplayed()
                openedExerciseIds += ex.id

                compose.onNodeWithTag("exercise_detail_back").performClick()
                compose.waitUntil(5_000L) {
                    compose.onAllNodesWithTag("preview_screen").fetchSemanticsNodes().isNotEmpty()
                }
            }

            // Choose a photo before starting, same-day confirmation applies on index > 0.
            compose.onNodeWithTag("preview_start_button").performClick()
            captureStartPhoto()
            if (index > 0) {
                waitForTag("confirm_second_session")
                assertNull(runBlocking { container.session.active.first() })
                if (index == 1) {
                    compose.onNodeWithText(appContext.getString(tech.levian.body.R.string.cancel)).performClick()
                    compose.onNodeWithTag("preview_screen").assertExists()
                    assertNull(runBlocking { container.session.active.first() })
                    compose.onNodeWithTag("preview_start_button").performClick()
                    waitForTag("confirm_second_session")
                }
                compose.onNodeWithTag("confirm_second_session").performClick()
            }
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

/** Real activity, receiver, alarm actions and Room. Only the clock and Android OS are simulated. */
class ClockedGymApplication : OfflineGymApplication() {
    @Volatile var now: Instant = Instant.parse("2026-12-11T12:00:00Z")
    val clock = object : Clock() {
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = fixed(now, zone)
    }
    override suspend fun openContainer() = openGym(this, clock)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ClockedGymApplication::class, sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class RealReminderEntryEndToEndTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<ClockedGymApplication>()

    private fun route(name: String) = Intent(app, MainActivity::class.java)
        .putExtra(AppRoutes.EXTRA_ROUTE, name)

    private fun waitFor(tag: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun missedReminderActionsAndActivityRecreation() {
        val gym = runBlocking { app.dependencies.await() }
        runBlocking {
            startTestWorkout(gym)
            gym.session.finish()
        }
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        Shadows.shadowOf(manager).setNotificationsEnabled(true)

        val controller = Robolectric.buildActivity(MainActivity::class.java, route(AppRoutes.REMINDERS)).setup()
        waitFor("reminders_screen")
        waitFor("reminders_permission_granted_banner")
        compose.onNodeWithTag("reminder_kind_MISSED").performScrollTo().performClick()
        compose.onNodeWithTag("reminders_save_button").performClick()
        compose.waitUntil(5000) { runBlocking { ReminderKind.MISSED in gym.reminders.settings.first().enabled } }

        // Let the settings observer register the alarm before jumping the clock three days.
        val alarms = Shadows.shadowOf(app.getSystemService(AlarmManager::class.java))
        val nextCheck = runBlocking { requireNotNull((gym.reminders as ReminderDelivery).schedule().nextCheck) }
        compose.waitUntil(5000) { alarms.scheduledAlarms.any { it.triggerAtMs == nextCheck.toEpochMilli() } }

        fun missAt(iso: String): Notification {
            app.now = Instant.parse(iso)
            runBlocking { app.trainingReminders.receive(Intent(Intent.ACTION_TIME_CHANGED)) }
            compose.waitUntil(10_000) { manager.activeNotifications.isNotEmpty() }
            return manager.activeNotifications.single().notification
        }
        val first = missAt("2026-12-14T19:00:00Z")
        val posted = first.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("reminder_kind_MISSED") and hasText(posted)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("reminder_kind_MISSED").performScrollTo().assertTextContains(posted)
        first.contentIntent.send()
        val body = Shadows.shadowOf(app).nextStartedActivity
        assertEquals(AppRoutes.HOME, body.getStringExtra(AppRoutes.EXTRA_ROUTE))
        controller.newIntent(body)
        waitFor("home_screen")
        first.actions.last().actionIntent.send()
        // Robolectric records the OS broadcast. Dispatch its actual payload to the receiver's handler.
        val move = Shadows.shadowOf(app).broadcastIntents.last {
            it.component?.className == ReminderReceiver::class.java.name
        }
        runBlocking { app.trainingReminders.receive(move) }
        compose.waitUntil(10_000) { runBlocking { gym.streak.week.first()?.movedTo.toString() == "2026-12-15" } }
        compose.waitUntil(5000) { manager.activeNotifications.isEmpty() }

        val moved = missAt("2026-12-15T19:00:00Z")
        // A delayed tap from the original notice must neither move today's workout nor dismiss its notice.
        assertNotEquals(first.actions.last().actionIntent, moved.actions.last().actionIntent)
        first.actions.last().actionIntent.send()
        val staleMove = Shadows.shadowOf(app).broadcastIntents.last { it.action == move.action }
        runBlocking { app.trainingReminders.receive(staleMove) }
        assertEquals(LocalDate.parse("2026-12-15"), runBlocking { gym.streak.week.first()?.movedTo })
        assertEquals(1, manager.activeNotifications.size)
        moved.actions.first().actionIntent.send()
        val shortIntent = Shadows.shadowOf(app).nextStartedActivity
        assertEquals(ShortWorkoutActivity::class.java.name, shortIntent.component!!.className)
        val action = Robolectric.buildActivity(ShortWorkoutActivity::class.java,
            shortIntent).setup()
        compose.waitUntil(10_000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            action.get().isFinishing
        }
        val launch = Shadows.shadowOf(app).nextStartedActivity
        action.pause().stop().destroy()
        controller.newIntent(launch)
        waitFor("active_session_screen")
        val running = runBlocking { requireNotNull(gym.session.active.first()) }
        assertEquals(SessionVariant.SHORT, running.preview.variant)
        assertEquals(running.id, launch.getLongExtra(ACTIVE_SESSION_ENTRY, -1))

        // Restore using the same launch intent and saved bundle Android would hand a new process.
        val state = Bundle()
        controller.pause().saveInstanceState(state).stop().destroy()
        val restored = Robolectric.buildActivity(MainActivity::class.java, launch)
            .create(state).start().restoreInstanceState(state).postCreate(state).resume().visible()
        waitFor("active_session_screen")
        restored.newIntent(route(AppRoutes.PHOTOS))
        waitFor("photo_gallery_screen")
        restored.get().onBackPressedDispatcher.onBackPressed()
        waitFor("home_screen")
        val afterBack = Bundle()
        restored.pause().saveInstanceState(afterBack).stop().destroy()
        val reopened = Robolectric.buildActivity(MainActivity::class.java, route(AppRoutes.PHOTOS))
            .create(afterBack).start().restoreInstanceState(afterBack).postCreate(afterBack).resume().visible()
        waitFor("home_screen")
        compose.onNodeWithTag("photo_gallery_screen").assertDoesNotExist()
        reopened.newIntent(route(AppRoutes.BACKUP))
        waitFor("backup_screen")
        reopened.pause().stop().destroy()
        val history = route(AppRoutes.PHOTOS).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        val recents = Robolectric.buildActivity(MainActivity::class.java, history).setup()
        waitFor("home_screen")
        compose.onNodeWithTag("photo_gallery_screen").assertDoesNotExist()
        recents.pause().stop().destroy()
    }
}
