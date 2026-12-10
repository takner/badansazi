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
import tech.levian.body.model.HealthAnswer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GymMigrationTest {
    @Test fun releasedVersionOneOpensWithOriginalRowsAndCurrentRoomIdentity() = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val context = RuntimeEnvironment.getApplication()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val schema = javaClass.getResourceAsStream("/tech.levian.body.data.GymDatabase/1.json")!!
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
            old.execSQL("INSERT INTO AnswerRow VALUES('currentPain','UNKNOWN','2025-01-01T00:00:00Z')")
            old.version = 1
        }
        val migrated = GymDatabase.open(context, name)
        try {
            val sql = migrated.openHelper.writableDatabase
            assertEquals(GYM_VERSION, sql.version)
            val persisted = migrated.gym().answers().single()
            assertEquals(HealthAnswer.UNKNOWN, persisted.answer)
            assertEquals("2025-01-01T00:00:00Z", persisted.updatedAt)
            assertNull(migrated.gym().backupLog())
            sql.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
                val tables = buildSet { while (c.moveToNext()) add(c.getString(0)) }
                assertEquals(backupTables.toSet(), tables - setOf("android_metadata", "sqlite_sequence", "room_master_table"))
            }
        } finally { migrated.close() }
    }
}
