package tech.levian.body.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import java.io.ByteArrayOutputStream
import java.io.File
import tech.levian.body.R
import tech.levian.body.model.Exercise
import tech.levian.body.model.ExerciseMedia
import tech.levian.body.model.YoutubeLink
import tech.levian.body.platform.video.YoutubeIframePlayer
import tech.levian.body.ui.theme.BadansaziIcons
import tech.levian.body.ui.theme.BadansaziThemeTokens

/** Checks the Android system "Remove animations" accessibility setting. */
fun isSystemAnimationsRemoved(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/**
 * Exercise instructional video card using an embedded YouTube iframe player
 * (replaces the old local stick-figure animation), paired with concise Persian
 * form cues and a quick external YouTube button.
 */
@Composable
fun ExerciseMediaStage(
    exercise: Exercise,
    media: ExerciseMedia,
    onOpenYoutube: (YoutubeLink) -> Unit,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean? = null,
    showFooterRow: Boolean = true,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(10.dp)
            .testTag("exercise_media_stage"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        YoutubeIframePlayer(
            youtube = exercise.youtube,
            exerciseNameFa = exercise.nameFa,
            exerciseNameEn = exercise.nameEn,
            onOpenExternal = { onOpenYoutube(exercise.youtube) },
        )

        if (showFooterRow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    exercise.cuesFa.take(2).forEach { cue ->
                        Text(
                            text = "• $cue",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                YoutubeLinkButton(
                    youtube = exercise.youtube,
                    onClick = { onOpenYoutube(exercise.youtube) },
                )
            }
        }
    }
}

@Composable
fun YoutubeLinkButton(
    youtube: YoutubeLink,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val cd = stringResource(
        when (youtube) {
            is YoutubeLink.Verified -> R.string.session_youtube_verified_label
            is YoutubeLink.Search -> R.string.session_youtube_search_label
        },
    )
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 38.dp)
            .semantics { contentDescription = cd }
            .testTag("youtube_button"),
        shape = RoundedCornerShape(999.dp),
        color = colors.accentSoft,
        contentColor = colors.accent,
        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = BadansaziIcons.Play,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.session_youtube_btn),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = colors.accent,
                maxLines = 1,
            )
        }
    }
}

// Retained internal decoders so existing unit tests on WebP frame fallback continue to compile and pass.
internal fun loadMediaDrawableSafely(
    context: Context,
    path: String,
    stillOnly: Boolean,
    apiLevel: Int = Build.VERSION.SDK_INT,
): Drawable? = runCatching {
    val localFile = File(path.removePrefix("file://"))
    val isLocal = localFile.isFile
    val cleanAsset = path.removePrefix("assets/").removePrefix("/")

    if (apiLevel >= Build.VERSION_CODES.P && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = if (isLocal) {
            ImageDecoder.createSource(localFile)
        } else {
            ImageDecoder.createSource(context.assets, cleanAsset)
        }
        if (stillOnly) ImageDecoder.decodeBitmap(source).toDrawable(context.resources)
        else ImageDecoder.decodeDrawable(source)
    } else {
        val bytes = if (isLocal) {
            localFile.readBytes()
        } else {
            context.assets.open(cleanAsset).use { it.readBytes() }
        }
        decodeStillFrameFallback(bytes)?.toDrawable(context.resources)
    }
}.getOrNull()

internal fun decodeStillFrameFallback(bytes: ByteArray): Bitmap? {
    if (bytes.size < 12) return null
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { return it }
    val frame0 = extractFirstAnimatedWebpFrame(bytes) ?: return null
    return BitmapFactory.decodeByteArray(frame0, 0, frame0.size)
}

