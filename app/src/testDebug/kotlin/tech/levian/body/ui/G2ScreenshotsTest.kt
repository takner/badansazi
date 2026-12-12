package tech.levian.body.ui

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.session.SessionSummaryScreen
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class G2ScreenshotsTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-15T14:30:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test
    fun homeWeekLight360() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        compose.setContent {
            AppRoot(dependencies = app, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g2-home-week-light-360x800.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi", fontScale = 1.3f)
    fun homeWeekDark130() {
        val app = fakeApp(FakeScenario.WEEK_AT_RISK, fixedClock)
        compose.setContent {
            AppRoot(dependencies = app, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g2-home-week-dark-130-360x800.png")
    }

    @Test
    fun homeMissedConsistentLight360() {
        val app = fakeApp(FakeScenario.MISSED_DAY, fixedClock)
        compose.setContent {
            AppRoot(dependencies = app, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g2-home-missed-consistent-light-360x800.png")
    }

    @Test
    fun streakTravelLight360() {
        val app = fakeApp(FakeScenario.TRAVEL_PAUSE, fixedClock)
        compose.setContent {
            AppRoot(
                dependencies = app,
                darkTheme = false,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                zoneId = ZoneOffset.UTC,
                initialRoute = AppRoute.STREAK,
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g2-streak-travel-light-360x800.png")
    }

    @Test
    fun moveSessionDark360() {
        val app = fakeApp(FakeScenario.SESSION_MOVED, fixedClock)
        compose.setContent {
            AppRoot(
                dependencies = app,
                darkTheme = true,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                zoneId = ZoneOffset.UTC,
                initialRoute = AppRoute.MOVE_SESSION,
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g2-move-session-dark-360x800.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi", fontScale = 1.3f)
    fun remindersNoPermissionLight130() {
        val app = fakeApp(FakeScenario.REMINDERS_NO_PERMISSION, fixedClock)
        compose.setContent {
            AppRoot(
                dependencies = app,
                darkTheme = false,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                zoneId = ZoneOffset.UTC,
                initialRoute = AppRoute.REMINDERS,
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g2-reminders-noperm-light-130-360x800.png")
    }

    @Test
    fun secondSessionReminderOfferDark360() {
        val summary = SessionSummary(
            id = 2L,
            type = SessionType.LOWER_A,
            variant = SessionVariant.FULL,
            status = SessionStatus.COMPLETED,
            startedAt = fixedInstant.minusSeconds(3000),
            endedAt = fixedInstant,
            plannedWorkSets = 19,
            records = emptyList(),
            painEvents = emptyList(),
        )
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                SessionSummaryScreen(
                    summary = summary,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    exerciseLookup = { null },
                    equipmentLookup = { null },
                    showReminderOffer = true,
                    onOpenReminders = {},
                    onDismissReminderOffer = {},
                    onBackHome = {},
                )
            }
        }
        compose.onNodeWithTag("summary_reminder_offer_card").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/g2-summary-reminder-offer-dark-360x800.png")
    }
}
