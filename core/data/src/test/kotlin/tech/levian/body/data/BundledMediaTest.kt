package tech.levian.body.data

import java.security.MessageDigest
import java.time.Clock
import java.time.LocalDate
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.model.ExerciseMedia

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BundledMediaTest {
    private val context = RuntimeEnvironment.getApplication()
    private val assets = context.assets
    private val records = assets.open("media/manifest.json").bufferedReader().use { JSONArray(it.readText()) }
    private val data = TrainingData.load(assets)

    @Test fun manifestMatchesPackagedFilesAndCatalogLookup() {
        val db = GymDatabase.open(context, "media-test.db")
        try {
            val catalog = GymRepositories(db, data, Clock.systemUTC()).catalog
            val files = mutableSetOf<String>()
            var total = 0
            assertTrue(data.media.keys.all { it in data.exercises.map { ex -> ex.id }.toSet() })
            assertEquals(data.media.size, records.length())
            for (i in 0 until records.length()) {
                val row = records.getJSONObject(i)
                val id = row.getString("exerciseId")
                val file = row.getString("file")
                assertTrue(files.add(file))
                assertNotNull(catalog.exercise(id))
                val item = catalog.media(id) as ExerciseMedia.Animated
                assertEquals("media/$file", item.path)
                assertEquals(row.getBoolean("releaseReady"), item.releaseReady)
                if (item.releaseReady) {
                    assertFalse(row.isNull("reviewedAt"))
                    LocalDate.parse(row.getString("reviewedAt"))
                    assertFalse(row.isNull("reviewNote"))
                    assertTrue(row.getString("reviewNote").isNotBlank())
                }
                val bytes = assets.open(item.path).use { it.readBytes() }
                assertTrue(file, bytes.size in 1..300_000)
                total += bytes.size
                val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                assertEquals(file, row.getString("sha256"), sha)
            }
            assertEquals(files, assets.list("media").orEmpty().filter { it.endsWith(".webp") }.toSet())
            assertTrue(total <= 12_000_000)
        } finally {
            db.close()
        }
    }

    @Test fun replacingOneManifestRecordChangesOnlyItsAsset() {
        val updated = JSONArray(records.toString())
        val target = updated.getJSONObject(0)
        val id = target.getString("exerciseId")
        val replacement = "replacement.webp"
        target.put("file", replacement)
        val available = assets.list("media").orEmpty().toSet() + replacement
        val replaced = BundledMedia.index(updated, available)
        assertEquals("media/$replacement", replaced.getValue(id).path)
        assertEquals(data.media - id, replaced - id)
    }

    @Test fun omittedAssetFallsBackThroughCatalog() {
        val missing = records.getJSONObject(0)
        val available = assets.list("media").orEmpty().toSet() - missing.getString("file")
        val db = GymDatabase.open(context, "missing-media-test.db")
        try {
            val catalog = GymRepositories(db, data.copy(media = BundledMedia.index(records, available)), Clock.systemUTC()).catalog
            assertEquals(ExerciseMedia.Placeholder, catalog.media(missing.getString("exerciseId")))
            assertEquals(ExerciseMedia.Placeholder, catalog.media("unknown"))
        } finally {
            db.close()
        }
    }
}
