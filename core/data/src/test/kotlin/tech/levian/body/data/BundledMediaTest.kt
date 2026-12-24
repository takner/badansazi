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
            assertEquals((0 until records.length()).count { !records.getJSONObject(it).isNull("posterFile") }, data.media.size)
            for (i in 0 until records.length()) {
                val row = records.getJSONObject(i)
                val id = row.getString("exerciseId")
                val file = row.getString("file")
                assertTrue(files.add(file))
                assertNotNull(catalog.exercise(id))
                val item = catalog.media(id)
                if (row.isNull("posterFile")) {
                    assertEquals(ExerciseMedia.Placeholder, item)
                } else {
                    val poster = row.getString("posterFile")
                    assertTrue(files.add(poster))
                    assertEquals("media/$poster", (item as ExerciseMedia.Animated).posterPath)
                    assertEquals("media/$file", item.path)
                    assertEquals(row.getBoolean("releaseReady"), item.releaseReady)
                    val still = assets.open(item.posterPath).use { it.readBytes() }
                    assertTrue(still.size in 1..20_000)
                    assertEquals(row.getString("posterSha256"), sha256().digest(still).hex())
                }
                if (row.getBoolean("releaseReady")) {
                    assertFalse(row.isNull("reviewedAt"))
                    LocalDate.parse(row.getString("reviewedAt"))
                    assertFalse(row.isNull("reviewNote"))
                    assertTrue(row.getString("reviewNote").isNotBlank())
                }
                val bytes = assets.open("media/$file").use { it.readBytes() }
                assertTrue(file, bytes.size in 1..300_000)
                total += bytes.size
                val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                assertEquals(file, row.getString("sha256"), sha)
            }
            assertEquals(files, assets.list("media").orEmpty().filter { it.endsWith(".webp") }.toSet())
            assertTrue(total <= 20_000_000)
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
