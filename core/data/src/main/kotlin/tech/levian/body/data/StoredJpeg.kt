package tech.levian.body.data

internal object StoredJpeg {
    const val maxInputBytes = 24 * 1024 * 1024
    const val maxEdge = 1600
    const val thumbEdge = 240

    /** Accept only the bounded, single-scan JPEG representation emitted by encode. */
    fun valid(bytes: ByteArray?, boundsValid: (ByteArray) -> Boolean): Boolean {
        if (bytes == null || bytes.size < 4) return false
        fun at(index: Int) = bytes[index].toInt() and 255
        if (at(0) != 255 || at(1) != 0xd8) return false
        var pos = 2
        while (pos <= bytes.size - 4) {
            if (at(pos) != 255) return false
            val marker = at(pos + 1)
            if (marker !in setOf(0xc0, 0xc4, 0xdb, 0xdd, 0xda)) return false
            val length = (at(pos + 2) shl 8) + at(pos + 3)
            if (length < 2 || length > bytes.size - pos - 2) return false
            pos += length + 2
            if (marker != 0xda) continue
            while (pos < bytes.size - 1) {
                if (at(pos++) != 255) continue
                when (at(pos++)) {
                    0, in 0xd0..0xd7 -> continue
                    0xd9 -> {
                        if (pos != bytes.size) return false
                        return boundsValid(bytes)
                    }
                    else -> return false
                }
            }
        }
        return false
    }
}
