package tech.levian.body.data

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

internal const val GYM_VERSION = 3
internal val fromVersionOne = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE BackupLog (id INTEGER NOT NULL PRIMARY KEY, createdAt TEXT NOT NULL, includedPhotos INTEGER NOT NULL, sessionCountAtBackup INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE Photo (id INTEGER NOT NULL PRIMARY KEY, takenAt TEXT NOT NULL, pose TEXT NOT NULL, file TEXT NOT NULL, sessionId INTEGER)")
        db.execSQL("CREATE TABLE PhotoPart (photoId INTEGER NOT NULL, part INTEGER NOT NULL, bytes BLOB NOT NULL, PRIMARY KEY(photoId, part), FOREIGN KEY(photoId) REFERENCES Photo(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
    }
}

internal val fromVersionTwo = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE DeloadResponse (afterSessionId INTEGER NOT NULL PRIMARY KEY,
            cause TEXT NOT NULL, accepted INTEGER NOT NULL,
            FOREIGN KEY(afterSessionId) REFERENCES Workout(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
    }
}
