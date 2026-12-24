package tech.levian.body.data

import android.content.res.AssetManager
import org.json.JSONArray
import tech.levian.body.model.ExerciseMedia

internal object BundledMedia {
    fun load(assets: AssetManager): Map<String, ExerciseMedia.Animated> {
        val files = assets.list("media").orEmpty().toSet()
        if ("manifest.json" !in files) return emptyMap()
        val records = assets.open("media/manifest.json").bufferedReader().use { JSONArray(it.readText()) }
        return index(records, files)
    }

    fun index(records: JSONArray, files: Set<String>): Map<String, ExerciseMedia.Animated> = buildMap {
        for (i in 0 until records.length()) {
            val row = records.getJSONObject(i)
            val file = row.getString("file")
            val poster = row.optString("posterFile")
            if (poster !in files || !row.optString("posterSha256").matches(Regex("[a-f0-9]{64}"))) continue
            if (file in files) put(row.getString("exerciseId"), ExerciseMedia.Animated(
                "media/$file", row.getString("licenseNote"), row.getBoolean("releaseReady"), "media/$poster"
            ))
        }
    }
}
