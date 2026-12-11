package tech.levian.body.data

import java.time.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.engine.*
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FoodCatalogTest {
    private val catalog = TrainingData.load(RuntimeEnvironment.getApplication().assets)
    private val noon = LocalTime.NOON
    private val profile = FoodProfile(noon, noon.plusHours(9), listOf(noon, noon.plusHours(8)), noon.plusHours(6),
        emptySet(), emptySet(), null, false, null, null, null)
    private val date = LocalDate.parse("2026-12-14")
    private fun checkOptions(profile: FoodProfile, four: Boolean) {
        for (p in listOf(profile, profile.copy(trainingTime = null))) {
            val day = foodDay(date, p, catalog.dishes, false, 60)
            for (meal in day.meals) {
                val dishes = listOfNotNull(meal.dish) + meal.alternatives
                val expected = catalog.dishes.filter { idea ->
                    meal.moment in idea.moments && idea.dish.id !in p.dislikes && idea.dish.portions.all {
                        it.food.id !in p.dislikes && (p.available == null || it.food.id in p.available.orEmpty()) &&
                            (p.allergens.isEmpty() || it.food.allergens?.intersect(p.allergens)?.isEmpty() == true)
                    }
                }
                val group = expected.find { it.dish.id == meal.dish?.id }?.group
                assertEquals(expected.filter { it.group == group }.map { it.dish.id }.toSet(), dishes.map { it.id }.toSet())
                assertEquals(dishes.size, dishes.distinctBy { it.id }.size)
                assertEquals(expected.isEmpty(), dishes.isEmpty())
                if (four) assertTrue(dishes.size >= 4)
                for (idea in catalog.dishes.filter { meal.moment in it.moments })
                    assertEquals(idea in expected, idea.dish.allowed(p))
                if (expected.isEmpty()) assertEquals(FoodReason.NO_MATCH, meal.reason)
            }
        }
    }
    @Test fun allSingleAndPairedAllergiesIncludingUncertainRecipes() {
        for (a in Allergen.entries) for (b in Allergen.entries)
            checkOptions(profile.copy(allergens = setOf(a,b)), a == b)
        for (key in listOf("bread", "kashk", "doogh", "soy_sauce", "mayo", "tahini", "sausage"))
            assertNull(catalog.foods.single { it.id == key }.allergens)
        for (id in catalog.foods.map { it.id } + catalog.dishes.map { it.dish.id })
            checkOptions(profile.copy(dislikes = setOf(id)), false)
    }
    @Test fun generatedPantriesDislikesAndAllergiesAlwaysReturnExactlyEligibleDishes() {
        val random = Random(106)
        repeat(250) {
            fun <T> subset(items: List<T>, chance: Int) = items.filter { random.nextInt(100) < chance }.toSet()
            val foods = catalog.foods.map { it.id }
            checkOptions(profile.copy(available = subset(foods, random.nextInt(101)),
                dislikes = subset(foods + catalog.dishes.map { it.dish.id }, random.nextInt(35)),
                allergens = subset(Allergen.entries, random.nextInt(55))), false)
        }
    }
}
