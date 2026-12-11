package tech.levian.body.ui

import android.content.Context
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
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.format.formatBodyWeightKg
import tech.levian.body.ui.format.formatGoalDistanceText
import tech.levian.body.ui.format.formatReason
import tech.levian.body.ui.goals.GoalReportScreen
import tech.levian.body.ui.goals.GoalSetupScreen
import tech.levian.body.ui.session.SessionPreviewScreen
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class E1GoalsAndProgressionFlowTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2025-06-10T10:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test
    fun plainWordsGoalDistanceMatchesOwnerPrdAndAllStates() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Owner PRD exact example: start 90, target 88, current 89 -> «۱ کیلو از فاصلهٔ ۲ کیلویی طی شده»
        val ownerExample = Indicator(
            kind = IndicatorKind.WEIGHT,
            current = 89_000,
            span = Span(90_000, 88_000),
            progress = 0.5,
            state = IndicatorState.OK,
            samples = 3,
            measuredAt = fixedInstant,
        )
        assertEquals("۱ کیلو از فاصلهٔ ۲ کیلویی طی شده", formatGoalDistanceText(context, ownerExample))

        assertEquals("۸۲٫۹", formatBodyWeightKg(82_867))
        assertEquals("۱٫۱ کیلو از فاصلهٔ ۴ کیلویی طی شده",
            formatGoalDistanceText(context, ownerExample.copy(current = 82_867, span = Span(84_000, 80_000))))

        // Circumference in cm: start 92, target 86, current 89 -> «۳ سانتی‌متر از فاصلهٔ ۶ سانتی‌متری طی شده»
        val waistExample = Indicator(
            kind = IndicatorKind.WAIST,
            current = 890,
            span = Span(920, 860),
            progress = 0.5,
            state = IndicatorState.OK,
            samples = 1,
            measuredAt = fixedInstant,
        )
        assertEquals("۳ سانتی‌متر از فاصلهٔ ۶ سانتی‌متری طی شده", formatGoalDistanceText(context, waistExample))

        // Opposite direction
        val opposite = Indicator(
            kind = IndicatorKind.WEIGHT,
            current = 85_200,
            span = Span(84_000, 80_000),
            progress = 0.0,
            state = IndicatorState.OPPOSITE_DIRECTION,
            samples = 3,
            measuredAt = fixedInstant,
        )
        val oppText = requireNotNull(formatGoalDistanceText(context, opposite))
        assertTrue(oppText.contains("۱٫۲") && oppText.contains("مخالف"))

        // Passed target
        val passed = Indicator(
            kind = IndicatorKind.WEIGHT,
            current = 78_500,
            span = Span(84_000, 80_000),
            progress = 1.0,
            state = IndicatorState.PASSED_TARGET,
            samples = 3,
            measuredAt = fixedInstant,
        )
        val passedText = requireNotNull(formatGoalDistanceText(context, passed))
        assertTrue(passedText.contains("۴") && passedText.contains("۱٫۵"))

        // Zero distance (MAINTAIN)
        val maintain = Indicator(
            kind = IndicatorKind.WEIGHT,
            current = 80_600,
            span = Span(80_000, 80_000),
            progress = 1.0,
            state = IndicatorState.IN_RANGE,
            samples = 3,
            measuredAt = fixedInstant,
        )
        val maintainText = requireNotNull(formatGoalDistanceText(context, maintain))
        assertTrue(maintainText.contains("۰٫۶"))
    }

    @Test
    fun allProgressionReasonCodesRenderWithTypedArguments() {
        val reasons = listOf(
            Reason(ReasonCode.PROGRESS_STEP) to "یک پله بالا رفتیم",
            Reason(ReasonCode.LARGE_STEP, listOf(ReasonArg.Reps(17))) to "۱۷",
            Reason(ReasonCode.ABSENCE_RETURN, listOf(ReasonArg.Days(20), ReasonArg.Percent(10))) to "۲۰",
            Reason(ReasonCode.ABSENCE_RETURN, listOf(ReasonArg.Days(20), ReasonArg.Steps(2))) to "۲ پله",
            Reason(ReasonCode.BODYWEIGHT_MINIMUM, listOf(ReasonArg.Days(20), ReasonArg.Steps(2))) to "تکرار کمتر هم قبول است",
            Reason(ReasonCode.DELOAD, listOf(ReasonArg.Cycle(DeloadCause.TRAINING_WEEKS))) to "۶ هفته",
            Reason(ReasonCode.DELOAD, listOf(ReasonArg.Cycle(DeloadCause.HARD_SETS_AND_REGRESSIONS), ReasonArg.FewerRepsAllowed)) to "کمترین بار",
            Reason(ReasonCode.LIGHTER_CHOSEN, listOf(ReasonArg.FewerRepsAllowed)) to "کمترین بار",
            Reason(ReasonCode.RESUME_LOAD) to "پیش از آن",
            Reason(ReasonCode.ASSESSMENT_HOLD) to "متخصص",
        )
        val rendered = mutableListOf<String>()
        compose.setContent {
            BadansaziTheme {
                reasons.forEach { (reason, _) ->
                    rendered += formatReason(reason, { it }, { it })
                }
            }
        }
        compose.waitForIdle()
        reasons.forEachIndexed { idx, (reason, expected) ->
            assertTrue("Expected ${reason.code} to contain '$expected' but got '${rendered[idx]}'", rendered[idx].contains(expected))
        }
    }

    @Test
    fun deloadOfferCardAllowsAcceptOrDecline() {
        val app = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val base = runBlocking { requireNotNull(app.plan.next.first()) }
        val preview = base.copy(deloadOffer = DeloadOffer(afterSessionId = 4, cause = DeloadCause.TRAINING_WEEKS))
        var answered: Boolean? = null

        compose.setContent {
            BadansaziTheme {
                SessionPreviewScreen(
                    preview = preview,
                    swaps = emptyMap(),
                    equipment = emptyList(),
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    errorMessage = null,
                    exerciseName = { it },
                    equipmentName = { it },
                    onSelectVariant = {},
                    onRequestSwap = {},
                    onAnswerDeload = { _, accept -> answered = accept },
                    onStart = {},
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag("preview_deload_offer_card").assertExists()
        compose.onNodeWithTag("preview_start_button").assertIsNotEnabled()
        compose.onNodeWithTag("deload_accept_button").performClick()
        assertEquals(true, answered)
    }

    @Test
    fun quickWeightEntryTakesAtMostThreeTapsFromHome() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val initialCount = runBlocking { app.goals.measurements(MeasureKind.WEIGHT).first().size }

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        // Tap 1: open quick weight sheet from home
        compose.onNodeWithTag("home_quick_weight_button").performScrollTo().performClick()
        compose.onNodeWithTag("quick_weight_sheet").assertExists()

        // Tap 2: adjust +0.1 kg
        compose.onNodeWithTag("quick_weight_plus_01").performClick()

        // Tap 3: save
        compose.onNodeWithTag("quick_weight_save_button").performClick()
        compose.waitForIdle()

        val after = runBlocking { app.goals.measurements(MeasureKind.WEIGHT).first() }
        assertEquals(initialCount + 1, after.size)
        compose.onNodeWithTag("quick_weight_sheet").assertDoesNotExist()
    }

    @Test
    fun goalSetupWizardAndExplicitStartPointResetConfirmation() {
        val app = fakeApp(FakeScenario.NO_GOAL, fixedClock)
        var savedCount = 0

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        // Open Goal Setup from Home
        compose.onNodeWithTag("home_open_goals_button").performScrollTo().performClick()
        compose.onNodeWithTag("goal_setup_screen").assertExists()

        // Step 1: pick GAIN
        compose.onNodeWithTag("goal_direction_GAIN").performClick()
        compose.onNodeWithTag("goal_setup_next_button").performClick()

        // Step 2: start 70, target 75
        compose.onNodeWithTag("goal_weight_start_input").performTextReplacement("70")
        compose.onNodeWithTag("goal_weight_target_input").performTextReplacement("۷۵")
        compose.onNodeWithTag("goal_weight_start_input").assertTextContains("۷۰")
        compose.onNodeWithTag("goal_setup_next_button").performClick()

        // Step 3: skip waist/arm (both optional)
        compose.onNodeWithTag("goal_setup_next_button").performClick()

        // Step 4: save goal
        compose.onNodeWithTag("goal_setup_save_button").performClick()
        compose.waitForIdle()

        val created = runBlocking { requireNotNull(app.goals.goal.first()) }
        assertEquals(GoalDirection.GAIN, created.direction)
        assertEquals(Span(70_000, 75_000), created.weight)

        // Now edit goal and change start point -> must ask explicit confirmation!
        compose.onNodeWithTag("goal_report_edit_button").performClick()
        compose.onNodeWithTag("goal_setup_next_button").performClick()
        compose.onNodeWithTag("goal_weight_start_input").performTextReplacement("72")
        compose.onNodeWithTag("goal_weight_target_input").performTextReplacement("78")
        compose.onNodeWithTag("goal_setup_next_button").performClick()
        compose.onNodeWithTag("goal_setup_next_button").performClick()
        compose.onNodeWithTag("goal_setup_save_button").performClick()

        // Confirmation sheet must appear
        compose.onNodeWithTag("goal_reset_confirm_sheet").assertExists()
        // Decline reset -> keeps 70 kg baseline while updating target to 78 kg
        compose.onNodeWithTag("goal_reset_confirm_no").performClick()
        compose.waitForIdle()

        val keptBaseline = runBlocking { requireNotNull(app.goals.goal.first()) }
        assertEquals(70_000, keptBaseline.weight?.start)
        assertEquals(78_000, keptBaseline.weight?.target)

        // Edit again and CONFIRM reset -> updates start to 72 kg
        compose.onNodeWithTag("goal_report_edit_button").performClick()
        compose.onNodeWithTag("goal_setup_next_button").performClick()
        compose.onNodeWithTag("goal_weight_start_input").performTextReplacement("72")
        compose.onNodeWithTag("goal_setup_next_button").performClick()
        compose.onNodeWithTag("goal_setup_next_button").performClick()
        compose.onNodeWithTag("goal_setup_save_button").performClick()
        compose.onNodeWithTag("goal_reset_confirm_yes").performClick()
        compose.waitForIdle()

        val resetBaseline = runBlocking { requireNotNull(app.goals.goal.first()) }
        assertEquals(72_000, resetBaseline.weight?.start)
        savedCount += 1
        assertEquals(1, savedCount)
    }

    @Test
    fun measurementsAddWaistDeleteAndHandleSaveFailure() {
        val app = fakeApp(FakeScenario.PROGRESS_SAVE_FAILURE, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        compose.onNodeWithTag("home_open_goals_button").performScrollTo().performClick()
        compose.onNodeWithTag("goal_report_add_circumference_btn").performClick()
        compose.onNodeWithTag("measurements_screen").assertExists()

        // First write fails (PROGRESS_SAVE_FAILURE), second succeeds
        compose.onNodeWithTag("measure_value_input").performTextReplacement("88.5")
        compose.onNodeWithTag("measure_save_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("measure_error_banner").assertExists()
        assertTrue(runBlocking { app.goals.measurements(MeasureKind.WAIST).first().isEmpty() })

        // Retry succeeds
        compose.onNodeWithTag("measure_save_button").performClick()
        compose.waitForIdle()
        val waistList = runBlocking { app.goals.measurements(MeasureKind.WAIST).first() }
        assertEquals(1, waistList.size)
        assertEquals(885, waistList.first().value)

        // Delete with confirmation
        compose.onNodeWithTag("delete_measure_${waistList.first().id}").performScrollTo().performClick()
        compose.onNodeWithTag("measure_delete_confirm_sheet").assertExists()
        compose.onNodeWithTag("measure_delete_confirm_yes").performClick()
        compose.waitForIdle()
        assertTrue(runBlocking { app.goals.measurements(MeasureKind.WAIST).first().isEmpty() })
    }

    @Test
    fun goalReportOpensFormulaAndHandlesNumbersHiddenAndAllStates() {
        val app = fakeApp(FakeScenario.NUMBERS_HIDDEN, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        // Home hides numbers badge & quick weight button while hidden
        compose.onNodeWithTag("home_goal_percent_badge").assertDoesNotExist()
        compose.onNodeWithTag("home_open_goals_button").performScrollTo().performClick()

        // Goal report shows hidden state
        compose.onNodeWithTag("goal_numbers_hidden_card").assertExists()
        compose.onNodeWithTag("goal_overall_percent_card").assertDoesNotExist()

        // Owner explicitly turns numbers on -> 41% report appears and formula sheet opens
        compose.onNodeWithTag("goal_show_numbers_button").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("goal_overall_percent_value", useUnmergedTree = true).assertTextContains("۴۱٪")
        compose.onNodeWithTag("goal_indicator_weight").assertExists()
        compose.onNodeWithTag("goal_indicator_waist").assertExists()
        compose.onNodeWithTag("goal_indicator_strength_section").assertExists()

        compose.onNodeWithTag("goal_overall_percent_card").performClick()
        compose.onNodeWithTag("goal_formula_sheet").assertExists()
        compose.onNodeWithTag("goal_formula_close_button").performClick()
        compose.onNodeWithTag("goal_formula_sheet").assertDoesNotExist()
    }

    @Test
    fun noBodyFatOrMuscleGramClaimsExistInStrings() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val forbidden = listOf("گرم عضله", "درصد چربی", "چربی‌سوزی")
        val fields = R.string::class.java.declaredFields
        for (field in fields) {
            if (field.type == Int::class.javaPrimitiveType) {
                val id = field.getInt(null)
                val text = runCatching { context.getString(id) }.getOrNull() ?: continue
                for (bad in forbidden) {
                    assertFalse("Forbidden phrase '$bad' found in R.string.${field.name}: $text", text.contains(bad))
                }
            }
        }
    }
}
