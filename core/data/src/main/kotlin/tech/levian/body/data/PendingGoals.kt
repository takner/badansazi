package tech.levian.body.data

import java.time.Instant
import kotlinx.coroutines.flow.flowOf
import tech.levian.body.contract.*
import tech.levian.body.model.*

/** D2 supplies storage. Never acknowledge a write that has not been committed. */
internal object PendingGoals : GoalRepository, PhotoRepository, FocusRepository {
    override val goal = flowOf<Goal?>(null)
    override val report = flowOf<GoalReport?>(null)
    override val numbersVisible = flowOf(false)
    override fun measurements(kind: MeasureKind) = flowOf(emptyList<Measurement>())
    override suspend fun save(goal: GoalDraft, resetStart: Boolean) = SaveResult.UNAVAILABLE
    override suspend fun addMeasurement(kind: MeasureKind, value: Int, at: Instant) = SaveResult.UNAVAILABLE
    override suspend fun deleteMeasurement(id: Long) = SaveResult.UNAVAILABLE
    override suspend fun setNumbersVisible(visible: Boolean) = SaveResult.UNAVAILABLE

    override val photos = flowOf(emptyList<PhotoInfo>())
    override val comparison = flowOf<PhotoComparison?>(null)
    override val comparisonDays = flowOf(28)
    override suspend fun save(jpeg: ByteArray, pose: PhotoPose, sessionId: Long?) = SaveResult.UNAVAILABLE
    override suspend fun full(id: Long): ByteArray? = null
    override suspend fun thumbnail(id: Long): ByteArray? = null
    override suspend fun delete(id: Long) = SaveResult.UNAVAILABLE
    override suspend fun deleteAll() = SaveResult.UNAVAILABLE
    override suspend fun setComparisonDays(days: Int) = SaveResult.UNAVAILABLE

    override val focus = flowOf(emptySet<Muscle>())
    override suspend fun setFocus(muscles: Set<Muscle>) = SaveResult.UNAVAILABLE
}
