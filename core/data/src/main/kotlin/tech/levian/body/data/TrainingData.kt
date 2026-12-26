package tech.levian.body.data

import android.content.res.AssetManager
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject
import tech.levian.body.engine.HealthRules
import tech.levian.body.engine.ReviewStatus
import tech.levian.body.model.*

/** The only I/O boundary for the bundled catalog and screening table. No network or profile data. */
data class TrainingData(val catalogVersion: Int, val exercises: List<Exercise>, val healthRules: HealthRules,
    val media: Map<String, ExerciseMedia.Animated> = emptyMap(),
    val foods: List<FoodItem> = emptyList(), val dishes: List<tech.levian.body.engine.MealIdea> = emptyList(),
    val moves: List<Move> = emptyList()) {
    companion object {
        fun load(assets: AssetManager, legacyAndroid: Boolean = false): TrainingData {
            fun read(name: String) = assets.open(name).bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
            val catalog = read("catalog.json")
            val rows = catalog.getJSONArray("exercises")
            val moves = catalog.getJSONArray("moves")
            val health = read("health_rules.json")
            val mappings = health.getJSONObject("conditions")
            val (foods, dishes) = readMeals(read("foods.json"))
            return TrainingData(catalog.getInt("catalogVersion"), List(rows.length()) { exercise(rows.getJSONObject(it), legacyAndroid) },
                HealthRules(ReviewStatus.valueOf(health.getString("reviewStatus")),
                    HealthTag.entries.associateWith { mappings.strings(it.name).map(BioTag::valueOf).toSet() },
                    health.strings("requiresClearance").map(HealthTag::valueOf).toSet(),
                    health.strings("fastingNotice").map(HealthTag::valueOf).toSet()), BundledMedia.load(assets, legacyAndroid), foods, dishes,
                storage.decodeFromString<List<Move>>(moves.toString()).mapIndexed { index, move ->
                    val name = move.id.replace('_', ' ') + " exercise"
                    move.copy(youtube = video(moves.getJSONObject(index), name))
                })
        }

        internal fun video(row: JSONObject, name: String): YoutubeLink {
            if (row.isNull("youtubeVideoId") || row.optString("youtubeVideoId").isBlank()) {
                val query = URLEncoder.encode("$name proper form", "UTF-8")
                return YoutubeLink.Search("https://www.youtube.com/results?search_query=$query")
            }
            val id = row.getString("youtubeVideoId")
            require(Regex("[a-zA-Z0-9_-]{11}").matches(id))
            require(listOf("youtubeVerifiedAt", "youtubeVerifiedBy").all { !row.isNull(it) && row.optString(it).isNotBlank() })
            val seconds = if (row.isNull("youtubeSeconds")) null else row.getInt("youtubeSeconds").also {
                require(it > 0 && it.toDouble() == row.getDouble("youtubeSeconds"))
            }
            return YoutubeLink.Verified(id, seconds)
        }

        internal fun exercise(row: JSONObject, legacyAndroid: Boolean): Exercise {
            val nameEn = row.getString("nameEn")
            val youtube = video(row, nameEn)
            return Exercise(row.getString("id"), row.getString("nameFa"), nameEn,
                Muscle.valueOf(row.getString("primaryMuscle")), BodyPosition.valueOf(row.getString("bodyPosition")),
                LoadType.valueOf(row.getString("loadType")), row.getString("equipmentType"), row.getInt("repMin"),
                row.getInt("repMax"), row.getBoolean("clusterEligible"), row.getBoolean("autoLoad"),
                row.getInt("implementCount"), row.strings("tags").map(BioTag::valueOf).toSet(), row.strings("substitutes"),
                row.strings(if (legacyAndroid || row.isNull("webCuesFa")) "cuesFa" else "webCuesFa"), youtube, row.strings("requiredEquipmentTypes").toSet(),
                BodyMuscle.valueOf(row.getString("muscle")), row.strings("helpers").map(BodyMuscle::valueOf).toSet(),
                !row.isNull("dayOnly") && row.getBoolean("dayOnly"),
                row.strings("parts").map(MusclePart::valueOf).toSet(), row.getBoolean("speed"), row.getBoolean("compound"),
                row.optString("careful").takeIf { it.isNotBlank() }?.let(Careful::valueOf))
        }
    }
}

internal fun JSONObject.strings(key: String): List<String> {
    val items: JSONArray = getJSONArray(key)
    return List(items.length()) { items.getString(it) }
}
