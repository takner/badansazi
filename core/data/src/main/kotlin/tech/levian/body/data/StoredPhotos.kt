package tech.levian.body.data

import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.levian.body.model.PhotoPose
import tech.levian.body.model.SaveResult

internal fun SupportSQLiteDatabase.photoBytes(id: Long): ByteArray? {
    val out = ByteArrayOutputStream()
    query("SELECT bytes FROM PhotoPart WHERE photoId=? ORDER BY part", arrayOf(id)).use { rows ->
        while (rows.moveToNext()) {
            val chunk = rows.getBlob(0)
            checkBackup(chunk.size in 1..photoPartSize && out.size() <= PhotoCodec.maxInputBytes - chunk.size)
            out.write(chunk)
        }
    }
    return out.takeIf { it.size() > 0 }?.toByteArray()
}

internal fun SupportSQLiteDatabase.writeImages(id: Long, images: PhotoImages) {
    for (offset in images.full.indices step photoPartSize) {
        val part = images.full.copyOfRange(offset, minOf(images.full.size, offset + photoPartSize))
        execSQL("INSERT INTO PhotoPart VALUES (?,?,?)", arrayOf(id, offset / photoPartSize, part))
    }
    execSQL("INSERT INTO PhotoThumb VALUES (?,?)", arrayOf(id, images.thumb))
}

/** Upgrade old JPEG payloads while the migration or staged import transaction is still open. */
internal fun upgradePhotoImages(db: SupportSQLiteDatabase) {
    val ids = db.query("SELECT id FROM Photo").use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
    if (ids.isEmpty()) return
    db.query("PRAGMA secure_delete=ON").use { check(it.moveToFirst() && it.getInt(0) == 1) }
    for (id in ids) {
        val images = db.photoBytes(id)?.let(PhotoCodec::prepare) ?: throw InvalidBackup()
        db.execSQL("DELETE FROM PhotoPart WHERE photoId=?", arrayOf(id))
        db.writeImages(id, images)
        db.execSQL("UPDATE Photo SET file=? WHERE id=?", arrayOf<Any>("$id.jpg", id))
    }
}

internal fun GymStore.validateImage(id: Long) {
    val sql = db.openHelper.writableDatabase
    checkBackup(PhotoCodec.isStoredJpeg(sql.photoBytes(id), PhotoCodec.maxEdge))
    checkBackup(PhotoCodec.isStoredJpeg(progress.thumb(id), PhotoCodec.thumbEdge))
}

internal suspend fun GymStore.savePhoto(jpeg: ByteArray, pose: PhotoPose, sessionId: Long?): SaveResult {
    val dao = progress
    val images = try {
        withContext(Dispatchers.Default) { PhotoCodec.prepare(jpeg) }
    } catch (_: java.io.IOException) { return SaveResult.UNAVAILABLE } ?: return SaveResult.INVALID_INPUT
    return saveProgress {
        if (sessionId != null && !dao.sessionExists(sessionId)) return@saveProgress SaveResult.NOT_FOUND
        val id = UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE
        dao.insert(Photo(id, clock.instant().toString(), pose.name, "$id.jpg", sessionId))
        db.openHelper.writableDatabase.writeImages(id, images)
        SaveResult.SAVED
    }
}
