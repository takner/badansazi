package tech.levian.body.ui

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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
import tech.levian.body.ui.food.FoodTodayScreen
import tech.levian.body.ui.format.normalizePersianNumericInput
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class G1FoodFlowTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-15T12:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test
    fun numericNormalizationRendersPersianDigits() {
        assertEquals("۱۴۰", normalizePersianNumericInput("140"))
        assertEquals("۲۴", normalizePersianNumericInput("24abc"))
        assertEquals("۸۲٫۵", normalizePersianNumericInput("82.5", allowDecimal = true))
    }

    @Test
    fun foodSetupPrefillsScheduleTimeUsesPersianDigitsAndSavesProfile() {
        val app = fakeApp(FakeScenario.NO_FOOD_PROFILE, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        // Open Food Setup from Home
        compose.onNodeWithTag("home_open_food_button").performScrollTo().performClick()
        compose.onNodeWithTag("food_setup_screen").assertExists()

        // Step 1: training time prefilled from schedule (18:00 -> ۱۸:۰۰)
        compose.onNodeWithTag("food_training_time_value").performScrollTo().assertTextContains("۱۸:۰۰", substring = true)
        compose.onNodeWithTag("food_setup_next_button").performClick()

        // Step 2: select DAIRY allergy
        compose.onNodeWithTag("food_allergen_DAIRY").performScrollTo().performClick()
        compose.onNodeWithTag("food_setup_next_button").performClick()

        // Step 3: enable shake (24g) & protein target (140g) — Persian digits & origin note
        compose.onNodeWithTag("food_target_origin_note").performScrollTo().assertExists()
        compose.onNodeWithTag("food_shake_toggle").performScrollTo().performClick()
        compose.onNodeWithTag("food_shake_grams_input").performScrollTo().performTextInput("24")
        compose.onNodeWithTag("food_shake_grams_input").assertTextContains("۲۴", substring = true)

        compose.onNodeWithTag("food_target_toggle").performScrollTo().performClick()
        compose.onNodeWithTag("food_target_grams_input").performScrollTo().performTextInput("140")
        compose.onNodeWithTag("food_target_grams_input").assertTextContains("۱۴۰", substring = true)

        compose.onNodeWithTag("food_setup_save_button").performClick()
        compose.waitForIdle()

        val saved = runBlocking { requireNotNull(app.food.profile.first()) }
        assertEquals(setOf(Allergen.DAIRY), saved.allergens)
        assertTrue(saved.hasShake)
        assertEquals(24, saved.shakeProteinGrams)
        assertEquals(140, saved.dailyProteinTargetGrams)
        compose.onNodeWithTag("food_today_screen").assertExists()
    }

    @Test
    fun todayFoodSwapsDishLogsInTwoTapsDeletesAndShowsUnreviewedBanner() {
        val app = fakeApp(FakeScenario.DAIRY_ALLERGY, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        // One tap from Home to Today's Food
        compose.onNodeWithTag("home_open_food_button").performScrollTo().performClick()
        compose.onNodeWithTag("food_today_screen").assertExists()
        compose.onNodeWithTag("food_unreviewed_banner").assertExists()
        compose.onNodeWithTag("food_timeline_card").assertExists()

        // One-tap swap on meal 0
        val dayBefore = runBlocking { requireNotNull(app.food.today.first()) }
        val altId = dayBefore.meals[0].alternatives.first().id
        compose.onNodeWithTag("food_swap_0_$altId").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(altId, runBlocking { app.food.today.first()!!.meals[0].dish!!.id })

        // Two-tap meal log (tap 1: open sheet on meal 0, tap 2: save)
        compose.onNodeWithTag("food_meal_log_btn_0").performScrollTo().performClick()
        compose.onNodeWithTag("food_log_sheet").assertExists()
        compose.onNodeWithTag("food_log_sheet_save_button").performClick()
        compose.waitForIdle()

        val logs = runBlocking { app.food.log(dayBefore.date).first() }
        assertEquals(1, logs.size)
        assertEquals(altId, logs.first().dishId)

        // Delete log entry
        compose.onNodeWithTag("food_log_delete_${logs.first().id}").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(runBlocking { app.food.log(dayBefore.date).first().isEmpty() })
    }

    @Test
    fun proteinEstimateAlwaysDisplaysEstimatedAndOpensSourceInOneTap() {
        val chicken = FoodItem("chicken", "سینهٔ مرغ", "meat", emptySet(), Estimate(31.0, "USDA FoodData Central"))
        val dish = Dish(
            id = "chicken_plate",
            nameFa = "مرغ گریل با برنج",
            portions = listOf(Portion(chicken, "۱۵۰ گرم", 150)),
            protein = Estimate(46.5, "USDA FoodData Central"),
        )
        val meal = MealPlan(
            at = LocalTime.of(15, 0),
            moment = MealMoment.BEFORE_TRAINING,
            dish = dish,
            alternatives = emptyList(),
            reason = FoodReason.BEFORE_TRAINING,
            targetShareGrams = 70,
            shakeIncluded = false,
            remainingAfterShakeGrams = null,
        )
        val day = FoodDay(
            date = LocalDate.of(2026, 12, 15),
            shape = DayShape.INSIDE_WINDOW,
            meals = listOf(meal),
            choices = emptyList(),
            referral = false,
            reviewed = false,
            notices = listOf(FoodReason.UNREVIEWED),
            minutesUntilNextMealAfterTraining = null,
            trainingTime = LocalTime.of(18, 0),
            windowStart = LocalTime.of(12, 0),
            windowEnd = LocalTime.of(21, 0),
        )
        val profile = FoodProfile(
            LocalTime.of(12, 0), LocalTime.of(21, 0), listOf(LocalTime.of(15, 0), LocalTime.of(20, 0)),
            LocalTime.of(18, 0), emptySet(), emptySet(), null, false, null, null, 140,
        )

        compose.setContent {
            BadansaziTheme {
                FoodTodayScreen(
                    todayDate = day.date,
                    profile = profile,
                    day = day,
                    todayLogs = emptyList(),
                    onChooseDayOption = { _, _ -> SaveResult.SAVED },
                    onReplaceMeal = { _, _, _ -> SaveResult.SAVED },
                    onAddLog = { _, _, _, _ -> SaveResult.SAVED },
                    onDeleteLog = { SaveResult.SAVED },
                    onOpenSetup = {},
                    onBack = {},
                )
            }
        }
        compose.onNodeWithText("۴۶٫۵ گرم (تخمینی)", substring = true).assertExists()
        compose.onNodeWithTag("food_meal_target_share_0").assertExists()
        compose.onNodeWithTag("food_meal_source_btn_0").performScrollTo().performClick()
        compose.onNodeWithTag("food_source_sheet").assertExists()
        compose.onNodeWithText("منبع غذا: USDA FoodData Central", substring = true).assertExists()
        compose.onNodeWithTag("food_source_close_button").performClick()
        compose.onNodeWithTag("food_source_sheet").assertDoesNotExist()
    }

    @Test
    fun fastedAndAfterWindowChoicesApplyCalmly() {
        val app = fakeApp(FakeScenario.FOOD_FASTED, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        compose.onNodeWithTag("home_open_food_button").performScrollTo().performClick()
        compose.onNodeWithTag("food_timing_choices_card").performScrollTo().assertExists()
        compose.onNodeWithTag("food_gap_text").assertExists()

        // Tap first choice (MoveWindow)
        compose.onNodeWithTag("food_day_choice_0").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(LocalTime.of(9, 0), runBlocking { app.food.today.first()!!.windowStart })
    }

    @Test
    fun referralStateHidesNumbersAndTimingWhileKeepingPlainIdeasAndLog() {
        val app = fakeApp(FakeScenario.FOOD_REFERRAL, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        compose.onNodeWithTag("home_open_food_button").performScrollTo().performClick()
        compose.onNodeWithTag("food_referral_card").assertExists()
        compose.onNodeWithTag("food_timeline_card").assertDoesNotExist()
        compose.onNodeWithTag("food_timing_choices_card").assertDoesNotExist()
        compose.onNodeWithTag("food_meal_dish_name_0").performScrollTo().assertExists()

        compose.onAllNodes(SemanticsMatcher("contains displayed digits") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty()
                .any { label -> label.text.any(Char::isDigit) }
        }, useUnmergedTree = true).assertCountEquals(0)

        // Log a short note in referral mode
        compose.onNodeWithTag("food_log_add_custom_button").performScrollTo().performClick()
        compose.onNodeWithTag("food_log_sheet_note_input").performTextInput("عدس‌پلو ساده")
        compose.onNodeWithTag("food_log_sheet_save_button").performClick()
        compose.waitForIdle()

        val logs = runBlocking { app.food.log(LocalDate.of(2026, 12, 15)).first() }
        assertEquals(1, logs.size)
        assertEquals("عدس‌پلو ساده", logs.first().noteFa)

        compose.onNodeWithTag("food_today_edit_setup").performClick()
        compose.onNodeWithTag("food_training_time_value").assertDoesNotExist()
        compose.onNodeWithTag("food_target_toggle").assertDoesNotExist()
        compose.onNodeWithTag("food_setup_next_button").assertDoesNotExist()
        compose.onNodeWithTag("food_allergen_DAIRY").performScrollTo().performClick()
        compose.onNodeWithTag("food_setup_save_button").performClick()
        compose.onNodeWithTag("food_referral_card").assertExists()
    }

    @Test
    fun allFilteredShowsHonestReasonAndLinkToChangeFilters() {
        val app = fakeApp(FakeScenario.FOOD_ALL_FILTERED, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        compose.onNodeWithTag("home_open_food_button").performScrollTo().performClick()
        compose.onNodeWithTag("food_no_match_card_0").performScrollTo().assertExists()
        compose.onNodeWithTag("food_no_match_edit_filters_0").performScrollTo().performClick()
        compose.onNodeWithTag("food_setup_screen").assertExists()
    }
}
