package tech.levian.body.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.core.app.ActivityOptionsCompat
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
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp

/**
 * Functional Compose UI tests for B3:
 * - 6-step onboarding order, step-by-step persistence, and resume at saved step
 * - Health questionnaire starts unanswered (no preselection) with fast explicit section helpers
 * - Closed-gate logic: RedFlag Blocked -> clearance opens; Condition NeedsSpecialistLimits -> specialist limits open
 * - Dedicated current-pain blocked state copy
 * - Equipment editor availability & dumbbell entry mode persistence
 * - Finished Home missed-day card with real planned sets
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class OnboardingAndGateFlowTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-10T18:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test fun freshInstallRestoresCompletedOnboardingToHome() = restoreFromFirstStep(complete = true)

    @Test fun freshInstallRestoresPartiallySavedOnboardingToProfile() = restoreFromFirstStep(complete = false)

    private fun restoreFromFirstStep(complete: Boolean) {
        val phone = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        val uri = "content://test/saved.bsbak"
        val password = "test".toCharArray()
        runBlocking {
            val saved = fakeApp(FakeScenario.UPPER_A, fixedClock).onboarding.state.first()
            phone.backup.export("blank", password, false)
            phone.onboarding.save(requireNotNull(saved.disclaimer))
            if (complete) {
                listOfNotNull(saved.profile, saved.health, saved.gym, saved.style, saved.schedule).forEach { phone.onboarding.save(it) }
            }
            phone.backup.export(uri, password, false)
            phone.backup.inspect("blank", password)
            phone.backup.restore("blank", password)
        }
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I,
                    options: ActivityOptionsCompat?) {
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(Uri.parse(uri)))
                }
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                AppRoot(phone, nowProvider = { fixedInstant })
            }
        }
        compose.onNodeWithText("بازیابی از پشتیبان").performClick()
        compose.onNodeWithTag("backup_pick_file_button").assertIsDisplayed()
        compose.onNodeWithTag("backup_back_button").performClick()
        compose.onNodeWithTag("onb_continue_button").assertIsNotEnabled()
        compose.onNodeWithText("بازیابی از پشتیبان").performClick()
        compose.onNodeWithTag("backup_pick_file_button").performClick()
        compose.onNodeWithTag("backup_restore_password").performTextInput("test")
        compose.onNodeWithTag("backup_inspect_button").performScrollTo().performClick()
        compose.onNodeWithTag("backup_confirm_restore_button").performScrollTo().performClick()
        compose.onNodeWithTag("backup_screen").assertDoesNotExist()
        if (complete) compose.onNodeWithTag("home_screen").assertIsDisplayed()
        else compose.onNodeWithTag("onb_step_counter").assertTextContains("۲ از ۶", substring = true)
    }

    @Test fun fullOnboardingWizardSavesStepByStepAndReachesHome() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }

        // Step 1: Disclaimer — button disabled until explicitly checked (ONB-02)
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۱ از ۶", substring = true)
        compose.onNodeWithTag("onb_continue_button").assertIsNotEnabled()
        compose.onNodeWithTag("onb_disclaimer_checkbox").performClick()
        compose.onNodeWithTag("onb_continue_button").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(OnboardingStep.PROFILE, runBlocking { container.onboarding.state.first().currentStep })

        // Step 2: Profile — defaults work without entering body weight (ONB-05, ONB-07)
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۲ از ۶", substring = true)
        compose.onNodeWithTag("onb_continue_button").performClick()
        compose.waitForIdle()
        assertEquals(OnboardingStep.HEALTH, runBlocking { container.onboarding.state.first().currentStep })

        // Step 3: Health — 0 of 20 preselected (no preselection), button shows remaining count and does not advance until all answered
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۳ از ۶", substring = true)
        compose.onNodeWithTag("health_answered_count").assertTextContains("۰ از ۲۰", substring = true)
        compose.onNodeWithTag("onb_continue_button").assertTextContains("۲۰ پرسش بی‌پاسخ", substring = true)
        compose.onNodeWithTag("onb_continue_button").performClick()
        compose.waitForIdle()
        assertEquals(OnboardingStep.HEALTH, runBlocking { container.onboarding.state.first().currentStep })

        compose.onNodeWithTag("health_redflags_none_remaining").performScrollTo().performClick()
        compose.onNodeWithTag("health_current_pain_NO").performScrollTo().performClick()
        compose.onNodeWithTag("health_related_surgery_NO").performScrollTo().performClick()
        compose.onNodeWithTag("health_conditions_none_remaining").performScrollTo().performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("health_answered_count").assertTextContains("۲۰ از ۲۰", substring = true)
        compose.onNodeWithTag("onb_continue_button").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(OnboardingStep.EQUIPMENT, runBlocking { container.onboarding.state.first().currentStep })

        // Step 4: Equipment + dumbbell mode
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۴ از ۶", substring = true)
        compose.onNodeWithTag("dumbbell_mode_both_hands").performClick()
        compose.onNodeWithTag("onb_continue_button").performClick()
        compose.waitForIdle()
        assertEquals(OnboardingStep.TRAINING_STYLE, runBlocking { container.onboarding.state.first().currentStep })
        assertEquals(DumbbellEntryMode.BOTH_HANDS, runBlocking { container.onboarding.state.first().gym?.dumbbellMode })

        // Step 5: Training style (independent toggles)
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۵ از ۶", substring = true)
        compose.onNodeWithTag("onb_style_clusters").performClick() // turn clusters off independently
        compose.onNodeWithTag("onb_continue_button").performClick()
        compose.waitForIdle()
        val style = runBlocking { requireNotNull(container.onboarding.state.first().style) }
        assertTrue(style.bodyweight)
        assertFalse(style.clusters)

        // Step 6: Schedule -> finishes onboarding and opens Home
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۶ از ۶", substring = true)
        compose.onNodeWithTag("onb_continue_button").performClick()
        compose.waitForIdle()

        assertEquals(OnboardingStep.COMPLETE, runBlocking { container.onboarding.state.first().currentStep })
        compose.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    @Test fun onboardingResumesAtSavedStepAfterRestart() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        runBlocking {
            container.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant))
            container.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 32, Experience.INTERMEDIATE, 60))
        }

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }

        // Resumes directly at Step 3 (HEALTH)
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۳ از ۶", substring = true)
        compose.onNodeWithTag("health_questionnaire_form").assertIsDisplayed()
    }

    @Test fun redFlagBlocksTrainingUntilPhysicianClearanceRecorded() {
        val container = fakeApp(FakeScenario.HEALTH_GATE_CLOSED, fixedClock)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }

        // Gate is Blocked: no path to start session, closed gate card shown with clearance CTA
        compose.onNodeWithTag("closed_gate_card").assertIsDisplayed()
        compose.onNodeWithTag("home_preview_button").assertDoesNotExist()
        compose.onNodeWithTag("gate_confirm_clearance_button").assertIsDisplayed().performClick()
        compose.waitForIdle()

        // After recording physician clearance, gate opens and Home shows next session
        assertEquals(TrainingGate.Open, runBlocking { container.health.gate.first() })
        compose.onNodeWithTag("home_preview_button").assertIsDisplayed()
    }

    @Test fun conditionRequiresSpecialistLimitsBeforeOpeningGate() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val answersWithShoulder = HealthAnswers(
            conditions = HealthTag.entries.associateWith {
                if (it == HealthTag.SHOULDER) HealthAnswer.YES else HealthAnswer.NO
            },
            redFlags = RedFlag.entries.associateWith { HealthAnswer.NO },
            relatedSurgery = HealthAnswer.NO,
            currentPain = HealthAnswer.NO,
        )
        runBlocking { container.health.update(answersWithShoulder) }

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }

        assertTrue(runBlocking { container.health.gate.first() } is TrainingGate.NeedsSpecialistLimits)
        compose.onNodeWithTag("closed_gate_card").assertIsDisplayed()
        compose.onNodeWithTag("home_preview_button").assertDoesNotExist()

        // Open specialist movement limits screen, pick OVERHEAD, save -> gate opens
        compose.onNodeWithTag("gate_set_limits_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("health_management_screen").assertIsDisplayed()
        compose.onNodeWithTag("limit_tag_OVERHEAD").performScrollTo().performClick()
        compose.onNodeWithTag("limits_save_button").performClick()
        compose.waitForIdle()

        assertEquals(TrainingGate.Open, runBlocking { container.health.gate.first() })
        compose.onNodeWithTag("health_back_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("home_preview_button").assertIsDisplayed()
    }

    @Test fun currentPainShowsDedicatedBlockedMessageAndOpensAfterSpecialistLimits() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val answersWithPain = HealthAnswers(
            conditions = HealthTag.entries.associateWith { HealthAnswer.NO },
            redFlags = RedFlag.entries.associateWith { HealthAnswer.NO },
            relatedSurgery = HealthAnswer.NO,
            currentPain = HealthAnswer.UNKNOWN,
        )
        runBlocking { container.health.update(answersWithPain) }

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }

        compose.onNodeWithTag("closed_gate_card").assertIsDisplayed()
        compose.onNodeWithText("به‌علت درد فعلی، شروع تمرین متوقف است").assertIsDisplayed()
        compose.onNodeWithTag("home_preview_button").assertDoesNotExist()

        compose.onNodeWithTag("gate_set_limits_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("limits_save_button").performClick()
        compose.waitForIdle()

        assertEquals(TrainingGate.Open, runBlocking { container.health.gate.first() })
    }

    @Test fun equipmentEditorUpdatesAvailabilityAndDumbbellMode() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }

        compose.onNodeWithTag("home_open_equipment").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("equipment_editor_screen").assertIsDisplayed()

        compose.onNodeWithTag("dumbbell_mode_both_hands").performClick()
        compose.onNodeWithTag("equipment_toggle_cable").performScrollTo().performClick()
        compose.onNodeWithTag("equipment_save_button").performClick()
        compose.waitForIdle()

        val savedGear = runBlocking { container.equipment.equipment.first() }
        assertFalse(savedGear.first { it.id == "cable" }.available)
        assertEquals(DumbbellEntryMode.BOTH_HANDS, runBlocking { container.onboarding.state.first().gym?.dumbbellMode })
        compose.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    @Test fun missedDayHomeShowsRealPlannedSetsAndOpensShortPreview() {
        val container = fakeApp(FakeScenario.MISSED_DAY, fixedClock)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }

        compose.onNodeWithTag("home_missed_day_card").assertIsDisplayed()
        compose.onNodeWithText("ست‌های باقی‌ماندهٔ این هفته", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("missed_day_short_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("preview_screen").assertIsDisplayed()
    }

    @Test fun onboardingHealthShowsRemainingCountAndScrollsToFirstOpenQuestion() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        runBlocking {
            container.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant))
            container.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 30, Experience.INTERMEDIATE, 60))
        }

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L)
        }
        compose.onNodeWithTag("onb_step_counter").assertTextContains("۳ از ۶", substring = true)

        // Tap both section quick-fill buttons ("هیچ‌کدام را ندارم"), leaving current pain & related surgery open
        compose.onNodeWithTag("health_redflags_none_remaining").performScrollTo().performClick()
        compose.onNodeWithTag("health_conditions_none_remaining").performScrollTo().performClick()
        compose.waitForIdle()

        // Bottom button states exact remaining count (2) and tapping it scrolls to the first open question (current pain)
        compose.onNodeWithTag("onb_continue_button")
            .assertTextContains("۲ پرسش بی‌پاسخ", substring = true)
            .performClick()
        compose.waitForIdle()

        assertEquals(OnboardingStep.HEALTH, runBlocking { container.onboarding.state.first().currentStep })
        compose.onNodeWithTag("health_current_pain_NO").assertIsDisplayed()

        // Answering both remaining questions unlocks save & continue
        compose.onNodeWithTag("health_current_pain_NO").performClick()
        compose.onNodeWithTag("health_related_surgery_NO").performScrollTo().performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("onb_continue_button")
            .assertTextContains("ذخیرهٔ پاسخ‌ها و ادامه", substring = true)
            .performClick()
        compose.waitForIdle()
        assertEquals(OnboardingStep.EQUIPMENT, runBlocking { container.onboarding.state.first().currentStep })
    }
}
