package tech.levian.body.data

import android.content.Context
import androidx.room.*

@Database(entities = [ProfileRow::class, ScreeningRow::class, AnswerRow::class, LimitRow::class, EquipmentRow::class, ExercisePain::class,
    Workout::class, ActiveCursor::class, LogReceipt::class, SetLog::class, PainRow::class, BackupLog::class, Photo::class, PhotoPart::class, PhotoThumb::class, GoalRow::class, MeasureRow::class, ProgressSettings::class, DeloadResponse::class,
    PastSchedule::class, FoodSettings::class, FoodEdit::class, MealEntry::class, PauseRow::class, ReminderRow::class, MoveRow::class, ReminderSent::class, MusclePriority::class, ExtraRow::class], version = GYM_VERSION, exportSchema = true)
internal abstract class GymDatabase : RoomDatabase() {
    abstract fun progress(): ProgressDao
    abstract fun days(): DayDao
    abstract fun gym(): GymDao
    companion object {
        fun open(context: Context, name: String = "gym.db") =
            Room.databaseBuilder(context.applicationContext, GymDatabase::class.java, name)
                .setJournalMode(JournalMode.TRUNCATE)
                .addCallback(object : Callback() {
                    override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        // A committed delete must not leave old image pages in a WAL or rollback journal.
                        db.query("PRAGMA journal_mode=TRUNCATE").use { check(it.moveToFirst() && it.getString(0).equals("truncate", true)) }
                        db.query("PRAGMA secure_delete=ON").use { check(it.moveToFirst() && it.getInt(0) == 1) }
                    }
                }).addMigrations(fromVersionOne, fromVersionTwo, fromVersionThree, fromVersionFour, fromVersionFive, fromVersionSix).build()
    }
}
