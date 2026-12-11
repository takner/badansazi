package tech.levian.body.data

import android.database.Cursor
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.InputStream
import java.io.OutputStream

/** Parent tables precede children. SQLite/Room bookkeeping never crosses the file boundary. */
internal val versionOneTables = listOf("ProfileRow", "ScreeningRow", "AnswerRow", "LimitRow", "EquipmentRow",
    "ExercisePain", "Workout", "ActiveCursor", "LogReceipt", "SetLog", "PainRow")
internal val versionTwoTables = versionOneTables + listOf("BackupLog", "Photo", "PhotoPart")
internal val versionFourTables = versionTwoTables + "DeloadResponse"
internal val versionFiveTables = versionFourTables + listOf("GoalRow", "ProgressSettings", "MeasureRow", "PhotoThumb")
internal val backupTables = versionFiveTables + listOf("PastSchedule", "FoodSettings", "FoodEdit", "MealEntry", "PauseRow", "ReminderRow", "MoveRow", "ReminderSent")
internal const val photoPartSize = 64 * 1024

private data class Column(val name: String, val type: String, val nullable: Boolean)
private fun SupportSQLiteDatabase.columns(table: String) = query("PRAGMA table_info(`$table`)").use { c ->
    buildList { while (c.moveToNext()) add(Column(c.getString(1), c.getString(2), c.getInt(3) == 0)) }
}

/** JSON array with a column-name header and one array per row. The Room schema owns names and types. */
internal fun writeTable(db: SupportSQLiteDatabase, table: String, output: OutputStream, empty: Boolean, log: BackupLog): Int {
    val writer = JsonWriter(output.writer(Charsets.UTF_8))
    var count = 0
    val query = if (table == "BackupLog") {
        db.query("SELECT 1 AS id, ? AS createdAt, ? AS includedPhotos, ? AS sessionCountAtBackup",
            arrayOf<Any>(log.createdAt, if (log.includedPhotos) 1 else 0, log.sessionCountAtBackup))
    } else db.query("SELECT * FROM `$table`" + if (empty) " WHERE 0" else "")
    query.use { rows ->
        writer.beginArray().beginArray()
        rows.columnNames.forEach(writer::value)
        writer.endArray()
        while (rows.moveToNext()) {
            writer.beginArray()
            for (i in 0 until rows.columnCount) when (rows.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> writer.nullValue()
                Cursor.FIELD_TYPE_INTEGER -> writer.value(rows.getLong(i))
                Cursor.FIELD_TYPE_BLOB -> writer.value(android.util.Base64.encodeToString(rows.getBlob(i), android.util.Base64.NO_WRAP))
                Cursor.FIELD_TYPE_STRING -> writer.value(rows.getString(i))
                else -> error("Unexpected column type in $table")
            }
            writer.endArray()
            count++
        }
        writer.endArray()
        writer.flush()
    }
    return count
}

internal fun readTable(db: SupportSQLiteDatabase, table: String, input: InputStream, version: Int): Int {
    val columns = db.columns(table).filterNot {
        version < 3 && table == "ActiveCursor" && it.name in setOf("timerStartedAt", "previousTimerStartedAt")
    }
    val names = columns.joinToString(",") { it.name }
    val insert = "INSERT INTO `$table` ($names) VALUES (" + columns.joinToString(",") { "?" } + ")"
    val reader = JsonReader(input.reader(Charsets.UTF_8))
    reader.beginArray()
    reader.beginArray()
    for (column in columns) checkBackup(reader.nextString() == column.name)
    reader.endArray()
    var count = 0
    db.compileStatement(insert).use { statement ->
        while (reader.hasNext()) {
            reader.beginArray()
            columns.forEachIndexed { i, column ->
                when (reader.peek()) {
                    JsonToken.NULL -> {
                        checkBackup(column.nullable)
                        reader.nextNull()
                        statement.bindNull(i + 1)
                    }
                    JsonToken.STRING -> {
                        if (column.type == "BLOB" && table == "PhotoThumb") {
                            val encoded = reader.nextString()
                            checkBackup(encoded.length <= photoPartSize * 2)
                            statement.bindBlob(i + 1, android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP))
                        } else {
                            checkBackup(column.type == "TEXT")
                            statement.bindString(i + 1, reader.nextString())
                        }
                    }
                    JsonToken.NUMBER -> {
                        checkBackup(column.type == "INTEGER")
                        statement.bindLong(i + 1, reader.nextString().toLong())
                    }
                    else -> throw InvalidBackup()
                }
            }
            reader.endArray()
            statement.executeInsert()
            count++
        }
        reader.endArray()
        checkBackup(reader.peek() == JsonToken.END_DOCUMENT)
    }
    return count
}

/** Both DBs have already been opened and validated by the current Room implementation. */
internal fun replaceTables(target: SupportSQLiteDatabase, staged: SupportSQLiteDatabase) {
    for (table in backupTables.asReversed()) target.execSQL("DELETE FROM `$table`")
    for (table in backupTables) staged.query("SELECT * FROM `$table`").use { rows ->
        val placeholders = rows.columnNames.joinToString(",") { "?" }
        target.compileStatement("INSERT INTO `$table` VALUES ($placeholders)").use { statement ->
            while (rows.moveToNext()) {
                for (i in 0 until rows.columnCount) when (rows.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> statement.bindNull(i + 1)
                    Cursor.FIELD_TYPE_INTEGER -> statement.bindLong(i + 1, rows.getLong(i))
                    Cursor.FIELD_TYPE_STRING -> statement.bindString(i + 1, rows.getString(i))
                    Cursor.FIELD_TYPE_BLOB -> statement.bindBlob(i + 1, rows.getBlob(i))
                    else -> error("Unexpected column type in $table")
                }
                statement.executeInsert()
            }
        }
    }
}
