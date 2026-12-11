package tech.levian.body.ui

import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.goals.GoalReportScreen
import tech.levian.body.ui.goals.GoalSetupScreen
import tech.levian.body.ui.goals.MeasurementsScreen
import tech.levian.body.ui.session.SessionSummaryScreen
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class E1ScreenshotsTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2025-06-10T10:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test
    fun homeWithGoalLight() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        compose.setContent {
            AppRoot(dependencies = app, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-home-goal-light-360x800.png")
    }

    @Test
    fun quickWeightSheetLight() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        compose.setContent {
            AppRoot(dependencies = app, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_quick_weight_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-quick-weight-light-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun quickWeightSheetDarkLarge() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        compose.setContent {
            AppRoot(dependencies = app, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_quick_weight_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-quick-weight-dark-130-360x800.png")
    }

    @Test
    fun goalReportLightAndDark() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        val report = runBlocking { app.goals.report.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                GoalReportScreen(
                    goal = goal,
                    report = report,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    zoneId = ZoneOffset.UTC,
                    exerciseLookup = app.catalog::exercise,
                    equipmentLookup = { null },
                    onSetNumbersVisible = { SaveResult.SAVED },
                    onOpenGoalSetup = {},
                    onOpenMeasurements = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-goal-report-light-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun goalReportDarkLarge() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        val report = runBlocking { app.goals.report.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                GoalReportScreen(
                    goal = goal,
                    report = report,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    zoneId = ZoneOffset.UTC,
                    exerciseLookup = app.catalog::exercise,
                    equipmentLookup = { null },
                    onSetNumbersVisible = { SaveResult.SAVED },
                    onOpenGoalSetup = {},
                    onOpenMeasurements = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-goal-report-dark-130-360x800.png")
    }

    @Test
    fun goalFormulaSheetLight() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        val report = runBlocking { app.goals.report.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                GoalReportScreen(
                    goal = goal,
                    report = report,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    zoneId = ZoneOffset.UTC,
                    exerciseLookup = app.catalog::exercise,
                    equipmentLookup = { null },
                    onSetNumbersVisible = { SaveResult.SAVED },
                    onOpenGoalSetup = {},
                    onOpenMeasurements = {},
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag("goal_overall_percent_card").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-goal-formula-light-360x800.png")
    }

    @Test
    fun goalNumbersHiddenDark() {
        val app = fakeApp(FakeScenario.NUMBERS_HIDDEN, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        val report = runBlocking { app.goals.report.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                GoalReportScreen(
                    goal = goal,
                    report = report,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    zoneId = ZoneOffset.UTC,
                    exerciseLookup = app.catalog::exercise,
                    equipmentLookup = { null },
                    onSetNumbersVisible = { SaveResult.SAVED },
                    onOpenGoalSetup = {},
                    onOpenMeasurements = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-goal-hidden-dark-360x800.png")
    }

    @Test
    fun goalSetupLight() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                GoalSetupScreen(
                    availableKeyLifts = emptyList(),
                    existingGoal = goal,
                    latestWeightGrams = 82_400,
                    latestWaistMm = 890,
                    latestArmMm = 330,
                    exerciseLookup = app.catalog::exercise,
                    onSaveGoal = { _, _ -> SaveResult.SAVED },
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-goal-setup-light-360x800.png")
    }

    @Test
    fun measurementsLight() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val weights = runBlocking { app.goals.measurements(MeasureKind.WEIGHT).first() }
        val waists = runBlocking { app.goals.measurements(MeasureKind.WAIST).first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                MeasurementsScreen(
                    initialKind = MeasureKind.WEIGHT,
                    weights = weights,
                    waists = waists,
                    arms = emptyList(),
                    zoneId = ZoneOffset.UTC,
                    nowProvider = { fixedInstant },
                    onAddMeasurement = { _, _, _ -> SaveResult.SAVED },
                    onDeleteMeasurement = { SaveResult.SAVED },
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-measurements-light-360x800.png")
    }

    @Test
    fun summaryWithGoalLight() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        val report = runBlocking { app.goals.report.first() }
        val summary = runBlocking { app.history.sessions.first().first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                SessionSummaryScreen(
                    summary = summary,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    exerciseLookup = app.catalog::exercise,
                    equipmentLookup = { null },
                    goal = goal,
                    goalReport = report,
                    showGoalReport = true,
                    zoneId = ZoneOffset.UTC,
                    onBackHome = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e1-summary-goal-light-360x800.png")
    }
}
