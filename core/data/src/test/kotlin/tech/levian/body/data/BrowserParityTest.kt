package tech.levian.body.data

import androidx.room.Room
import androidx.room.withTransaction
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BrowserParityTest {
    @Test fun writeAndroidReference() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, GymDatabase::class.java).build()
        val folder = File(requireNotNull(System.getProperty("parityOutput"))).apply { mkdirs() }
        try {
            val trace = parityTrace(db, TrainingData.load(context.assets)) {
                val archive = File(folder, "synthetic.zip")
                try {
                    db.withTransaction {
                        val sql = db.openHelper.writableDatabase
                        sql.execSQL("SAVEPOINT web_fixture")
                        try {
                            // Span multiple authenticated records, including rows without a web screen.
                            val random = kotlin.random.Random(90210)
                            repeat(120) {
                                val note = buildString { repeat(900) { append(random.nextInt(33, 127).toChar()) } }
                                db.days().insert(MealEntry(date = "2026-03-21", meal = 1, dishId = null, dishName = null, note = note))
                            }
                            db.days().insert(ReminderSent("2026-03-21", "BACKUP"))
                            fun export(name: String) {
                                BackupArchive(sql).write(archive, Instant.parse("2026-03-21T02:00:00Z"),
                                    3, false, db.gym().closedCount())
                                File(folder, name).outputStream().use {
                                    BackupCrypto.encrypt(archive, it, "synthetic-fixture".toCharArray())
                                }
                            }
                            export("cluster.bsbak")
                            db.gym().put(EquipmentRow("invalid", "{}"))
                            export("invalid-nested.bsbak")
                        } finally {
                            sql.execSQL("ROLLBACK TO web_fixture")
                            sql.execSQL("RELEASE web_fixture")
                        }
                    }
                } finally { archive.delete() }
            }
            File(folder, "trace.json").writeText(trace.pack())
        } finally { db.close() }
    }
}
