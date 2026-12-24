package tech.levian.body.data

import java.time.Instant
import tech.levian.body.engine.EngineConfig
import tech.levian.body.model.SessionPreview
import tech.levian.body.model.SetPosition
import tech.levian.body.model.TimerKind
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** The latest successful export is also the baseline for the seven-session reminder. */
@Entity
internal data class BackupLog(@PrimaryKey val id: Int = 1, val createdAt: String,
    val includedPhotos: Boolean, val sessionCountAtBackup: Int)

/** File bytes are kept in private SQLite pages so the photo and workout replacement commits together.
 * Small parts avoid Android's per-row CursorWindow limit, including for full-resolution photos. */
@Entity
internal data class Photo(@PrimaryKey val id: Long, val takenAt: String, val pose: String,
    val file: String, val sessionId: Long?)

@Entity(primaryKeys = ["photoId", "part"], foreignKeys = [ForeignKey(entity = Photo::class,
    parentColumns = ["id"], childColumns = ["photoId"], onDelete = ForeignKey.CASCADE)])
internal class PhotoPart(val photoId: Long, val part: Int, val bytes: ByteArray)

internal const val GYM_VERSION = 7
internal val fromVersionOne = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE BackupLog (id INTEGER NOT NULL PRIMARY KEY, createdAt TEXT NOT NULL, includedPhotos INTEGER NOT NULL, sessionCountAtBackup INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE Photo (id INTEGER NOT NULL PRIMARY KEY, takenAt TEXT NOT NULL, pose TEXT NOT NULL, file TEXT NOT NULL, sessionId INTEGER)")
        db.execSQL("CREATE TABLE PhotoPart (photoId INTEGER NOT NULL, part INTEGER NOT NULL, bytes BLOB NOT NULL, PRIMARY KEY(photoId, part), FOREIGN KEY(photoId) REFERENCES Photo(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
    }
}

internal val fromVersionTwo = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE ActiveCursor ADD COLUMN timerStartedAt TEXT")
        db.execSQL("ALTER TABLE ActiveCursor ADD COLUMN previousTimerStartedAt TEXT")
        migrateRestInterval(db)
    }
}

/** Older cursors kept only deadlines. Use the triggering set's timestamp where it still exists.
 * For partial clusters and deleted sets, recover the planned duration from their receipt. */
internal fun migrateRestInterval(db: SupportSQLiteDatabase) {
    db.query("""SELECT c.sessionId, w.plan, c.timerKind, c.endsAt, c.previousTimerKind, c.previousEndsAt
        FROM ActiveCursor c JOIN Workout w ON w.id = c.sessionId WHERE c.endsAt IS NOT NULL""").use { cursor ->
        if (!cursor.moveToFirst()) return
        val sessionId = cursor.getLong(0)
        val plan = cursor.getString(1).unpack<SessionPreview>()
        fun start(kind: String?, end: String?, offset: Int): String? {
            if (kind == null || end == null) return null
            return db.query("""SELECT r.token, s.loggedAt FROM LogReceipt r LEFT JOIN SetLog s
                ON s.sessionId=r.sessionId AND s.token=r.token AND s.status='DONE'
                WHERE r.sessionId=? ORDER BY r.rowid DESC LIMIT 1 OFFSET ?""", arrayOf<Any>(sessionId, offset)).use { row ->
                checkBackup(row.moveToFirst())
                if (!row.isNull(1)) return@use row.getString(1)
                val at = row.getString(0).unpack<SetPosition>()
                val duration = when {
                    kind == TimerKind.CLUSTER_INTRA.name -> EngineConfig.intraClusterSeconds
                    at.isWarmup -> EngineConfig.warmupRestSeconds
                    else -> plan.slots.single { it.order == at.slotOrder }.restSeconds
                }
                Instant.parse(end).minusSeconds(duration.toLong()).toString()
            }
        }
        db.execSQL("UPDATE ActiveCursor SET timerStartedAt=?, previousTimerStartedAt=? WHERE sessionId=?",
            arrayOf<Any?>(start(cursor.getString(2), cursor.getString(3), 0), start(cursor.getString(4), cursor.getString(5), 1), sessionId))
    }
}

internal val fromVersionThree = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE DeloadResponse (afterSessionId INTEGER NOT NULL PRIMARY KEY,
            cause TEXT NOT NULL, accepted INTEGER NOT NULL,
            FOREIGN KEY(afterSessionId) REFERENCES Workout(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
    }
}

internal val fromVersionFour = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE GoalRow (id INTEGER NOT NULL PRIMARY KEY, goal TEXT NOT NULL)")
        db.execSQL("""CREATE TABLE ProgressSettings (id INTEGER NOT NULL PRIMARY KEY, numbersVisible INTEGER,
            comparisonDays INTEGER NOT NULL, muscles TEXT NOT NULL, comparisonReminder INTEGER)""")
        db.execSQL("""CREATE TABLE MeasureRow (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            kind TEXT NOT NULL, value INTEGER NOT NULL, at TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE PhotoThumb (photoId INTEGER NOT NULL PRIMARY KEY, bytes BLOB NOT NULL,
            FOREIGN KEY(photoId) REFERENCES Photo(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
        upgradePhotoImages(db)
    }
}

internal val fromVersionSix = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE MusclePriority (muscle TEXT NOT NULL PRIMARY KEY, level INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE ExtraRow (sessionId INTEGER NOT NULL, slot TEXT NOT NULL, detail TEXT NOT NULL, easy INTEGER NOT NULL, at TEXT NOT NULL, PRIMARY KEY(sessionId, slot))")
    }
}
