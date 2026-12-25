package tech.levian.body.data

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class GymMigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val name = "migration-test.db"

    private fun createLegacy(version: Int, seed: (SQLiteDatabase) -> Unit) {
        context.deleteDatabase(name)
        val schema = javaClass.getResourceAsStream("/tech.levian.body.data.GymDatabase/$version.json")!!
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) {
                val row = tables.getJSONObject(i)
                fun execute(template: String) = old.execSQL(template.replace("\${TABLE_NAME}", row.getString("tableName")))
                execute(row.getString("createSql"))
                val indices = row.optJSONArray("indices")
                if (indices != null) for (j in 0 until indices.length()) execute(indices.getJSONObject(j).getString("createSql"))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            seed(old)
            old.version = version
        }
    }

    @Test fun versionSixAddsEmptyPrioritiesWithoutChangingAnswers() = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        createLegacy(6) { it.execSQL("INSERT INTO AnswerRow VALUES ('currentPain','UNKNOWN','2026-01-01T00:00:00Z')") }
        val migrated = GymDatabase.open(context, name)
        try {
            assertEquals(7, migrated.openHelper.writableDatabase.version)
            assertEquals(AnswerRow("currentPain", HealthAnswer.UNKNOWN, "2026-01-01T00:00:00Z"), migrated.gym().answers().single())
            assertTrue(migrated.gym().priorities().isEmpty())
            assertTrue(migrated.gym().extras().isEmpty())
            val off = ExtraRow(0, "SPEED", "false", false, "2026-01-01T00:00:00Z")
            migrated.gym().put(off)
            assertEquals(off, migrated.gym().extras().single())
            val priority = MusclePriority(BodyMuscle.LATS, 1)
            migrated.gym().put(priority)
            assertEquals(priority, migrated.gym().priorities().single())
        } finally { migrated.close() }
    }

    @Test fun versionFourKeepsHistoryAndNormalizesLegacyPhotos() = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val jpeg = javaClass.getResourceAsStream("/fixtures/rotated-camera.jpg")!!.use { it.readBytes() }
        createLegacy(4) { old ->
            old.execSQL("INSERT INTO AnswerRow VALUES ('currentPain','NO','2025-01-01T00:00:00Z')")
            old.execSQL("INSERT INTO Photo VALUES (7,'2025-01-01T00:00:00Z','BACK','old.jpg',NULL)")
            for (i in jpeg.indices step photoPartSize) old.execSQL("INSERT INTO PhotoPart VALUES (7,?,?)",
                arrayOf(i / photoPartSize, jpeg.copyOfRange(i, minOf(i + photoPartSize, jpeg.size))))
        }
        val migrated = GymDatabase.open(context, name)
        try {
            val sql = migrated.openHelper.writableDatabase
            assertEquals(GYM_VERSION, sql.version)
            assertEquals(HealthAnswer.NO, migrated.gym().answers().single().answer)
            assertTrue(PhotoCodec.isStoredJpeg(sql.photoBytes(7), PhotoCodec.maxEdge))
            assertTrue(PhotoCodec.isStoredJpeg(migrated.progress().thumb(7), PhotoCodec.thumbEdge))
            assertNull(migrated.progress().goal())
        } finally { migrated.close() }
    }

    @Test fun versionTwoRunningTimerRetainsItsAdjustedDeadlineAndOriginalStart() = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val start = "2025-01-01T00:00:00Z"
        val end = "2025-01-01T00:01:30Z"
        val at = SetPosition(1, 0, true, 0, null).pack()
        val exercise = TrainingData.load(context.assets).exercises.first()
        val slot = PlannedSlot(0, exercise, "station", 3, null, 120, null, Reason(ReasonCode.PLANNED))
        val plan = SessionPreview(SessionType.UPPER_A, SessionVariant.FULL, listOf(slot), emptyList(), emptyList(), 55..70)
        createLegacy(2) { old ->
            old.execSQL("""INSERT INTO Workout (id,startedAt,type,variant,status,plan,plannedWorkSets)
                VALUES (1,?,'UPPER_A','FULL','ACTIVE',?,3)""", arrayOf(start, plan.pack()))
            old.execSQL("INSERT INTO LogReceipt VALUES (1,?)", arrayOf(at))
            old.execSQL("""INSERT INTO SetLog (sessionId,token,exerciseId,equipmentId,loadType,loadGrams,reps,status,loggedAt)
                VALUES (1,?,?,'station',?,10000,'[8]','DONE',?)""", arrayOf(at, exercise.id, exercise.loadType.name, start))
            old.execSQL("INSERT INTO ActiveCursor (id,sessionId,awaitingPain,timerKind,endsAt) VALUES (1,1,0,'REST',?)",
                arrayOf(end))
        }
        val migrated = GymDatabase.open(context, name)
        try {
            val cursor = requireNotNull(migrated.gym().cursor())
            assertEquals(start, cursor.timerStartedAt)
            assertEquals(end, cursor.endsAt)
        } finally { migrated.close() }
    }

    @Test fun releasedVersionOneOpensWithOriginalRowsAndCurrentRoomIdentity() = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        createLegacy(1) { it.execSQL("INSERT INTO AnswerRow VALUES('currentPain','UNKNOWN','2025-01-01T00:00:00Z')") }
        val migrated = GymDatabase.open(context, name)
        try {
            val sql = migrated.openHelper.writableDatabase
            assertEquals(GYM_VERSION, sql.version)
            val persisted = migrated.gym().answers().single()
            assertEquals(HealthAnswer.UNKNOWN, persisted.answer)
            assertEquals("2025-01-01T00:00:00Z", persisted.updatedAt)
            assertNull(migrated.gym().backupLog())
            assertNull(migrated.gym().latestDeloadResponse())
            sql.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
                val tables = buildSet { while (c.moveToNext()) add(c.getString(0)) }
                assertEquals(backupTables.toSet(), tables - setOf("android_metadata", "sqlite_sequence", "room_master_table"))
            }
        } finally { migrated.close() }
    }
}
