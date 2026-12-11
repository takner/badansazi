package tech.levian.body.engine

import java.time.*
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class FoodDayTest {
    private val date = LocalDate.parse("2026-12-14")
    private fun h(i: Int) = LocalTime.of(i,0)
    private val profile = FoodProfile(h(12), h(21), listOf(h(12), h(20)), h(18), emptySet(), emptySet(),
        null, true, 24, 1, 140)
    private val estimate = Estimate(1.0, "synthetic")
    private val item = FoodItem("one", "نمونه", "sample", emptySet(), estimate)
    private val ideas = listOf("a","b").map { MealIdea(Dish(it, it, listOf(Portion(item,"یک سهم",100)), estimate),
        MealMoment.entries.toSet()) }
    private fun day(p: FoodProfile, referral: Boolean = false) = foodDay(date, p, ideas, referral, 60)
    @Test fun examplesTandPChangeOnlyWhenRequested() {
        val t = day(profile)
        assertEquals(DayShape.INSIDE_WINDOW, t.shape)
        assertEquals(listOf(MealMoment.BEFORE_TRAINING, MealMoment.AFTER_TRAINING), t.meals.map { it.moment })
        assertEquals(profile.meals, t.meals.map { it.at })
        assertTrue(t.choices.any { it is DayChoice.MoveMeal })
        assertEquals(listOf(70,70), t.meals.map { it.targetShareGrams })
        assertEquals(46, t.meals.last().remainingAfterShakeGrams)
        val morning = day(profile.copy(trainingTime = h(9)))
        assertEquals(DayShape.FASTED, morning.shape)
        assertEquals(120, morning.minutesUntilNextMealAfterTraining)
        assertEquals(MealMoment.AFTER_TRAINING, morning.meals.first().moment)
        assertTrue(day(profile.copy(trainingTime = h(8))).choices.any { it is DayChoice.MoveWindow })
        val late = day(profile.copy(trainingTime = h(22)))
        assertEquals(DayShape.AFTER_WINDOW, late.shape)
        assertEquals(780, late.minutesUntilNextMealAfterTraining)
        assertTrue(late.choices.contains(DayChoice.KeepPlan))
        assertTrue(late.choices.filterIsInstance<DayChoice.MoveWindow>().all { profile.withChoice(it).isValid() })
        assertEquals(profile.meals, late.meals.map { it.at })
        val rest = day(profile.copy(trainingTime = null, dailyProteinTargetGrams = null, shakeProteinGrams = null))
        assertEquals(DayShape.REST_DAY, rest.shape)
        assertTrue(rest.meals.all { it.at != null && it.targetShareGrams == null && it.remainingAfterShakeGrams == null })
        assertEquals(3, day(profile.copy(meals = listOf(h(12),h(16),h(20)))).meals.size)
    }
    @Test fun everyReferralStateRedactsMainDishesAndAlternatives() {
        val no = HealthTag.entries.associateWith { HealthAnswer.NO }
        for (tag in listOf(HealthTag.KIDNEY, HealthTag.DIABETES, HealthTag.GLUCOSE_LOWERING_MED, HealthTag.PREGNANCY,
            HealthTag.EATING_DISORDER)) for (answer in HealthAnswer.entries + listOf(null)) {
            val answers = if (answer == null) no - tag else no + (tag to answer)
            val day = day(profile, foodReferral(answers))
            assertEquals(answer != HealthAnswer.NO, day.referral)
            if (day.referral) {
                assertNull(day.shape); assertNull(day.windowStart); assertNull(day.windowEnd); assertNull(day.trainingTime)
                assertNull(day.minutesUntilNextMealAfterTraining); assertTrue(day.choices.isEmpty())
                assertTrue(FoodReason.SPECIALIST_REFERRAL in day.notices)
                for (meal in day.meals) {
                    assertNull(meal.at); assertNull(meal.targetShareGrams); assertFalse(meal.shakeIncluded)
                    assertNull(meal.remainingAfterShakeGrams)
                    for (dish in meal.alternatives + requireNotNull(meal.dish)) {
                        assertNull(dish.protein)
                        assertTrue(dish.portions.all { it.grams == null && it.amountFa.isEmpty() && it.food.proteinPer100g == null })
                    }
                }
            }
        }
    }
}
