package tech.levian.body.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import tech.levian.body.model.*

internal val storage = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}
internal inline fun <reified T> T.pack() = storage.encodeToString(this)
internal inline fun <reified T> String.unpack(): T = storage.decodeFromString(this)

@Entity
internal data class ProfileRow(
    @PrimaryKey val id: Int = 1, val disclaimer: String? = null, val profile: String? = null,
    val dumbbellMode: DumbbellEntryMode? = null, val trainingStyle: String? = null, val schedule: String? = null,
)

@Entity
internal data class ScreeningRow(@PrimaryKey val id: Int = 1, val clearanceDate: String?, val assessed: Boolean)
@Entity
internal data class AnswerRow(@PrimaryKey val question: String, val answer: HealthAnswer, val updatedAt: String)
@Entity
internal data class LimitRow(@PrimaryKey val specialist: Boolean, val tags: String, val noteFa: String?, val setAt: String)
@Entity
internal data class EquipmentRow(@PrimaryKey val id: String, val item: String)
@Entity
internal data class ExercisePain(@PrimaryKey val exerciseId: String, val status: String, val lastEvent: String?)

@Entity
internal data class Workout(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val startedAt: String, val endedAt: String? = null,
    val type: SessionType, val variant: SessionVariant, val status: SessionStatus = SessionStatus.ACTIVE, val plan: String, val plannedWorkSets: Int,
    val unfinishedCluster: String? = null,
)

@Entity(indices = [Index("sessionId", unique = true)], foreignKeys = [ForeignKey(entity = Workout::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)])
internal data class ActiveCursor(
    @PrimaryKey val id: Int = 1, val sessionId: Long, val position: String?,
    val pendingReps: String? = null, val pendingLoad: Int? = null, val awaitingPain: Boolean = false,
    val timerKind: TimerKind? = null, val endsAt: String? = null,
    val undoToken: String? = null, val previousTimerKind: TimerKind? = null, val previousEndsAt: String? = null,
    val previousPendingReps: String? = null, val previousPendingLoad: Int? = null,
    val timerStartedAt: String? = null, val previousTimerStartedAt: String? = null,
)

@Entity(primaryKeys = ["sessionId", "token"], foreignKeys = [ForeignKey(entity = Workout::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)])
internal data class LogReceipt(val sessionId: Long, val token: String)

@Entity(indices = [Index("sessionId"), Index("exerciseId")], foreignKeys = [ForeignKey(entity = Workout::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)])
internal data class SetLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val sessionId: Long, val token: String,
    val exerciseId: String, val equipmentId: String, val loadType: LoadType, val loadGrams: Int?,
    val reps: String, val rating: SetRating?, val estimatedRir: Int?, val status: SetStatus, val loggedAt: String,
    val suggestedLoadGrams: Int? = null, val suggestedReps: Int? = null, val reasonCode: ReasonCode? = null,
) {
    fun record() = SetRecord(id, token.unpack(), exerciseId, equipmentId, loadType, loadGrams, reps.unpack(),
        rating, estimatedRir, status, java.time.Instant.parse(loggedAt))
}

@Entity(indices = [Index("sessionId")], foreignKeys = [ForeignKey(entity = Workout::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)])
internal data class PainRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val sessionId: Long, val token: String,
    val exerciseId: String, val area: BodyArea, val noteFa: String?, val createdAt: String,
) {
    fun event() = PainEvent(token.unpack(), exerciseId, area, noteFa, java.time.Instant.parse(createdAt))
}

@Entity(foreignKeys = [ForeignKey(entity = Workout::class, parentColumns = ["id"],
    childColumns = ["afterSessionId"], onDelete = ForeignKey.CASCADE)])
internal data class DeloadResponse(@PrimaryKey val afterSessionId: Long, val cause: DeloadCause, val accepted: Boolean)

internal data class VisitRow(val endedAt: String, val status: SessionStatus)

