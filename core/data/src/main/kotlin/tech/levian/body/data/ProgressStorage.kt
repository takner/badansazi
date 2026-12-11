package tech.levian.body.data

import androidx.room.*
import tech.levian.body.engine.EngineConfig
import tech.levian.body.model.*

@Entity
internal data class GoalRow(@PrimaryKey val id: Int = 1, val goal: String)

@Entity
internal data class ProgressSettings(@PrimaryKey val id: Int = 1, val numbersVisible: Boolean? = null,
    val comparisonDays: Int = EngineConfig.comparisonDays, val muscles: String = "[]", val comparisonReminder: Boolean? = null)

@Entity
internal data class MeasureRow(@PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: MeasureKind, val value: Int, val at: String) {
    fun measurement() = Measurement(id, kind, value, java.time.Instant.parse(at))
}

@Entity(foreignKeys = [ForeignKey(entity = Photo::class, parentColumns = ["id"], childColumns = ["photoId"],
    onDelete = ForeignKey.CASCADE)])
internal class PhotoThumb(@PrimaryKey val photoId: Long, val bytes: ByteArray)

@Dao
internal interface ProgressDao {
    @Query("SELECT answer FROM AnswerRow WHERE question='EATING_DISORDER'") fun eatingDisorderAnswer(): HealthAnswer?
    @Query("SELECT * FROM GoalRow WHERE id=1") fun goal(): GoalRow?
    @Upsert fun put(row: GoalRow)
    @Query("SELECT * FROM ProgressSettings WHERE id=1") fun settings(): ProgressSettings?
    @Upsert fun put(row: ProgressSettings)
    @Query("SELECT * FROM MeasureRow ORDER BY id DESC") fun measurements(): List<MeasureRow>
    @Insert fun insert(row: MeasureRow)
    @Query("DELETE FROM MeasureRow WHERE id=:id") fun deleteMeasurement(id: Long): Int
    @Query("SELECT * FROM Photo ORDER BY id DESC") fun photos(): List<Photo>
    @Query("SELECT EXISTS(SELECT 1 FROM Workout WHERE id=:id)") fun sessionExists(id: Long): Boolean
    @Insert fun insert(row: Photo)
    @Query("SELECT bytes FROM PhotoThumb WHERE photoId=:id") fun thumb(id: Long): ByteArray?
    @Query("DELETE FROM Photo WHERE id=:id") fun deletePhoto(id: Long): Int
    @Query("DELETE FROM Photo") fun clearPhotos()
}
internal val GymStore.progress get() = db.progress()
internal fun GymStore.settings() = progress.settings() ?: ProgressSettings()
internal fun GymStore.showNumbers() = settings().numbersVisible ?:
    (progress.eatingDisorderAnswer() == HealthAnswer.NO)
