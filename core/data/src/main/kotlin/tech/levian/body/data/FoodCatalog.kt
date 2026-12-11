package tech.levian.body.data

import org.json.JSONObject
import tech.levian.body.engine.MealIdea
import tech.levian.body.model.*

internal fun readMeals(root: JSONObject): Pair<List<FoodItem>, List<MealIdea>> {
    require(root.getString("reviewStatus") == "UNREVIEWED")
    val rows = root.getJSONArray("foods")
    val portions = (0 until rows.length()).map { index ->
        val r = rows.getJSONObject(index)
        val source = r.optJSONObject("source")
        val estimate = source?.let {
            Estimate(r.getDouble("proteinPer100g"), "USDA FoodData Central · " + it.getString("description") +
                " · " + it.getString("dataType") + " · " + it.getString("retrieved") + " · FDC " + it.getInt("fdcId"))
        }
        val item = FoodItem(r.getString("id"), r.getString("nameFa"), r.getString("group"),
            if (r.isNull("allergens")) null else r.strings("allergens").map(Allergen::valueOf).toSet(), estimate)
        Portion(item, r.getString("amountFa"), r.getInt("grams"))
    }.associateBy { it.food.id }
    val dishes = root.getJSONArray("dishes")
    return portions.values.map { it.food } to List(dishes.length()) { i ->
        val row = dishes.getJSONObject(i)
        val parts = row.strings("ingredients").map(portions::getValue)
        val estimate = if (parts.any { it.food.proteinPer100g == null }) null else
            Estimate(parts.sumOf { it.food.proteinPer100g!!.grams * it.grams!! / 100 },
                parts.joinToString("\n") { it.food.proteinPer100g!!.source })
        MealIdea(Dish(row.getString("id"), row.getString("nameFa"), parts, estimate),
            row.strings("moments").map(MealMoment::valueOf).toSet(), row.getString("group"))
    }
}
