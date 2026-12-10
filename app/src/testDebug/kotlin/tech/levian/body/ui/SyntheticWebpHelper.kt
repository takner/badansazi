package tech.levian.body.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Generates a real 480x360 (4:3) 2-frame animated WebP (RIFF/WEBP + VP8X + ANIM + ANMF)
 * entirely offline for verifying ExerciseMediaStage layout and remove-animations behavior.
 */
object SyntheticWebpHelper {
    fun createTwoFrameAnimatedWebp(outputFile: File, width: Int = 480, height: Int = 360): File {
        val frame1Payload = encodeSingleFrameWebpChunk(drawBenchFrame(width, height, barRaised = false))
        val frame2Payload = encodeSingleFrameWebpChunk(drawBenchFrame(width, height, barRaised = true))

        val vp8x = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("VP8X".toByteArray(Charsets.US_ASCII))
            putInt(10)
            putInt(0x00000012) // Animation + Alpha flags
            putLe24(width - 1)
            putLe24(height - 1)
        }.array()

        val anim = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("ANIM".toByteArray(Charsets.US_ASCII))
            putInt(6)
            putInt(0xFFE9E4D8.toInt()) // Warm chalk background
            putShort(0) // Infinite loop
        }.array()

        val anmf1 = wrapAnmf(width, height, durationMs = 700, imageChunk = frame1Payload)
        val anmf2 = wrapAnmf(width, height, durationMs = 700, imageChunk = frame2Payload)

        val bodySize = 4 + vp8x.size + anim.size + anmf1.size + anmf2.size
        val riff = ByteBuffer.allocate(8 + bodySize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(bodySize)
            put("WEBP".toByteArray(Charsets.US_ASCII))
            put(vp8x)
            put(anim)
            put(anmf1)
            put(anmf2)
        }.array()

        outputFile.parentFile?.mkdirs()
        outputFile.writeBytes(riff)
        return outputFile
    }

    private fun drawBenchFrame(width: Int, height: Int, barRaised: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#E9E4D8"))

        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#17202A")
            strokeWidth = 14f
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D94E1F")
            strokeWidth = 16f
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.FILL_AND_STROKE
        }
        val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9BA3AE")
            strokeWidth = 8f
            strokeCap = Paint.Cap.ROUND
        }

        // Bench silhouette (strictly elevated, no floor contact)
        val benchY = height * 0.72f
        canvas.drawLine(width * 0.16f, benchY, width * 0.84f, benchY, ink)
        canvas.drawLine(width * 0.26f, benchY, width * 0.26f, height * 0.88f, ink)
        canvas.drawLine(width * 0.74f, benchY, width * 0.74f, height * 0.88f, ink)

        // Motion guide path
        val barY = if (barRaised) height * 0.24f else height * 0.50f
        canvas.drawLine(width * 0.50f, height * 0.22f, width * 0.50f, height * 0.56f, muted)

        // Barbell & plates
        canvas.drawLine(width * 0.20f, barY, width * 0.80f, barY, accent)
        canvas.drawRect(width * 0.22f, barY - 36f, width * 0.27f, barY + 36f, ink)
        canvas.drawRect(width * 0.73f, barY - 36f, width * 0.78f, barY + 36f, ink)
        return bmp
    }

    private fun encodeSingleFrameWebpChunk(bmp: Bitmap): ByteArray {
        val baos = ByteArrayOutputStream()
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSLESS
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        bmp.compress(format, 100, baos)
        val raw = baos.toByteArray()
        // Scan RIFF/WEBP subchunks starting at offset 12 to extract the VP8L or VP8 chunk (skipping any VP8X)
        var pos = 12
        while (pos + 8 <= raw.size) {
            val tag = String(raw, pos, 4, Charsets.US_ASCII)
            val size = ByteBuffer.wrap(raw, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val padded = size + (size and 1)
            if (tag == "VP8L" || tag == "VP8 ") {
                return raw.copyOfRange(pos, (pos + 8 + padded).coerceAtMost(raw.size))
            }
            pos += 8 + padded
        }
        error("No VP8/VP8L chunk found in compressed WebP (${raw.size} bytes)")
    }

    private fun wrapAnmf(width: Int, height: Int, durationMs: Int, imageChunk: ByteArray): ByteArray {
        val payloadSize = 16 + imageChunk.size
        val paddedPayload = if (payloadSize % 2 == 1) payloadSize + 1 else payloadSize
        return ByteBuffer.allocate(8 + paddedPayload).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("ANMF".toByteArray(Charsets.US_ASCII))
            putInt(payloadSize)
            putLe24(0) // frameX / 2
            putLe24(0) // frameY / 2
            putLe24(width - 1)
            putLe24(height - 1)
            putLe24(durationMs)
            put(0x02.toByte()) // do not blend + dispose to background
            put(imageChunk)
            if (payloadSize % 2 == 1) put(0)
        }.array()
    }

    private fun ByteBuffer.putLe24(value: Int) {
        put((value and 0xFF).toByte())
        put(((value ushr 8) and 0xFF).toByte())
        put(((value ushr 16) and 0xFF).toByte())
    }
}
