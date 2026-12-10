package tech.levian.body.ui

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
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

/**
 * Roborazzi visual verification suite for B3 screens (Onboarding, Health, Closed Gates,
 * Movement Limits, Equipment Editor, and Finished Home with Missed Day) in Light, Dark, and 130% font.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class OnboardingAndGateScreenshotsTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-10T18:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    // --- Onboarding Disclaimer ---
    @Test fun onboardingDisclaimerLight360() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-onb-disclaimer-light-360x800.png")
    }

    @Test fun onboardingDisclaimerDark360() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-onb-disclaimer-dark-360x800.png")
    }

    // --- Onboarding Profile ---
    @Test fun onboardingProfileLight360() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        runBlocking { container.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant)) }
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-onb-profile-light-360x800.png")
    }

    // --- Onboarding Health Questionnaire (unanswered, no preselection) ---
    @Test fun onboardingHealthLight360() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        runBlocking {
            container.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant))
            container.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 32, Experience.INTERMEDIATE, 60))
        }
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-onb-health-light-360x800.png")
    }

    @Test fun onboardingHealthDark360() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        runBlocking {
            container.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant))
            container.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 32, Experience.INTERMEDIATE, 60))
        }
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-onb-health-dark-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun onboardingHealthLight130() {
        val container = fakeApp(FakeScenario.FIRST_RUN, fixedClock)
        runBlocking {
            container.onboarding.save(OnboardingAnswer.Disclaimer(fixedInstant))
            container.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 32, Experience.INTERMEDIATE, 60))
        }
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-onb-health-light-130-360x800.png")
    }

    // --- Closed Gate: Blocked (RedFlag) ---
    @Test fun gateBlockedLight360() {
        val container = fakeApp(FakeScenario.HEALTH_GATE_CLOSED, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-gate-blocked-light-360x800.png")
    }

    @Test fun gateBlockedDark360() {
        val container = fakeApp(FakeScenario.HEALTH_GATE_CLOSED, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-gate-blocked-dark-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun gateBlockedLight130() {
        val container = fakeApp(FakeScenario.HEALTH_GATE_CLOSED, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-gate-blocked-light-130-360x800.png")
    }

    // --- Closed Gate: Specialist Limits & Current Pain ---
    @Test fun gateSpecialistLimitsLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        runBlocking {
            container.health.update(
                HealthAnswers(
                    conditions = HealthTag.entries.associateWith {
                        if (it == HealthTag.SHOULDER || it == HealthTag.KNEE) HealthAnswer.YES else HealthAnswer.NO
                    },
                    redFlags = RedFlag.entries.associateWith { HealthAnswer.NO },
                    relatedSurgery = HealthAnswer.NO,
                    currentPain = HealthAnswer.NO,
                ),
            )
        }
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-gate-specialist-light-360x800.png")
    }

    @Test fun gateCurrentPainLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        runBlocking {
            container.health.update(
                HealthAnswers(
                    conditions = HealthTag.entries.associateWith { HealthAnswer.NO },
                    redFlags = RedFlag.entries.associateWith { HealthAnswer.NO },
                    relatedSurgery = HealthAnswer.NO,
                    currentPain = HealthAnswer.UNKNOWN,
                ),
            )
        }
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-gate-current-pain-light-360x800.png")
    }

    // --- Health & Movement Limits Screen ---
    @Test fun healthLimitsLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_open_health").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-health-limits-light-360x800.png")
    }

    @Test fun healthLimitsDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_open_health").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-health-limits-dark-360x800.png")
    }

    // --- Equipment Editor ---
    @Test fun equipmentEditorLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_open_equipment").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-equipment-light-360x800.png")
    }

    @Test fun equipmentEditorDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_open_equipment").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-equipment-dark-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun equipmentEditorLight130() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onNodeWithTag("home_open_equipment").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-equipment-light-130-360x800.png")
    }

    // --- Finished Home with Missed Day ---
    @Test fun homeMissedDayLight360() {
        val container = fakeApp(FakeScenario.MISSED_DAY, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-home-missed-day-light-360x800.png")
    }

    @Test fun homeMissedDayDark360() {
        val container = fakeApp(FakeScenario.MISSED_DAY, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-home-missed-day-dark-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun homeMissedDayLight130() {
        val container = fakeApp(FakeScenario.MISSED_DAY, fixedClock)
        compose.setContent { AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b3-home-missed-day-light-130-360x800.png")
    }
}
