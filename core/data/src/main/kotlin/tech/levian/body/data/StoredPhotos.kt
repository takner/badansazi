package tech.levian.body.data

import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.ByteArrayOutputStream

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
