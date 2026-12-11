@file:kotlinx.serialization.UseSerializers(TimeText::class)

package tech.levian.body.model

import java.time.LocalDate
import java.time.LocalTime

enum class Allergen { DAIRY, EGG, GLUTEN, PEANUT, TREE_NUT, SOY, FISH, SHELLFISH, SESAME }
enum class MealMoment { BEFORE_TRAINING, AFTER_TRAINING, REGULAR }
enum class DayShape { INSIDE_WINDOW, FASTED, AFTER_WINDOW, REST_DAY }

/** Owner inputs. Meal indices are zero-based. Null availability means unrestricted, empty means none.
 * shakeMeal selects one serving with that meal. A missing product label never implies zero grams. */
@kotlinx.serialization.Serializable
data class FoodProfile(
    val windowStart: LocalTime, val windowEnd: LocalTime, val meals: List<LocalTime>,
    val trainingTime: LocalTime?, val allergens: Set<Allergen>, val dislikes: Set<String>,
    val available: Set<String>?, val hasShake: Boolean, val shakeProteinGrams: Int?,
    val shakeMeal: Int?, val dailyProteinTargetGrams: Int?,
)

data class Estimate(val grams: Double, val source: String) {
    init { require(grams.isFinite() && grams >= 0 && source.isNotBlank()) }
}

/** Unknown ingredient allergens are represented by null. Preferences use stable food IDs. */
data class FoodItem(val id: String, val nameFa: String, val group: String,
    val allergens: Set<Allergen>?, val proteinPer100g: Estimate?)
data class Portion(val food: FoodItem, val amountFa: String, val grams: Int?)
data class Dish(val id: String, val nameFa: String, val portions: List<Portion>, val protein: Estimate?) {
    init {
        require(protein == null || (portions.isNotEmpty() && portions.all {
            it.grams != null && it.grams > 0 && it.food.proteinPer100g != null
        }))
    }
}

enum class FoodReason {
    BEFORE_TRAINING, AFTER_TRAINING, REGULAR_MEAL, NO_MATCH, NO_ALTERNATIVE, SPECIALIST_REFERRAL,
    FASTED_TRAINING, LATE_TRAINING, SHORT_FASTING_WINDOW, UNREVIEWED,
}

sealed interface DayChoice {
    data class MoveWindow(val start: LocalTime, val end: LocalTime) : DayChoice
    data class MoveMeal(val meal: Int, val to: LocalTime) : DayChoice
    data class MoveTraining(val to: LocalTime) : DayChoice
    data object KeepPlan : DayChoice
}

data class MealPlan(val at: LocalTime?, val moment: MealMoment, val dish: Dish?, val alternatives: List<Dish>,
    val reason: FoodReason, val targetShareGrams: Int?, val shakeIncluded: Boolean,
    val remainingAfterShakeGrams: Int?)

/** During referral shape, meal times, target shares and window choices are absent. */
data class FoodDay(val date: LocalDate, val shape: DayShape?, val meals: List<MealPlan>,
    val choices: List<DayChoice>, val referral: Boolean, val reviewed: Boolean,
    val notices: List<FoodReason>, val minutesUntilNextMealAfterTraining: Int?,
    val trainingTime: LocalTime?, val windowStart: LocalTime?, val windowEnd: LocalTime?)
data class MealLog(val id: Long, val date: LocalDate, val meal: Int, val dishId: String?,
    val dishNameFa: String?, val noteFa: String?)
