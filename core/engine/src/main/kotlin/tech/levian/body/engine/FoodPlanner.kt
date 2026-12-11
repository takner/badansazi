package tech.levian.body.engine

import java.time.LocalDate
import java.time.LocalTime
import tech.levian.body.model.*

data class MealIdea(val dish: Dish, val moments: Set<MealMoment>, val group: String = "main")

private fun offset(start: LocalTime, time: LocalTime) =
    Math.floorMod(time.toSecondOfDay() / 60 - start.toSecondOfDay() / 60, 1440)

fun FoodProfile.isValid(): Boolean {
    val length = offset(windowStart, windowEnd)
    val times = meals.map { offset(windowStart, it) }
    return length > 0 && meals.size in 2..3 && times.all { it <= length } &&
        times.zipWithNext().all { (a,b) -> a < b } && (dailyProteinTargetGrams ?: 1) > 0 &&
        (shakeProteinGrams ?: 1) > 0 && (shakeMeal == null || shakeMeal in meals.indices) &&
        (hasShake || shakeMeal == null && shakeProteinGrams == null)
}

fun FoodProfile.withChoice(choice: DayChoice): FoodProfile = when (choice) {
    is DayChoice.MoveWindow -> copy(windowStart = choice.start, windowEnd = choice.end,
        meals = meals.map { choice.start.plusMinutes(offset(windowStart, it).toLong()) })
    is DayChoice.MoveMeal -> copy(meals = meals.mapIndexed { index, at -> if (index == choice.meal) choice.to else at })
    is DayChoice.MoveTraining -> copy(trainingTime = choice.to)
    DayChoice.KeepPlan -> this
}

fun foodReferral(answers: Map<HealthTag, HealthAnswer>) = listOf(HealthTag.KIDNEY, HealthTag.DIABETES,
    HealthTag.GLUCOSE_LOWERING_MED, HealthTag.PREGNANCY, HealthTag.EATING_DISORDER).any { answers[it] != HealthAnswer.NO }

fun Dish.allowed(profile: FoodProfile) = id !in profile.dislikes && portions.all { (food) ->
    food.id !in profile.dislikes && profile.available?.contains(food.id) != false &&
        profile.allergens.none { food.allergens?.contains(it) != false }
}

private fun Dish.withoutAmounts() = copy(protein = null, portions = portions.map {
    Portion(it.food.copy(proteinPer100g = null), "", null)
})

