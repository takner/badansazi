package tech.levian.body.di

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.contract.AppContainer
import tech.levian.body.data.openGym
import tech.levian.body.model.*
import tech.levian.body.platform.startTestWorkout
import tech.levian.body.testing.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScreenContractTest {
    /** Run the same screen-field assertions on both containers. Add a seeded case when a
     * new screen switches to persisted data. Never use fake repositories to build the real case. */
    private suspend fun checkScreen(fake: AppContainer, real: AppContainer,
        fields: suspend (AppContainer) -> Unit) {
        fields(fake)
        fields(real)
    }

    @Test fun schemaFiveHasNoSampleFoodOrWeekAndAcknowledgesNoWrites() = runBlocking {
        val app = openGym(RuntimeEnvironment.getApplication())
        val today = LocalDate.of(2026, 12, 15)
        assertNull(app.food.profile.first())
        assertNull(app.food.today.first())
        assertTrue(app.food.catalog.first().isEmpty())
        assertTrue(app.food.log(today).first().isEmpty())
        assertNull(app.streak.week.first())
        assertTrue(app.streak.pauses.first().isEmpty())
        assertNull(app.reminders.permission.first())
        assertTrue(app.reminders.settings.first().enabled.isEmpty())
        assertEquals(SaveResult.UNAVAILABLE, app.food.addLog(today, 0, null, "نمونه"))
        assertEquals(SaveResult.UNAVAILABLE, app.streak.addPause(PauseDraft(PauseKind.TRAVEL, today, today)))
        assertEquals(SaveResult.UNAVAILABLE, app.reminders.moveSession(today))
    }

    @Test fun missedDayCardFieldsComeFromBothRepositories() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val tuesday = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC)
        val eightDaysAgo = Clock.offset(tuesday, java.time.Duration.ofDays(-8))
        context.deleteDatabase("gym.db")
        val setup = openGym(context, eightDaysAgo)
        startTestWorkout(setup)
        assertNotNull(setup.session.finish())

        checkScreen(fakeApp(FakeScenario.MISSED_DAY, tuesday), openGym(context, tuesday)) { app ->
            val preview = requireNotNull(app.plan.next.first())
            assertTrue("card needs available slots", preview.slots.isNotEmpty())
            assertEquals("missedTrainingDate", LocalDate.of(2026, 12, 14), preview.missedTrainingDate)
            val week = requireNotNull(preview.missedWeek) { "missedWeek" }
            assertEquals("daysSinceSession", 8L, week.daysSinceSession)
            assertEquals("daysUntilFriday", 3, week.daysUntilFriday)
            assertEquals("sessionsLeft", 1, week.sessionsLeft)
            assertTrue("remainingSets", week.remainingSets.isNotEmpty() && week.remainingSets.values.all { it > 0 })
        }
    }
}
