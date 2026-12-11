package tech.levian.body.testing

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import tech.levian.body.model.*

private fun hour(h: Int) = LocalTime.of(h, 0)
private fun ingredient(id: String, name: String, group: String, vararg allergens: Allergen) =
    FoodItem(id, name, group, allergens.toSet(), proteinPer100g = null)

private val rice = ingredient("rice", "برنج", "grain")
private val lentils = ingredient("lentils", "عدس", "legume")
private val chicken = ingredient("chicken", "مرغ", "meat")
private val yogurt = ingredient("yogurt", "ماست", "dairy", Allergen.DAIRY)

/** Synthetic main dishes for screen development. No composition data or review is claimed. */
private fun dish(id: String, name: String, other: FoodItem) = Dish("sample_$id", "$name (نمونه)",
    listOf(Portion(rice, "یک کاسهٔ کوچک", null), Portion(other, "یک سهم", null)), protein = null)
internal val sampleDishes = listOf(dish("yogurt_rice", "کته با ماست", yogurt),
    dish("lentil_rice", "عدس‌پلو", lentils), dish("chicken_rice", "مرغ و برنج", chicken))

internal fun sampleProfile(scenario: FakeScenario): FoodProfile? {
    if (scenario in setOf(FakeScenario.NO_FOOD_PROFILE, FakeScenario.FIRST_RUN)) return null
    val shake = scenario == FakeScenario.PROTEIN_TARGET_WITH_SHAKE
    val training = when (scenario) {
        FakeScenario.FOOD_FASTED -> hour(8)
        FakeScenario.FOOD_AFTER_WINDOW -> hour(22)
        FakeScenario.FOOD_REST_DAY -> null
        else -> hour(18)
    }
    val meals = when (scenario) {
        FakeScenario.THIRD_MEAL -> listOf(hour(12), hour(16), hour(20))
        FakeScenario.FOOD_FASTED -> listOf(hour(12), hour(20))
        else -> listOf(hour(15), hour(20))
    }
    return FoodProfile(hour(12), hour(21), meals,
        training, if (scenario == FakeScenario.DAIRY_ALLERGY) setOf(Allergen.DAIRY) else emptySet(),
        emptySet(), if (scenario == FakeScenario.FOOD_ALL_FILTERED) emptySet() else null,
        shake, 24.takeIf { shake }, 1.takeIf { shake }, 140.takeIf { shake })
}

internal fun minutesBetween(from: LocalTime, to: LocalTime) = Math.floorMod(ChronoUnit.MINUTES.between(from, to).toInt(), 1440)

internal fun sampleDay(date: LocalDate, profile: FoodProfile, referral: Boolean, selected: Map<Int, String>,
    choiceMade: Boolean): FoodDay {
    val options = sampleDishes.filter { dish ->
        dish.id !in profile.dislikes && dish.portions.all { (food) ->
            food.id !in profile.dislikes && profile.available?.contains(food.id) != false &&
                (food.allergens ?: Allergen.entries.toSet()).intersect(profile.allergens).isEmpty()
        }
    }
    val windowMinutes = minutesBetween(profile.windowStart, profile.windowEnd).toLong()
    val training = profile.trainingTime
    val shape = when {
        referral -> null
        training == null -> DayShape.REST_DAY
        minutesBetween(profile.windowStart, training) <= minutesBetween(profile.windowStart, profile.windowEnd) -> DayShape.INSIDE_WINDOW
        training < profile.windowStart -> DayShape.FASTED
        else -> DayShape.AFTER_WINDOW
    }
    val trainingOffset = training?.let { minutesBetween(profile.windowStart, it) }
    val offsets = profile.meals.map { minutesBetween(profile.windowStart, it) }
    val before = trainingOffset?.let { offset -> offsets.indexOfLast { it < offset } }
    val after = trainingOffset?.let { offset -> offsets.indexOfFirst { it >= offset } }
    val meals = profile.meals.mapIndexed { i, at ->
        val moment = when {
            shape == DayShape.INSIDE_WINDOW && i == before -> MealMoment.BEFORE_TRAINING
            shape == DayShape.INSIDE_WINDOW && i == after -> MealMoment.AFTER_TRAINING
            shape == DayShape.FASTED && i == 0 -> MealMoment.AFTER_TRAINING
            shape == DayShape.AFTER_WINDOW && i == profile.meals.lastIndex -> MealMoment.BEFORE_TRAINING
            else -> MealMoment.REGULAR
        }
        val main = options.find { it.id == selected[i] } ?: options.takeIf { it.isNotEmpty() }?.let { it[i % it.size] }
        val reason = when {
            main == null -> FoodReason.NO_MATCH
            referral -> FoodReason.SPECIALIST_REFERRAL
            moment == MealMoment.BEFORE_TRAINING -> FoodReason.BEFORE_TRAINING
            moment == MealMoment.AFTER_TRAINING -> FoodReason.AFTER_TRAINING
            else -> FoodReason.REGULAR_MEAL
        }
        val share = profile.dailyProteinTargetGrams?.takeUnless { referral }?.div(profile.meals.size)
        val shake = !referral && profile.hasShake && profile.shakeMeal == i && profile.allergens.isEmpty()
        val remaining = if (share != null && shake) profile.shakeProteinGrams?.let { (share - it).coerceAtLeast(0) } else null
        MealPlan(at.takeUnless { referral }, moment, main, options.filter { it != main }, reason, share, shake, remaining)
    }
    // Sample sessions last one hour. The late-session gap crosses midnight.
    val gap = when (shape) {
        DayShape.FASTED, DayShape.AFTER_WINDOW -> minutesBetween(training!!.plusHours(1), profile.meals.first())
        else -> null
    }
    val choices = buildList {
        if (choiceMade) return@buildList
        if (shape == DayShape.FASTED && minutesBetween(training!!.plusHours(1), profile.windowStart) > 120) {
            val start = training.plusHours(1)
            add(DayChoice.MoveWindow(start, start.plusMinutes(windowMinutes)))
        }
        if (shape == DayShape.AFTER_WINDOW) {
            val mealAt = training!!.minusMinutes(90)
            val previousMeal = profile.meals[profile.meals.lastIndex - 1]
            val previousOffset = minutesBetween(profile.windowStart, previousMeal)
            val mealOffset = minutesBetween(profile.windowStart, mealAt)
            if (mealOffset > previousOffset && mealOffset <= windowMinutes) {
                add(DayChoice.MoveMeal(profile.meals.lastIndex, mealAt))
            }
            val end = training.plusHours(1)
            add(DayChoice.MoveWindow(end.minusMinutes(windowMinutes), end))
            add(DayChoice.MoveTraining(profile.meals.last().minusHours(1)))
        }
        if (isNotEmpty()) add(DayChoice.KeepPlan)
    }
    val notices = buildList {
        add(FoodReason.UNREVIEWED)
        if (options.size == 1) add(FoodReason.NO_ALTERNATIVE)
        if (referral) add(FoodReason.SPECIALIST_REFERRAL)
        if (!referral && minutesBetween(profile.windowEnd, profile.windowStart) < 720) add(FoodReason.SHORT_FASTING_WINDOW)
        if (shape == DayShape.FASTED) add(FoodReason.FASTED_TRAINING)
        if (shape == DayShape.AFTER_WINDOW) add(FoodReason.LATE_TRAINING)
    }
    return FoodDay(date, shape, meals, choices, referral, false, notices, gap, training.takeUnless { referral },
        profile.windowStart.takeUnless { referral }, profile.windowEnd.takeUnless { referral })
}
