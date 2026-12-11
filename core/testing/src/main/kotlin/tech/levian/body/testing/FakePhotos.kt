package tech.levian.body.testing

import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.flow.*
import tech.levian.body.contract.FocusRepository
import tech.levian.body.contract.PhotoRepository
import tech.levian.body.model.*

/** The failure fixture rejects the first valid write, then allows a retry. */
internal class FixtureWrites(scenario: FakeScenario) {
    private var failNext = scenario == FakeScenario.PROGRESS_SAVE_FAILURE || scenario == FakeScenario.SAVE_FAILURE
    @Synchronized fun commit(action: () -> SaveResult): SaveResult {
        if (failNext) {
            failNext = false
            return SaveResult.UNAVAILABLE
        }
        return action()
    }
}

internal class FakeFocus(scenario: FakeScenario) : FocusRepository {
    private val writes = FixtureWrites(scenario)
    override val focus = MutableStateFlow(emptySet<Muscle>())
    override suspend fun setFocus(muscles: Set<Muscle>) = writes.commit {
        if (muscles.size > 2) return@commit SaveResult.INVALID_INPUT
        focus.value = muscles.toSet()
        SaveResult.SAVED
    }
}

internal class FakePhotos(private val clock: Clock, scenario: FakeScenario, visible: Flow<Boolean>) : PhotoRepository {
    private val writes = FixtureWrites(scenario)
    private val now = clock.instant()
    override val photos = MutableStateFlow(when (scenario) {
        FakeScenario.FIRST_PHOTO -> listOf(PhotoInfo(1, PhotoPose.FRONT, now, null))
        FakeScenario.DUE_COMPARISON -> listOf(
            PhotoInfo(4, PhotoPose.FRONT, now, null),
            PhotoInfo(3, PhotoPose.SIDE, now.minus(Duration.ofDays(14)), null),
            PhotoInfo(2, PhotoPose.FRONT, now.minus(Duration.ofDays(28)), null),
            PhotoInfo(1, PhotoPose.FRONT, now.minus(Duration.ofDays(42)), null),
        )
        else -> emptyList()
    })
    private var nextId = (photos.value.maxOfOrNull { it.id } ?: 0) + 1
    override val comparisonDays = MutableStateFlow(28)
    private val reminder = MutableStateFlow<Boolean?>(null)
    override val comparisonReminderEnabled = combine(reminder, visible) { choice, default -> choice ?: default }
    override val comparison = combine(photos, comparisonDays, comparisonReminderEnabled) { records, days, show ->
        if (!show) return@combine null
        val today = clock.instant().atZone(clock.zone).toLocalDate()
        records.filter { it.takenAt.atZone(clock.zone).toLocalDate() == today }.firstNotNullOfOrNull { later ->
            val cutoff = later.takenAt.minus(Duration.ofDays(days.toLong()))
            records.firstOrNull { it.pose == later.pose && it.takenAt <= cutoff }?.let { PhotoComparison(it, later) }
        }
    }
    override suspend fun save(jpeg: ByteArray, pose: PhotoPose, sessionId: Long?) = writes.commit {
        if (jpeg.isEmpty()) return@commit SaveResult.INVALID_INPUT
        // Never retain camera input in the debug fixture, even if the caller supplied a real photo.
        photos.value = (listOf(PhotoInfo(nextId++, pose, clock.instant(), sessionId)) + photos.value)
            .sortedByDescending { it.takenAt }
        SaveResult.SAVED
    }
    private fun image(id: Long, size: String): ByteArray? {
        val pose = photos.value.singleOrNull { it.id == id }?.pose ?: return null
        return requireNotNull(javaClass.getResourceAsStream("/silhouettes/${pose.name.lowercase()}-$size.jpg"))
            .use { it.readBytes() }
    }
    override suspend fun full(id: Long) = image(id, "full")
    override suspend fun thumbnail(id: Long) = image(id, "thumb")
    override suspend fun delete(id: Long) = writes.commit {
        if (photos.value.none { it.id == id }) return@commit SaveResult.NOT_FOUND
        photos.value = photos.value.filterNot { it.id == id }
        SaveResult.SAVED
    }
    override suspend fun deleteAll() = writes.commit {
        photos.value = emptyList()
        SaveResult.SAVED
    }
    override suspend fun setComparisonReminderEnabled(enabled: Boolean) = writes.commit {
        reminder.value = enabled
        SaveResult.SAVED
    }
    override suspend fun setComparisonDays(days: Int) = writes.commit {
        if (days !in 14..42) return@commit SaveResult.INVALID_INPUT
        comparisonDays.value = days
        SaveResult.SAVED
    }
}