fun foodDay(date: LocalDate, profile: FoodProfile, catalog: List<MealIdea>, referral: Boolean,
    durationMinutes: Int, selected: Map<Int, String> = emptyMap(), acceptedChoice: Boolean = false): FoodDay {
    require(profile.isValid())
    val start = profile.windowStart
    val length = offset(start, profile.windowEnd)
    val time = profile.trainingTime
    val training = time?.let { offset(start, it) }
    val shape = when {
        referral -> null
        training == null -> DayShape.REST_DAY
        training <= length -> DayShape.INSIDE_WINDOW
        time < start && (start < profile.windowEnd || training - length > 1440 - training) -> DayShape.FASTED
        else -> DayShape.AFTER_WINDOW
    }
    val offsets = profile.meals.map { offset(start, it) }
    val before = offsets.indexOfLast { training != null && it < training }
    val after = offsets.indexOfFirst { training != null && it >= training }
    val safe = catalog.filter { it.dish.allowed(profile) }
    val meals = profile.meals.mapIndexed { i, at ->
        val moment = when {
            shape == DayShape.INSIDE_WINDOW && i == before -> MealMoment.BEFORE_TRAINING
            shape == DayShape.INSIDE_WINDOW && i == after -> MealMoment.AFTER_TRAINING
            shape == DayShape.FASTED && i == 0 -> MealMoment.AFTER_TRAINING
            shape == DayShape.AFTER_WINDOW && i == profile.meals.lastIndex -> MealMoment.BEFORE_TRAINING
            else -> MealMoment.REGULAR
        }
        val groups = safe.filter { moment in it.moments }.groupBy { it.group }
        val eligible = groups.values.flatten()
        val withAlternatives = eligible.filter { groups.getValue(it.group).size > 1 }.ifEmpty { eligible }
        val chosen = eligible.find { it.dish.id == selected[i] } ?: withAlternatives.takeIf { it.isNotEmpty() }
            ?.let { options -> options[Math.floorMod(date.toEpochDay() + i, options.size.toLong()).toInt()] }
        fun display(dish: Dish) = if (referral) dish.withoutAmounts() else dish
        val main = chosen?.dish?.let(::display)
        val alternatives = groups[chosen?.group].orEmpty().filter { it != chosen }.map { display(it.dish) }
        val reason = when {
            main == null -> FoodReason.NO_MATCH
            referral -> FoodReason.SPECIALIST_REFERRAL
            moment == MealMoment.BEFORE_TRAINING -> FoodReason.BEFORE_TRAINING
            moment == MealMoment.AFTER_TRAINING -> FoodReason.AFTER_TRAINING
            else -> FoodReason.REGULAR_MEAL
        }
        val share = profile.dailyProteinTargetGrams?.takeUnless { referral }?.div(profile.meals.size)
        val shake = !referral && profile.hasShake && profile.shakeMeal == i && profile.allergens.isEmpty() &&
            "shake" !in profile.dislikes && profile.available?.contains("shake") != false
        MealPlan(at.takeUnless { referral }, moment, main, alternatives, reason, share, shake,
            if (share != null && shake) profile.shakeProteinGrams?.let { (share - it).coerceAtLeast(0) } else null)
    }
    val gap = when (shape) {
        DayShape.FASTED, DayShape.AFTER_WINDOW -> (offset(time!!, profile.meals.first()) - durationMinutes).coerceAtLeast(0)
        else -> null
    }
    val choices = buildList {
        if (acceptedChoice || time == null || referral) return@buildList
        val end = time.plusMinutes(durationMinutes.toLong())
        val preAt = time.minusMinutes(EngineConfig.preMealMinutes.first.toLong())
        fun meal(i: Int, at: LocalTime) {
            val choice = DayChoice.MoveMeal(i, at)
            if (i in offsets.indices && profile.meals[i] != at && profile.withChoice(choice).isValid()) add(choice)
        }
        when (shape) {
            DayShape.FASTED -> if (offset(time, start) - durationMinutes > EngineConfig.postMealMinutes)
                add(DayChoice.MoveWindow(end, end.plusMinutes(length.toLong())))
            DayShape.AFTER_WINDOW -> {
                meal(offsets.lastIndex, preAt)
                add(DayChoice.MoveWindow(end.minusMinutes(length.toLong()), end))
                add(DayChoice.MoveTraining(profile.meals.last().minusMinutes(durationMinutes.toLong())))
            }
            DayShape.INSIDE_WINDOW -> {
                if (before < 0 || training!! - offsets[before] !in EngineConfig.preMealMinutes) meal(before.coerceAtLeast(0), preAt)
                if (after < 0 || offsets[after] - training!! - durationMinutes !in 0..EngineConfig.postMealMinutes)
                    meal(if (after < 0) offsets.lastIndex else after, end)
            }
            else -> Unit
        }
        if (isNotEmpty()) add(DayChoice.KeepPlan)
    }
    val notices = buildList {
        add(FoodReason.UNREVIEWED)
        if (meals.any { it.dish != null && it.alternatives.isEmpty() }) add(FoodReason.NO_ALTERNATIVE)
        if (referral) add(FoodReason.SPECIALIST_REFERRAL)
        if (!referral && 1440 - length < EngineConfig.fastingGoalMinutes) add(FoodReason.SHORT_FASTING_WINDOW)
        if (shape == DayShape.FASTED) add(FoodReason.FASTED_TRAINING)
        if (shape == DayShape.AFTER_WINDOW) add(FoodReason.LATE_TRAINING)
    }
    return FoodDay(date, shape, meals, choices, referral, false, notices, gap, time.takeUnless { referral },
        start.takeUnless { referral }, profile.windowEnd.takeUnless { referral })
}
