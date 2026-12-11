package tech.levian.body.ui

import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.SaveResult
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.food.FoodSetupScreen
import tech.levian.body.ui.food.FoodTodayScreen
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class G1ScreenshotsTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-15T12:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test
    fun foodSetupLight() {
        val app = fakeApp(FakeScenario.NO_FOOD_PROFILE, fixedClock)
        val catalog = runBlocking { app.food.catalog.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                FoodSetupScreen(
                    existingProfile = null,
                    catalog = catalog,
                    scheduleTrainingTime = LocalTime.of(18, 0),
                    onSaveProfile = { SaveResult.SAVED },
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g1-food-setup-light-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun foodTodayTargetShakeDarkLarge() {
        val app = fakeApp(FakeScenario.PROTEIN_TARGET_WITH_SHAKE, fixedClock)
        val profile = runBlocking { app.food.profile.first() }
        val day = runBlocking { app.food.today.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                FoodTodayScreen(
                    todayDate = day!!.date,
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
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g1-food-today-target-dark-130-360x800.png")
    }

    @Test
    fun foodTodayFastedLight() {
        val app = fakeApp(FakeScenario.FOOD_FASTED, fixedClock)
        val profile = runBlocking { app.food.profile.first() }
        val day = runBlocking { app.food.today.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                FoodTodayScreen(
                    todayDate = day!!.date,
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
        compose.onNodeWithTag("food_timing_choices_card").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g1-food-fasted-light-360x800.png")
    }

    @Test
    fun foodTodayAfterWindowDark() {
        val app = fakeApp(FakeScenario.FOOD_AFTER_WINDOW, fixedClock)
        val profile = runBlocking { app.food.profile.first() }
        val day = runBlocking { app.food.today.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                FoodTodayScreen(
                    todayDate = day!!.date,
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
        compose.onNodeWithTag("food_timing_choices_card").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g1-food-after-window-dark-360x800.png")
    }

    @Test
    fun foodReferralLight() {
        val app = fakeApp(FakeScenario.FOOD_REFERRAL, fixedClock)
        val profile = runBlocking { app.food.profile.first() }
        val day = runBlocking { app.food.today.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                FoodTodayScreen(
                    todayDate = day!!.date,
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
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g1-food-referral-light-360x800.png")
    }

    @Test
    fun foodAllFilteredDark() {
        val app = fakeApp(FakeScenario.FOOD_ALL_FILTERED, fixedClock)
        val profile = runBlocking { app.food.profile.first() }
        val day = runBlocking { app.food.today.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                FoodTodayScreen(
                    todayDate = day!!.date,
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
        compose.onNodeWithTag("food_no_match_card_0").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g1-food-all-filtered-dark-360x800.png")
    }
}
