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
    @Test fun releaseIdentity() {
        assertEquals(5, tech.levian.body.BuildConfig.VERSION_CODE)
        assertEquals("0.5", tech.levian.body.BuildConfig.VERSION_NAME)
    }

    /** Run the same screen-field assertions on both containers. Add a seeded case when a
     * new screen switches to persisted data. Never use fake repositories to build the real case. */
    private suspend fun checkScreen(fake: AppContainer, real: AppContainer,
        fields: suspend (AppContainer) -> Unit) {
        fields(fake)
        fields(real)
    }

    @Test fun allFoodWeekAndReminderFieldsHaveStoredOrExplicitlyAbsentValues() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("gym.db")
        val monday = LocalDate.parse("2026-12-14")
        val clock = Clock.fixed(monday.atTime(18,0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
        val earlier = openGym(context, Clock.offset(clock, java.time.Duration.ofDays(-8)))
        startTestWorkout(earlier)
        earlier.session.finish()
        val real = openGym(context, clock)
        val fake = fakeApp(FakeScenario.PROTEIN_TARGET_WITH_SHAKE, clock)
        val profile = requireNotNull(fake.food.profile.first())
        assertEquals(SaveResult.SAVED, real.food.save(profile))
        assertTrue(real.food.catalog.first().size in 40..60)
        assertEquals(ReminderSettings(), real.reminders.settings.first())
        val settings = ReminderSettings(setOf(ReminderKind.TRAINING_DAY, ReminderKind.BACKUP),
            java.time.LocalTime.of(16,30), java.time.LocalTime.of(21,45), java.time.LocalTime.of(7,30), true)
        checkScreen(fake, real) { app ->
            assertEquals(SaveResult.SAVED, app.reminders.save(settings))
            assertEquals(settings, app.reminders.settings.first())
            assertNotNull(app.reminders.permission.first())
            val day = requireNotNull(app.food.today.first())
            assertEquals(monday, day.date)
            assertEquals(DayShape.INSIDE_WINDOW, day.shape)
            assertEquals(profile.trainingTime, day.trainingTime)
            assertEquals(profile.windowStart, day.windowStart)
            assertEquals(profile.windowEnd, day.windowEnd)
            assertNull(day.minutesUntilNextMealAfterTraining)
            assertTrue(day.choices.isEmpty())
            assertFalse(day.reviewed)
            assertFalse(day.referral)
            assertEquals(listOf(FoodReason.UNREVIEWED), day.notices)
            assertEquals(profile.meals, day.meals.map { it.at })
            assertEquals(listOf(MealMoment.BEFORE_TRAINING, MealMoment.AFTER_TRAINING), day.meals.map { it.moment })
            assertEquals(listOf(FoodReason.BEFORE_TRAINING, FoodReason.AFTER_TRAINING), day.meals.map { it.reason })
            assertEquals(listOf(false,true), day.meals.map { it.shakeIncluded })
            assertEquals(listOf(null,46), day.meals.map { it.remainingAfterShakeGrams })
            assertEquals(listOf(70,70), day.meals.map { it.targetShareGrams })
            for (meal in day.meals) {
                assertTrue(meal.alternatives.isNotEmpty())
                for (dish in meal.alternatives + requireNotNull(meal.dish)) {
                    assertTrue(dish.id.isNotBlank() && dish.nameFa.isNotBlank() && dish.portions.isNotEmpty())
                    if (dish.protein != null) assertEquals(dish.portions.sumOf { it.food.proteinPer100g!!.grams * it.grams!! / 100 },
                        dish.protein!!.grams, 0.0001)
                }
            }
            val earlyTime = java.time.LocalTime.of(7,0)
            assertEquals(SaveResult.SAVED, app.food.setDayTimes(monday, listOf(profile.windowStart, profile.meals.last()), earlyTime))
            val early = requireNotNull(app.food.today.first())
            assertEquals(DayShape.FASTED, early.shape)
            assertTrue(early.minutesUntilNextMealAfterTraining!! > 120)
            assertTrue(early.choices.any { it is DayChoice.MoveWindow })
            assertEquals(profile,app.food.profile.first())
            val week = requireNotNull(app.streak.week.first())
            assertEquals(monday, week.asOf)
            assertEquals(5, week.daysLeft)
            assertEquals(if (app === real) 0 else 2, week.done)
            assertEquals(if (app === real) 1 else 4, week.required)
            assertEquals(if (app === real) 1 else 5, week.streakWeeks)
            assertEquals(if (app === real) 0 else 1, week.shields)
            assertEquals(if (app === real) SessionType.UPPER_A else SessionType.LOWER_B, week.pendingSession)
            assertTrue(week.debt.isNotEmpty() && week.debt.values.all { it > 0 })
            assertNull(week.pausedUntil)
            assertNull(week.movedTo)
            assertTrue(WeekReason.ON_TRACK in week.reasons)
            val move = monday.plusDays(1)
            assertEquals(SaveResult.SAVED, app.reminders.moveSession(move))
            assertEquals(move, app.streak.week.first()!!.movedTo)
            assertEquals(SaveResult.SAVED, app.streak.addPause(PauseDraft(PauseKind.INJURY,monday,move)))
            assertEquals(move, app.streak.week.first()!!.pausedUntil)
        }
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
            val status = requireNotNull(app.streak.week.first())
            assertTrue(WeekReason.MISSED in status.reasons)
            assertEquals(week.remainingSets,status.debt)
            assertEquals(week.sessionsLeft,status.required - status.done)
            assertEquals(week.daysUntilFriday,status.daysLeft)
            assertEquals("daysSinceSession", 8L, week.daysSinceSession)
            assertEquals("daysUntilFriday", 4, week.daysUntilFriday)
            assertEquals("sessionsLeft", 1, week.sessionsLeft)
            assertTrue("remainingSets", week.remainingSets.isNotEmpty() && week.remainingSets.values.all { it > 0 })
        }
    }
}