internal fun extractFirstAnimatedWebpFrame(bytes: ByteArray): ByteArray? {
    if (bytes.size < 20) return null
    if (ascii4(bytes, 0) != "RIFF" || ascii4(bytes, 8) != "WEBP") return null

    var pos = 12
    while (pos + 8 <= bytes.size) {
        val tag = ascii4(bytes, pos)
        val chunkSize = readLe32(bytes, pos + 4)
        if (chunkSize < 0 || pos + 8 + chunkSize > bytes.size) return null
        if (tag == "ANMF" && chunkSize > 16) {
            val frameStart = pos + 8 + 16
            val frameEnd = pos + 8 + chunkSize
            var subPos = frameStart
            var alphChunk: ByteArray? = null
            var imageChunkTag: String? = null
            var imageChunkPayload: ByteArray? = null

            while (subPos + 8 <= frameEnd) {
                val subTag = ascii4(bytes, subPos)
                val subSize = readLe32(bytes, subPos + 4)
                if (subSize < 0 || subPos + 8 + subSize > frameEnd) break
                val padded = subSize + (subSize and 1)
                when (subTag) {
                    "ALPH" -> alphChunk = bytes.copyOfRange(subPos, subPos + 8 + padded.coerceAtMost(frameEnd - subPos - 8))
                    "VP8 ", "VP8L" -> {
                        imageChunkTag = subTag
                        imageChunkPayload = bytes.copyOfRange(subPos + 8, subPos + 8 + subSize)
                        break
                    }
                }
                subPos += 8 + padded
            }

            if (imageChunkTag != null && imageChunkPayload != null) {
                val out = ByteArrayOutputStream()
                val paddedImgLen = imageChunkPayload.size + (imageChunkPayload.size and 1)
                if (alphChunk == null) {
                    val riffSize = 4 + 8 + paddedImgLen
                    out.write("RIFF".toByteArray(Charsets.US_ASCII))
                    writeLe32(out, riffSize)
                    out.write("WEBP".toByteArray(Charsets.US_ASCII))
                    out.write(imageChunkTag.toByteArray(Charsets.US_ASCII))
                    writeLe32(out, imageChunkPayload.size)
                    out.write(imageChunkPayload)
                    if ((imageChunkPayload.size and 1) == 1) out.write(0)
                    return out.toByteArray()
                } else {
                    val frameW = readLe24(bytes, pos + 8 + 6) + 1
                    val frameH = readLe24(bytes, pos + 8 + 9) + 1
                    val riffSize = 4 + (8 + 10) + alphChunk.size + (8 + paddedImgLen)
                    out.write("RIFF".toByteArray(Charsets.US_ASCII))
                    writeLe32(out, riffSize)
                    out.write("WEBP".toByteArray(Charsets.US_ASCII))
                    out.write("VP8X".toByteArray(Charsets.US_ASCII))
                    writeLe32(out, 10)
                    out.write(0x10)
                    out.write(0); out.write(0); out.write(0)
                    writeLe24(out, frameW - 1)
                    writeLe24(out, frameH - 1)
                    out.write(alphChunk)
                    out.write(imageChunkTag.toByteArray(Charsets.US_ASCII))
                    writeLe32(out, imageChunkPayload.size)
                    out.write(imageChunkPayload)
                    if ((imageChunkPayload.size and 1) == 1) out.write(0)
                    return out.toByteArray()
                }
            }
        }
        pos += 8 + chunkSize + (chunkSize and 1)
    }
    return null
}

private fun ascii4(bytes: ByteArray, offset: Int): String =
    String(bytes, offset, 4, Charsets.US_ASCII)

private fun readLe32(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)

private fun readLe24(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16)

private fun writeLe32(out: ByteArrayOutputStream, value: Int) {
    out.write(value and 0xFF)
    out.write((value ushr 8) and 0xFF)
    out.write((value ushr 16) and 0xFF)
    out.write((value ushr 24) and 0xFF)
}

private fun writeLe24(out: ByteArrayOutputStream, value: Int) {
    out.write(value and 0xFF)
    out.write((value ushr 8) and 0xFF)
    out.write((value ushr 16) and 0xFF)
}
