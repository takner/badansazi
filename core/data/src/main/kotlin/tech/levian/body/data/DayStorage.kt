package tech.levian.body.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate
import tech.levian.body.model.*
import tech.levian.body.engine.ReminderReceipt

@Entity internal data class PastSchedule(@PrimaryKey val firstDay: String, val schedule: String)
@Entity internal data class FoodSettings(@PrimaryKey val id: Int = 1, val profile: String)
@Entity internal data class FoodEdit(@PrimaryKey val date: String, val profile: String, val chosen: Boolean,
    val dishes: String)
@Entity internal data class MealEntry(@PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String,
    val meal: Int, val dishId: String?, val dishName: String?, val note: String?) {
    fun model() = MealLog(id, LocalDate.parse(date), meal, dishId, dishName, note)
}
@Entity internal data class PauseRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val kind: PauseKind,
    val firstDay: String, val lastDay: String) {
    fun model() = Pause(id, PauseDraft(kind, LocalDate.parse(firstDay), LocalDate.parse(lastDay)))
}
@Entity internal data class ReminderRow(@PrimaryKey val id: Int = 1, val settings: String)
@Entity internal data class MoveRow(@PrimaryKey val week: String, val date: String, val completedCount: Int)
/** The key of a delayed MISSED receipt includes its original date. Plain keys from schema 6
 * denote same-day deliveries. The date column always counts against the actual delivery day's cap. */
@Entity(primaryKeys = ["date", "kind"]) internal data class ReminderSent(val date: String, val kind: String) {
    fun receipt(): ReminderReceipt {
        val delivered = LocalDate.parse(date)
        val type = ReminderKind.valueOf(kind.substringBefore('/'))
        val missed = when {
            '/' in kind -> LocalDate.parse(kind.substringAfter('/'))
            type == ReminderKind.MISSED -> delivered
            else -> null
        }
        return ReminderReceipt(delivered, type, missed)
    }
    companion object {
        fun of(date: LocalDate, kind: ReminderKind, missedOn: LocalDate?) = ReminderSent(date.toString(),
            if (kind == ReminderKind.MISSED && missedOn != date) "${kind.name}/${requireNotNull(missedOn)}" else kind.name)
    }
}

@Dao internal interface DayDao {
    @Query("SELECT * FROM PastSchedule ORDER BY firstDay") fun pastSchedules(): List<PastSchedule>
    @Upsert fun put(row: PastSchedule)
    @Query("SELECT * FROM FoodSettings WHERE id=1") fun food(): FoodSettings?
    @Upsert fun put(row: FoodSettings)
    @Query("SELECT * FROM FoodEdit WHERE date=:date") fun edit(date: String): FoodEdit?
    @Query("DELETE FROM FoodEdit") fun clearEdits()
    @Upsert fun put(row: FoodEdit)
    @Query("SELECT * FROM MealEntry WHERE date>=:from ORDER BY date DESC, id DESC") fun meals(from: String): List<MealEntry>
    @Insert fun insert(row: MealEntry)
    @Query("DELETE FROM MealEntry WHERE id=:id") fun deleteMeal(id: Long): Int
    @Query("SELECT * FROM PauseRow ORDER BY firstDay,id") fun pauses(): List<PauseRow>
    @Upsert fun put(row: PauseRow)
    @Query("SELECT * FROM ReminderRow WHERE id=1") fun reminders(): ReminderRow?
    @Upsert fun put(row: ReminderRow)
    @Query("SELECT * FROM MoveRow WHERE week=:week") fun move(week: String): MoveRow?
    @Upsert fun put(row: MoveRow)
    @Query("SELECT * FROM ReminderSent WHERE date>=:from") fun sent(from: String): List<ReminderSent>
    @Insert fun insert(row: ReminderSent)
}

internal val fromVersionFive = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE PastSchedule (firstDay TEXT PRIMARY KEY NOT NULL, schedule TEXT NOT NULL)")
        db.execSQL("CREATE TABLE FoodSettings (id INTEGER PRIMARY KEY NOT NULL, profile TEXT NOT NULL)")
        db.execSQL("CREATE TABLE FoodEdit (date TEXT PRIMARY KEY NOT NULL, profile TEXT NOT NULL, chosen INTEGER NOT NULL, dishes TEXT NOT NULL)")
        db.execSQL("CREATE TABLE MealEntry (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, meal INTEGER NOT NULL, dishId TEXT, dishName TEXT, note TEXT)")
        db.execSQL("CREATE TABLE PauseRow (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, kind TEXT NOT NULL, firstDay TEXT NOT NULL, lastDay TEXT NOT NULL)")
        db.execSQL("CREATE TABLE ReminderRow (id INTEGER PRIMARY KEY NOT NULL, settings TEXT NOT NULL)")
        db.execSQL("CREATE TABLE MoveRow (week TEXT PRIMARY KEY NOT NULL, date TEXT NOT NULL, completedCount INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE ReminderSent (date TEXT NOT NULL, kind TEXT NOT NULL, PRIMARY KEY(date,kind))")
    }
}
