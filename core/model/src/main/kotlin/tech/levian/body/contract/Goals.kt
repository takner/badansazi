package tech.levian.body.contract

import java.time.Instant
import kotlinx.coroutines.flow.Flow
import tech.levian.body.model.*

interface GoalRepository {
    val goal: Flow<Goal?>
    val report: Flow<GoalReport?>
    /** Current cluster slots after applying the owner's health, pain and equipment filters. */
    val availableKeyLifts: Flow<List<LiftSeries>> get() = kotlinx.coroutines.flow.flowOf(emptyList())
    val numbersVisible: Flow<Boolean>
    /** Existing baselines are kept unless the owner explicitly confirmed resetStart. */
    suspend fun save(goal: GoalDraft, resetStart: Boolean): SaveResult
    fun measurements(kind: MeasureKind): Flow<List<Measurement>>
    suspend fun addMeasurement(kind: MeasureKind, value: Int, at: Instant): SaveResult
    suspend fun deleteMeasurement(id: Long): SaveResult
    suspend fun setNumbersVisible(visible: Boolean): SaveResult
}

interface PhotoRepository {
    val photos: Flow<List<PhotoInfo>>
    val comparison: Flow<PhotoComparison?>
    val comparisonReminderEnabled: Flow<Boolean>
    val comparisonDays: Flow<Int>
    suspend fun save(jpeg: ByteArray, pose: PhotoPose, sessionId: Long?): SaveResult
    suspend fun full(id: Long): ByteArray?
    suspend fun thumbnail(id: Long): ByteArray?
    suspend fun delete(id: Long): SaveResult
    suspend fun deleteAll(): SaveResult
    /** An explicit choice independent of the goal number preference. */
    suspend fun setComparisonReminderEnabled(enabled: Boolean): SaveResult = SaveResult.UNAVAILABLE
    suspend fun setComparisonDays(days: Int): SaveResult
}

interface FocusRepository {
    val focus: Flow<Set<Muscle>>
    suspend fun setFocus(muscles: Set<Muscle>): SaveResult
}
