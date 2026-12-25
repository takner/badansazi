package tech.levian.body.data

import java.time.Clock
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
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
            val files = mutableSetOf("manifest.json", "moves/manifest.json")
            fun checkFile(file: String, limit: Int, expectedSha: String): Int {
                assertTrue("Duplicate media file: $file", files.add(file))
                val bytes = assets.open("media/$file").use { it.readBytes() }
                assertTrue(file, bytes.size in 1..limit)
                assertEquals(file, expectedSha, sha256().digest(bytes).hex())
                return bytes.size
            }
            fun checkReview(row: JSONObject) {
                if (!row.getBoolean("releaseReady")) return
                assertFalse(row.isNull("reviewedAt"))
                LocalDate.parse(row.getString("reviewedAt"))
                assertFalse(row.isNull("reviewNote"))
                assertTrue(row.getString("reviewNote").isNotBlank())
            }
            var total = 0
            assertTrue(data.media.keys.all { it in data.exercises.map { ex -> ex.id }.toSet() })
            assertEquals((0 until records.length()).count { !records.getJSONObject(it).isNull("posterFile") }, data.media.size)
            for (i in 0 until records.length()) {
                val row = records.getJSONObject(i)
                val id = row.getString("exerciseId")
                val file = row.getString("file")
                checkReview(row)
                total += checkFile(file, 300_000, row.getString("sha256"))
                assertNotNull(catalog.exercise(id))
                val item = catalog.media(id)
                if (row.isNull("posterFile")) {
                    assertEquals(ExerciseMedia.Placeholder, item)
                } else {
                    val poster = row.getString("posterFile")
                    checkFile(poster, 20_000, row.getString("posterSha256"))
                    assertEquals("media/$poster", (item as ExerciseMedia.Animated).posterPath)
                    assertEquals("media/$file", item.path)
                    assertEquals(row.getBoolean("releaseReady"), item.releaseReady)
                }
            }
            assertTrue(total <= 20_000_000)

            val stills = assets.open("media/moves/manifest.json").bufferedReader().use { JSONArray(it.readText()) }
            val moveIds = mutableSetOf<String>()
            val advanced = mutableSetOf<String>()
            assertEquals(37, stills.length())
            for (i in 0 until stills.length()) {
                val row = stills.getJSONObject(i)
                val id = row.getString("moveId")
                val step = row.optInt("minStep", 1)
                assertTrue(step in 1..2)
                val ids = if (step == 1) moveIds else advanced
                assertTrue("Duplicate move: $id step $step", ids.add(id))
                val file = if (step == 1) "$id.webp" else "${id}_$step.webp"
                assertEquals(file, row.getString("file"))
                checkReview(row)
                checkFile("moves/$file", 25_000, row.getString("sha256"))
            }
            assertEquals(setOf("plank", "side_plank"), advanced)
            assertEquals(data.moves.filter { it.careful == null }.map { it.id }.toSet(), moveIds)

            // Robolectric can return nested paths directly, Android can list the directory instead.
            val packaged = assets.list("media").orEmpty().flatMap { entry ->
                if (entry == "moves") assets.list("media/moves").orEmpty().map { "moves/$it" }
                else listOf(entry)
            }
            assertEquals(files, packaged.toSet())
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
        target.put("posterFile", "poster.webp")
        target.put("posterSha256", "b".repeat(64))
        val available = assets.list("media").orEmpty().toSet() + replacement + "poster.webp"
        val replaced = BundledMedia.index(updated, available)
        assertEquals("media/$replacement", replaced.getValue(id).path)
        assertEquals("media/poster.webp", replaced.getValue(id).posterPath)
        assertNull(BundledMedia.index(updated, available - "poster.webp")[id])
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