@Dao
internal interface GymDao {
    @Insert fun insert(row: DeloadResponse)
    @Query("SELECT * FROM DeloadResponse ORDER BY afterSessionId DESC LIMIT 1") fun latestDeloadResponse(): DeloadResponse?
    @Query("SELECT * FROM Workout WHERE status='COMPLETED' ORDER BY id DESC") fun completed(): List<Workout>
    @Query("SELECT EXISTS(SELECT 1 FROM Workout WHERE julianday(endedAt)>=julianday(:start) AND julianday(endedAt)<julianday(:end))")
    fun trainedBetween(start: String, end: String): Boolean
    @Query("SELECT COUNT(*) FROM Workout WHERE endedAt IS NOT NULL") fun closedCount(): Int
    @Query("SELECT * FROM BackupLog WHERE id=1") fun backupLog(): BackupLog?
    @Upsert fun put(log: BackupLog)
    @Query("SELECT * FROM ProfileRow WHERE id=1") fun profile(): ProfileRow?
    @Upsert fun put(row: ProfileRow)
    @Query("SELECT * FROM ScreeningRow WHERE id=1") fun screening(): ScreeningRow?
    @Upsert fun put(row: ScreeningRow)
    @Query("SELECT * FROM AnswerRow") fun answers(): List<AnswerRow>
    @Upsert fun put(row: AnswerRow)
    @Query("DELETE FROM AnswerRow WHERE question=:question") fun deleteAnswer(question: String)
    @Query("SELECT * FROM LimitRow ORDER BY specialist") fun limits(): List<LimitRow>
    @Upsert fun put(row: LimitRow)
    @Query("SELECT * FROM EquipmentRow ORDER BY id") fun gear(): List<EquipmentRow>
    @Upsert fun put(row: EquipmentRow)
    @Query("DELETE FROM EquipmentRow") fun clearGear()
    @Query("SELECT * FROM ExercisePain") fun painStates(): List<ExercisePain>
    @Upsert fun put(row: ExercisePain)
    @Insert fun insert(row: Workout): Long
    @Update fun update(row: Workout)
    @Query("SELECT * FROM Workout WHERE id=:id") fun workout(id: Long): Workout
    @Query("SELECT endedAt,status FROM Workout WHERE endedAt IS NOT NULL ORDER BY id") fun visits(): List<VisitRow>
    @Query("SELECT * FROM Workout WHERE endedAt IS NOT NULL ORDER BY id DESC") fun closed(): List<Workout>
    @Query("SELECT endedAt FROM Workout WHERE endedAt IS NOT NULL ORDER BY julianday(endedAt) DESC, id DESC LIMIT 1")
    fun lastClosedAt(): String?
    @Query("SELECT * FROM Workout WHERE endedAt IS NOT NULL AND julianday(endedAt) >= julianday(:since) ORDER BY id")
    fun closedSince(since: String): List<Workout>
    @Query("SELECT type FROM Workout WHERE status='COMPLETED' ORDER BY id DESC LIMIT 1") fun lastCompleted(): SessionType?
    @Query("SELECT * FROM ActiveCursor WHERE id=1") fun cursor(): ActiveCursor?
    @Query("SELECT * FROM ActiveCursor WHERE id=1") fun watchCursor(): Flow<ActiveCursor?>
    @Insert fun insert(row: ActiveCursor)
    @Update fun update(row: ActiveCursor)
    @Query("DELETE FROM ActiveCursor") fun clearCursor()
    @Query("SELECT EXISTS(SELECT 1 FROM LogReceipt WHERE sessionId=:id AND token=:token)") fun logged(id: Long, token: String): Boolean
    @Insert fun put(row: LogReceipt)
    @Query("DELETE FROM LogReceipt WHERE sessionId=:id AND token=:token") fun forget(id: Long, token: String)
    @Query("SELECT * FROM SetLog WHERE status='DONE' AND julianday(loggedAt)>=julianday(:since)") fun workingSetsSince(since: String): List<SetLog>
    @Insert fun insert(row: SetLog)
    @Update fun update(row: SetLog)
    @Query("DELETE FROM SetLog WHERE id=:id") fun deleteSet(id: Long)
    @Query("DELETE FROM SetLog WHERE sessionId=:id AND token=:token AND status='DONE'") fun undoSet(id: Long, token: String)
    @Query("SELECT * FROM SetLog WHERE sessionId=:id ORDER BY id") fun sets(id: Long): List<SetLog>
    @Query("SELECT * FROM SetLog WHERE id=:id") fun record(id: Long): SetLog?
    @Query("SELECT * FROM SetLog WHERE exerciseId=:exercise ORDER BY id DESC") fun exerciseLogs(exercise: String): Flow<List<SetLog>>
    @Query("SELECT SetLog.* FROM SetLog JOIN Workout ON Workout.id=SetLog.sessionId WHERE exerciseId=:exercise AND endedAt IS NOT NULL")
    fun closedExerciseSets(exercise: String): List<SetLog>
    @Query("""SELECT * FROM Workout WHERE endedAt IS NOT NULL AND
        (id IN (SELECT sessionId FROM SetLog WHERE exerciseId=:exercise)
         OR id IN (SELECT sessionId FROM PainRow WHERE exerciseId=:exercise))""")
    fun closedExerciseWorkouts(exercise: String): List<Workout>
    @Query("SELECT * FROM PainRow WHERE exerciseId=:exercise")
    fun exercisePain(exercise: String): List<PainRow>
    @Insert fun insert(row: PainRow)
    @Query("SELECT * FROM PainRow WHERE sessionId=:id ORDER BY id") fun pain(id: Long): List<PainRow>
}

@Database(entities = [ProfileRow::class, ScreeningRow::class, AnswerRow::class, LimitRow::class, EquipmentRow::class, ExercisePain::class,
    Workout::class, ActiveCursor::class, LogReceipt::class, SetLog::class, PainRow::class, BackupLog::class, Photo::class, PhotoPart::class, PhotoThumb::class, GoalRow::class, MeasureRow::class, ProgressSettings::class, DeloadResponse::class,
    PastSchedule::class, FoodSettings::class, FoodEdit::class, MealEntry::class, PauseRow::class, ReminderRow::class, MoveRow::class, ReminderSent::class], version = GYM_VERSION, exportSchema = true)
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
                }).addMigrations(fromVersionOne, fromVersionTwo, fromVersionThree, fromVersionFour, fromVersionFive).build()
    }
}
