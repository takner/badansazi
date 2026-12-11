package tech.levian.body.testing

import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class FoodAndWeekFixturesTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)
    private fun app(scenario: FakeScenario) = fakeApp(scenario, clock)

    @Test fun shapeChoicesAndPortionsReflectOwnerInputs() = runBlocking {
        assertNull(app(FakeScenario.NO_FOOD_PROFILE).food.today.first())
        for ((case, shape) in mapOf(FakeScenario.FOOD_INSIDE_WINDOW to DayShape.INSIDE_WINDOW,
            FakeScenario.FOOD_FASTED to DayShape.FASTED, FakeScenario.FOOD_AFTER_WINDOW to DayShape.AFTER_WINDOW,
            FakeScenario.FOOD_REST_DAY to DayShape.REST_DAY)) {
            val food = app(case).food
            val day = food.today.first()!!
            assertEquals(shape, day.shape)
            assertTrue(day.meals.all { it.alternatives.isNotEmpty() && it.targetShareGrams == null })
            day.meals.flatMap { listOfNotNull(it.dish) + it.alternatives }.forEach {
                assertNull(it.protein)
                assertTrue(it.nameFa.contains("نمونه"))
            }
            day.choices.filterIsInstance<DayChoice.MoveWindow>().singleOrNull()?.let { choice ->
                val original = food.profile.first()
                assertEquals(SaveResult.SAVED, food.choose(choice, day.date))
                assertEquals(choice.start, food.today.first()!!.windowStart)
                assertEquals(original, food.profile.first())
            }
        }
        assertEquals(3, app(FakeScenario.THIRD_MEAL).food.today.first()!!.meals.size)
        val shares = app(FakeScenario.PROTEIN_TARGET_WITH_SHAKE).food.today.first()!!.meals
        assertEquals(listOf(70, 70), shares.map { it.targetShareGrams })
        assertEquals(listOf(null, 46), shares.map { it.remainingAfterShakeGrams })
    }

    @Test fun filtersCoverAlternativesAndReferralKeepsTheLogOpen() = runBlocking {
        val food = app(FakeScenario.DAIRY_ALLERGY).food
        val day = food.today.first()!!
        for ((i, meal) in day.meals.withIndex()) {
            assertTrue((listOf(meal.dish!!) + meal.alternatives).flatMap { it.portions }
                .all { Allergen.DAIRY !in it.food.allergens!! })
            val other = meal.alternatives.first().id
            assertEquals(SaveResult.SAVED, food.replace(i, other, day.date))
            assertEquals(other, food.today.first()!!.meals[i].dish!!.id)
        }
        assertTrue(app(FakeScenario.FOOD_ALL_FILTERED).food.today.first()!!.meals.all {
            it.reason == FoodReason.NO_MATCH && it.dish == null && it.alternatives.isEmpty()
        })
        val referral = app(FakeScenario.FOOD_REFERRAL).food
        referral.save(app(FakeScenario.PROTEIN_TARGET_WITH_SHAKE).food.profile.first()!!)
        val ideas = referral.today.first()!!
        assertTrue(ideas.referral && ideas.shape == null && ideas.choices.isEmpty() && ideas.windowStart == null)
        assertTrue(ideas.meals.all { it.at == null && it.targetShareGrams == null && !it.shakeIncluded })
        assertEquals(SaveResult.SAVED, referral.addLog(day.date, 0, null, "یادداشت"))
        val entry = referral.log(day.date).first().single()
        assertEquals(SaveResult.SAVED, referral.deleteLog(entry.id))
        assertTrue(referral.log(day.date).first().isEmpty())
    }

    @Test fun weekSnapshotsCoverMAndNAndMovingDoesNotChangeAttendance() = runBlocking {
        val shield = app(FakeScenario.SHIELD_USED).streak.week.first()!!
        assertEquals(listOf(3, 4, 6, 0), listOf(shield.done, shield.required, shield.streakWeeks, shield.shields))
        assertTrue(WeekReason.SHIELD_USED in shield.reasons)
        val pause = app(FakeScenario.TRAVEL_PAUSE).streak
        val n = pause.week.first()!!
        assertEquals(2, n.required)
        assertEquals(n.required, n.done)
        assertEquals(pause.pauses.first().single().period.lastDay, n.pausedUntil)
        val risk = app(FakeScenario.WEEK_AT_RISK).streak.week.first()!!
        assertTrue(WeekReason.AT_RISK in risk.reasons && risk.required - risk.done == risk.daysLeft)
        val moved = app(FakeScenario.SESSION_MOVED)
        val before = moved.streak.week.first()!!
        val next = before.movedTo!!.plusDays(1)
        repeat(2) { assertEquals(SaveResult.SAVED, moved.reminders.moveSession(next)) }
        assertEquals(before.copy(movedTo = next), moved.streak.week.first())
        assertEquals(false, app(FakeScenario.REMINDERS_NO_PERMISSION).reminders.permission.first())
    }
}
