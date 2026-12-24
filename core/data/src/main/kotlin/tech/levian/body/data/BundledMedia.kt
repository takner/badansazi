package tech.levian.body.data

import android.content.res.AssetManager
import org.json.JSONArray
import tech.levian.body.model.ExerciseMedia

internal object BundledMedia {
    fun load(assets: AssetManager, legacyAndroid: Boolean = false): Map<String, ExerciseMedia.Animated> {
        val files = assets.list("media").orEmpty().toSet()
        if ("manifest.json" !in files) return emptyMap()
        val records = assets.open("media/manifest.json").bufferedReader().use { JSONArray(it.readText()) }
        // The released Android renderer can display the first frame of an animated WebP.
        val oldManifest = legacyAndroid && (0 until records.length()).all { records.getJSONObject(it).isNull("posterFile") }
        return index(records, files, oldManifest)
    }

    fun index(records: JSONArray, files: Set<String>, oldManifest: Boolean = false): Map<String, ExerciseMedia.Animated> = buildMap {
        for (i in 0 until records.length()) {
            val row = records.getJSONObject(i)
            val file = row.getString("file")
            val poster = if (oldManifest) file else row.optString("posterFile")
            if (poster !in files || !oldManifest && !row.optString("posterSha256").matches(Regex("[a-f0-9]{64}"))) continue
            if (file in files) put(row.getString("exerciseId"), ExerciseMedia.Animated(
                "media/$file", row.getString("licenseNote"), row.getBoolean("releaseReady"), "media/$poster"
            ))
        }
    }
}
