package tech.levian.body.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.roundToInt

internal data class PhotoImages(val full: ByteArray, val thumb: ByteArray)

internal object PhotoCodec {
    const val maxInputBytes = StoredJpeg.maxInputBytes
    const val maxEdge = StoredJpeg.maxEdge
    const val thumbEdge = StoredJpeg.thumbEdge

    fun prepare(jpeg: ByteArray): PhotoImages? {
        if (jpeg.size !in 4..maxInputBytes || jpeg[0] != 0xff.toByte() || jpeg[1] != 0xd8.toByte()) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
        if (options.outMimeType != "image/jpeg" || minOf(options.outWidth, options.outHeight) <= 0) return null
        val orientation = try {
            ExifInterface(jpeg.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: IOException) { return null }
        // Choose a power of two before allocating any pixels, including for panoramic inputs.
        val edge = maxOf(options.outWidth, options.outHeight)
        var sample = 1
        while ((edge.toLong() + sample - 1) / sample > maxEdge) sample *= 2
        options.inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
        options.inSampleSize = sample
        options.inJustDecodeBounds = false
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }
        try {
            val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            try {
                val scale = minOf(1.0, thumbEdge.toDouble() / maxOf(upright.width, upright.height))
                val thumb = Bitmap.createScaledBitmap(upright, (upright.width * scale).roundToInt().coerceAtLeast(1),
                    (upright.height * scale).roundToInt().coerceAtLeast(1), true)
                try {
                    return PhotoImages(encode(upright, 85), encode(thumb, 75))
                } finally { if (thumb !== upright) thumb.recycle() }
            } finally { if (upright !== decoded) upright.recycle() }
        } finally { decoded.recycle() }
    }

    fun isStoredJpeg(bytes: ByteArray?, edge: Int) = StoredJpeg.valid(bytes) { image ->
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
        bounds.outWidth in 1..edge && bounds.outHeight in 1..edge
    }

    // The platform encoder writes a baseline JPEG. Discard even its generated APP/COM segments
    // (e.g. colour profiles), keeping only the JPEG coding tables, frame and entropy stream.
    private fun encode(image: Bitmap, quality: Int): ByteArray {
        val encoded = ByteArrayOutputStream()
        if (!image.compress(Bitmap.CompressFormat.JPEG, quality, encoded)) throw IOException("JPEG encoding failed")
        val bytes = encoded.toByteArray()
        val out = ByteArrayOutputStream(bytes.size)
        out.write(bytes, 0, 2)
        var pos = 2
        while (pos < bytes.size) {
            check(bytes[pos] == 0xff.toByte())
            val marker = bytes[pos + 1].toInt() and 255
            if (marker == 0xda) {
                out.write(bytes, pos, bytes.size - pos)
                return out.toByteArray()
            }
            val size = ((bytes[pos + 2].toInt() and 255) shl 8) + (bytes[pos + 3].toInt() and 255) + 2
            if (marker !in 0xe0..0xef && marker != 0xfe) out.write(bytes, pos, size)
            pos += size
        }
        error("Missing JPEG scan")
    }
}
