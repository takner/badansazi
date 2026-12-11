package tech.levian.body.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.levian.body.contract.PhotoRepository
import tech.levian.body.engine.EngineConfig
import tech.levian.body.model.*

internal class RoomPhotos(private val store: GymStore) : PhotoRepository {
    private val dao = store.progress
    private val decoder = Mutex()
    private fun list() = dao.photos().map {
        PhotoInfo(it.id, PhotoPose.valueOf(it.pose), Instant.parse(it.takenAt), it.sessionId)
    }.sortedByDescending { it.takenAt }

    override val photos = store.observe("Photo", read = ::list)
    override val comparisonDays = store.observe("ProgressSettings") { store.settings().comparisonDays }
    private fun reminderEnabled() = store.settings().comparisonReminder ?: (dao.eatingDisorderAnswer() == HealthAnswer.NO)
    override val comparisonReminderEnabled = store.observe("ProgressSettings", "AnswerRow", read = ::reminderEnabled)
    override val comparison = store.observe("Photo", "ProgressSettings", "AnswerRow", daily = true) {
        val settings = store.settings()
        if (!reminderEnabled()) return@observe null
        val records = list()
        val today = LocalDate.now(store.clock)
        val days = Duration.ofDays(settings.comparisonDays.toLong())
        records.takeWhile { it.takenAt.atZone(store.clock.zone).toLocalDate() == today }.firstNotNullOfOrNull { later ->
            val cutoff = later.takenAt.minus(days)
            records.firstOrNull { it.pose == later.pose && it.takenAt <= cutoff }?.let { PhotoComparison(it, later) }
        }
    }

    override suspend fun save(jpeg: ByteArray, pose: PhotoPose, sessionId: Long?) = decoder.withLock {
        val images = try {
            withContext(Dispatchers.Default) { PhotoCodec.prepare(jpeg) }
        } catch (_: java.io.IOException) { return@withLock SaveResult.UNAVAILABLE } ?: return@withLock SaveResult.INVALID_INPUT
        store.saveProgress {
            if (sessionId != null && !dao.sessionExists(sessionId)) return@saveProgress SaveResult.NOT_FOUND
            val id = UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE
            dao.insert(Photo(id, store.clock.instant().toString(), pose.name, "$id.jpg", sessionId))
            store.db.openHelper.writableDatabase.writeImages(id, images)
            SaveResult.SAVED
        }
    }

    override suspend fun full(id: Long) = store.transaction {
        store.db.openHelper.readableDatabase.photoBytes(id)
    }
    override suspend fun thumbnail(id: Long) = store.transaction { dao.thumb(id) }
    override suspend fun delete(id: Long) = store.saveProgress {
        if (dao.deletePhoto(id) == 0) SaveResult.NOT_FOUND else SaveResult.SAVED
    }
    override suspend fun deleteAll() = store.saveProgress {
        dao.clearPhotos()
        SaveResult.SAVED
    }
    override suspend fun setComparisonReminderEnabled(enabled: Boolean) = store.saveProgress {
        dao.put(store.settings().copy(comparisonReminder = enabled))
        SaveResult.SAVED
    }
    override suspend fun setComparisonDays(days: Int) = store.saveProgress {
        if (days !in EngineConfig.comparisonDayRange) return@saveProgress SaveResult.INVALID_INPUT
        dao.put(store.settings().copy(comparisonDays = days))
        SaveResult.SAVED
    }
}
