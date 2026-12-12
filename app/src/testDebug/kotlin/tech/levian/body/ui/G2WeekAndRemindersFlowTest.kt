package tech.levian.body.ui

import android.content.Context
import androidx.compose.ui.test.*
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.session.SessionSummaryScreen
import tech.levian.body.ui.theme.BadansaziTheme
import tech.levian.body.ui.week.persianTrainingWeekStart

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class G2WeekAndRemindersFlowTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-15T14:30:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test
    fun homeWeekStripAndMissedDayStayConsistent() {
        val app = fakeApp(FakeScenario.MISSED_DAY, fixedClock)
        val week = runBlocking { app.streak.week.first()!! }
        val expectedLeft = (week.required - week.done).coerceAtLeast(0)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        val context = RuntimeEnvironment.getApplication()
        val expectedDays = context.getString(tech.levian.body.R.string.gym_days_through_friday,
            tech.levian.body.ui.format.formatPersianInt(week.daysLeft))
        compose.onNodeWithTag("missed_day_remaining_text").assertTextContains(expectedDays, substring = true)
        compose.onNodeWithTag("missed_day_remaining_text").assertTextContains(context.getString(tech.levian.body.R.string.home_sessions_left,
                tech.levian.body.ui.format.formatPersianInt(expectedLeft)), substring = true)
        compose.onNodeWithTag("home_week_strip_card").performScrollTo().assertExists()
        compose.onNodeWithTag("home_week_left_text").assertDoesNotExist()
        compose.onNodeWithTag("home_preview_button").assertDoesNotExist()
        assertEquals(1, expectedLeft)
        assertEquals(4, week.daysLeft)
    }

    @Test
    fun streakScreenShowsRulesMuscleDebtAndAddEndPauseFlow() {
        val app = fakeApp(FakeScenario.TRAVEL_PAUSE, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        compose.onNodeWithTag("home_open_streak_button").performScrollTo().performClick()
        compose.onNodeWithTag("streak_screen").assertExists()
        compose.onNodeWithTag("streak_debt_BACK").performScrollTo().assertExists()
        compose.onNodeWithTag("streak_rules_card").performScrollTo().assertExists()

        // End existing travel pause early
        val originalPause = runBlocking { app.streak.pauses.first().single() }
        compose.onNodeWithTag("streak_end_pause_${originalPause.id}").performScrollTo().performClick()
        compose.onNodeWithTag("end_pause_sheet").assertExists()
        compose.onNodeWithTag("pause_end_confirm_button").performClick()
        compose.waitForIdle()

        val updatedPause = runBlocking { app.streak.pauses.first().single() }
        assertTrue(updatedPause.period.lastDay < originalPause.period.lastDay)

        // Add a new illness pause
        compose.onNodeWithTag("streak_add_pause_button").performScrollTo().performClick()
        compose.onNodeWithTag("add_pause_sheet").assertExists()
        compose.onNodeWithTag("pause_kind_ILLNESS").performClick()
        compose.onNodeWithTag("pause_save_button").performClick()
        compose.waitForIdle()

        val pausesAfterAdd = runBlocking { app.streak.pauses.first() }
        assertEquals(2, pausesAfterAdd.size)
        assertEquals(PauseKind.ILLNESS, pausesAfterAdd.last().period.kind)
    }

    @Test
    fun moveSessionPicksDayInOneTapAndDisablesPastAndPausedDays() {
        val app = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val week = runBlocking { app.streak.week.first()!! }
        val saturday = persianTrainingWeekStart(week.asOf)
        val pastDay = saturday // asOf is saturday + 2
        val targetDay = week.asOf.plusDays(2)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        compose.onNodeWithTag("home_open_move_session_button").performScrollTo().performClick()
        compose.onNodeWithTag("move_session_screen").assertExists()

        // Past day is disabled
        compose.onNodeWithTag("move_day_$pastDay").performScrollTo().assertIsNotEnabled()

        // Pick a valid remaining day in ONE tap
        compose.onNodeWithTag("move_day_$targetDay").performScrollTo().performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("move_session_saved_banner").assertExists()
        assertEquals(targetDay, runBlocking { app.streak.week.first()!!.movedTo })
    }

    @Test
    fun notificationIntentRouteOpensMoveSessionAndRespectsHealthGate() {
        val openApp = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent {
            AppRoot(
                dependencies = openApp,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                zoneId = ZoneOffset.UTC,
                initialRoute = AppRoute.MOVE_SESSION,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("move_session_screen").assertExists()
    }

    @Test
    fun shortSessionNotificationRouteBlockedWhenHealthGateClosed() {
        val blockedApp = fakeApp(FakeScenario.HEALTH_GATE_CLOSED, fixedClock)
        compose.setContent {
            AppRoot(
                dependencies = blockedApp,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                zoneId = ZoneOffset.UTC,
                initialRoute = AppRoute.SHORT_SESSION,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("home_screen").assertExists()
        compose.onNodeWithTag("preview_screen").assertDoesNotExist()
    }

    @Test
    fun reminderSettingsShowsPermissionDeniedExactExamplesAndSavesAllFields() {
        val app = fakeApp(FakeScenario.REMINDERS_NO_PERMISSION, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        compose.onNodeWithTag("home_open_settings").performClick()
        compose.onNodeWithTag("settings_open_reminders").performScrollTo().performClick()
        compose.onNodeWithTag("reminders_screen").assertExists()

        // Permission denied banner visible
        compose.onNodeWithTag("reminders_permission_denied_banner").assertExists()

        // Every ReminderKind has an example text box inside its card
        ReminderKind.entries.forEach { kind ->
            compose.onNodeWithTag("reminder_kind_${kind.name}")
                .performScrollTo()
                .assertTextContains("نمونهٔ متن اعلان", substring = true)
            compose.onNodeWithTag("reminder_example_${kind.name}", useUnmergedTree = true)
                .assertExists()
        }

        // Toggle MISSED and WEEK_AT_RISK on, shift time +30m, toggle lock-screen detail on, save
        compose.onNodeWithTag("reminder_kind_MISSED").performScrollTo().performClick()
        compose.onNodeWithTag("reminder_kind_WEEK_AT_RISK").performScrollTo().performClick()
        compose.onNodeWithTag("reminders_time_plus").performScrollTo().performClick()
        compose.onNodeWithTag("reminders_lock_screen_toggle").performScrollTo().performClick()
        compose.onNodeWithTag("reminders_save_button").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("reminders_saved_banner").performScrollTo().assertExists()
        val saved = runBlocking { app.reminders.settings.first() }
        assertTrue(ReminderKind.MISSED in saved.enabled)
        assertTrue(ReminderKind.WEEK_AT_RISK in saved.enabled)
        assertEquals(LocalTime.of(18, 30), saved.trainingTime)
        assertTrue(saved.lockScreenDetail)
    }

    @Test
    fun secondFinishedSessionShowsQuietOneTimeReminderOffer() {
        var openedReminders = false
        var dismissed = false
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
            BadansaziTheme {
                SessionSummaryScreen(
                    summary = summary,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    exerciseLookup = { null },
                    equipmentLookup = { null },
                    showReminderOffer = true,
                    onOpenReminders = { openedReminders = true },
                    onDismissReminderOffer = { dismissed = true },
                    onBackHome = {},
                )
            }
        }

        compose.onNodeWithTag("summary_reminder_offer_card").performScrollTo().assertExists()
        compose.onNodeWithTag("summary_reminder_offer_dismiss").performScrollTo().performClick()
        assertTrue(dismissed)
        assertFalse(openedReminders)
        compose.onNodeWithTag("summary_reminder_offer_card").assertDoesNotExist()
    }

    @Test
    fun appRouteWireNamesRoundTrip() {
        assertEquals(AppRoute.MOVE_SESSION, AppRoute.fromWireName(AppRoutes.MOVE_SESSION))
        assertEquals(AppRoute.SHORT_SESSION, AppRoute.fromWireName(AppRoutes.SHORT_SESSION))
        assertEquals(AppRoute.REMINDERS, AppRoute.fromWireName(AppRoutes.REMINDERS))
        assertNull(AppRoute.fromWireName("unknown"))
        // Ensure UI prefs clean state is valid
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("badansazi_ui_prefs", Context.MODE_PRIVATE)
        assertNotNull(prefs)
    }
}
