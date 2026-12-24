package tech.levian.body.data

// Staging only. Photo IDs may exceed Number.MAX_SAFE_INTEGER, so import assigns temporary keys.
internal fun GymDatabase.photoBytes(id: Long) = images[id]
internal fun upgradePhotoImages(db: GymDatabase): Nothing = error("Android migration only")

internal object PhotoCodec {
    const val maxEdge = StoredJpeg.maxEdge
    const val thumbEdge = StoredJpeg.thumbEdge

    fun isStoredJpeg(bytes: ByteArray?, edge: Int) = StoredJpeg.valid(bytes) { bounds(it, edge) }

    fun bounds(bytes: ByteArray, edge: Int): Boolean {
        fun at(i: Int) = bytes[i].toInt() and 255
        fun word(i: Int) = 256 * at(i) + at(i + 1)
        if (bytes.size < 4 || word(0) != 0xffd8 || word(bytes.size - 2) != 0xffd9) return false
        var i = 2
        while (i + 4 <= bytes.size && at(i) == 255) {
            val length = word(i + 2)
            if (length < 2 || i + 2 + length > bytes.size) return false
            if (at(i + 1) in 0xc0..0xc2)
                return length >= 8 && word(i + 5) in 1..edge && word(i + 7) in 1..edge
            i += length + 2
        }
        return false
    }
}

internal fun GymStore.validateImage(id: Long) {
    val bytes = db.images.getValue(id)
    if (db.legacyImages) {
        checkBackup(PhotoCodec.bounds(bytes, 65535))
    } else {
        checkBackup(PhotoCodec.isStoredJpeg(bytes, PhotoCodec.maxEdge))
        checkBackup(PhotoCodec.isStoredJpeg(progress.thumb(id), PhotoCodec.thumbEdge))
    }
}

// Browser repositories expose no photo creation.
internal suspend fun GymStore.savePhoto(jpeg: ByteArray, pose: tech.levian.body.model.PhotoPose, sessionId: Long?) =
    tech.levian.body.model.SaveResult.UNAVAILABLE
