package tech.levian.body.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.levian.body.R
import tech.levian.body.model.BodyPosition
import tech.levian.body.model.Exercise
import tech.levian.body.model.ExerciseMedia
import tech.levian.body.model.YoutubeLink
import tech.levian.body.ui.theme.BadansaziThemeTokens

private val ANIMATION_CANVAS_COLOR = Color(0xFFE6E9E6)

private sealed interface MediaLoadState {
    data object Loading : MediaLoadState
    data class Loaded(val drawable: Drawable) : MediaLoadState
    data object Fallback : MediaLoadState
}

/**
 * Checks the Android system "Remove animations" accessibility setting.
 */
fun isSystemAnimationsRemoved(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/**
 * Central exercise animation card in Direction A (CAT-05, CAT-07).
 * - Decodes animated WebP assets off the main thread (Dispatchers.IO).
 * - Uses the animations' opaque #E6E9E6 canvas in both Light & Dark themes with FIT_CENTER scaling,
 *   so 448x328 and 384x412 animations fit cleanly with zero cropping.
 * - Stops playback when the screen is hidden (ON_PAUSE / ON_STOP) or disposed.
 * - Respects the system "Remove animations" setting with a still frame.
 * - On API 26/27 (no ImageDecoder), extracts and displays a still frame without crashing.
 * - Falls back cleanly to the offline placeholder on Placeholder media or decode failure.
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val stillOnly = reduceMotion ?: remember(context) { isSystemAnimationsRemoved(context) }

    val loadState by produceState<MediaLoadState>(
        initialValue = if (media is ExerciseMedia.Animated) MediaLoadState.Loading else MediaLoadState.Fallback,
        key1 = media,
        key2 = stillOnly,
        key3 = context,
    ) {
        value = if (media is ExerciseMedia.Animated) {
            val decoded = withContext(Dispatchers.IO) {
                loadMediaDrawableSafely(context, media.path, stillOnly = stillOnly)
            }
            if (decoded != null) MediaLoadState.Loaded(decoded) else MediaLoadState.Fallback
        } else {
            MediaLoadState.Fallback
        }
    }

    val loadedDrawable = (loadState as? MediaLoadState.Loaded)?.drawable

    // Stop animation playback whenever the screen is hidden or the composable leaves composition.
    DisposableEffect(lifecycleOwner, loadedDrawable, stillOnly) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && loadedDrawable is AnimatedImageDrawable) {
            fun syncPlayback(visible: Boolean) {
                if (visible && !stillOnly) {
                    loadedDrawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    if (!loadedDrawable.isRunning) loadedDrawable.start()
                } else {
                    if (loadedDrawable.isRunning) loadedDrawable.stop()
                }
            }

            syncPlayback(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> syncPlayback(true)
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> syncPlayback(false)
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                if (loadedDrawable.isRunning) loadedDrawable.stop()
            }
        } else {
            onDispose {}
        }
    }

    val isAnimatedBox = loadState is MediaLoadState.Loaded || loadState is MediaLoadState.Loading

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(if (isAnimatedBox) 6.dp else 8.dp)
            .testTag("exercise_media_stage"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (val state = loadState) {
            is MediaLoadState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ANIMATION_CANVAS_COLOR)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .testTag("exercise_media_loading"),
                )
            }
            is MediaLoadState.Loaded -> {
                val drawable = state.drawable
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ANIMATION_CANVAS_COLOR)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .testTag("exercise_media_animated"),
                    contentAlignment = Alignment.Center,
                ) {
                    AndroidView(
                        factory = { ctx ->
                            ImageView(ctx).apply {
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                adjustViewBounds = false
                            }
                        },
                        update = { view ->
                            if (view.drawable !== drawable) {
                                view.setImageDrawable(drawable)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable is AnimatedImageDrawable) {
                                if (stillOnly) {
                                    if (drawable.isRunning) drawable.stop()
                                } else if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                                    drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                                    if (!drawable.isRunning) drawable.start()
                                }
                            }
                        },
                        onRelease = { view ->
                            val current = view.drawable
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && current is AnimatedImageDrawable) {
                                if (current.isRunning) current.stop()
                            }
                            view.setImageDrawable(null)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    val badgeText = when {
                        stillOnly -> stringResource(R.string.session_media_still_badge)
                        media is ExerciseMedia.Animated && !media.releaseReady ->
                            stringResource(R.string.session_media_temp_badge)
                        else -> null
                    }
                    if (badgeText != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.bgElev.copy(alpha = 0.9f))
                                .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                            )
                        }
                    }
                }
            }
            MediaLoadState.Fallback -> {
                // Tidy offline placeholder (CAT-05)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 84.dp, max = 96.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSubtle)
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                        .testTag("exercise_media_placeholder"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MovementSchematicCanvas(
                            position = exercise.bodyPosition,
                            inkColor = colors.ink,
                            accentColor = colors.accent,
                            trackColor = colors.border,
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.bgElev)
                                .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                                .padding(6.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.session_media_placeholder_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = exercise.nameEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.session_media_placeholder_sub),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkFaint,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Compact execution cues + YouTube link row
        if (showFooterRow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    exercise.cuesFa.take(2).forEach { cue ->
                        Text(
                            text = "• $cue",
                            style = MaterialTheme.typography.labelSmall,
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
        shape = RoundedCornerShape(8.dp),
        color = colors.bgSubtle,
        contentColor = colors.ink,
        border = BorderStroke(1.dp, colors.borderStrong),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.session_youtube_btn),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = colors.ink,
                maxLines = 1,
            )
        }
    }
}

/** Minimalist, strictly no-floor movement vector indicator for Placeholder state. */
@Composable
private fun MovementSchematicCanvas(
    position: BodyPosition,
    inkColor: Color,
    accentColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 4.dp.toPx()
        val thin = 2.5.dp.toPx()

        when (position) {
            BodyPosition.LYING_ON_BENCH, BodyPosition.LYING_ON_MACHINE -> {
                drawLine(inkColor, Offset(w * 0.14f, h * 0.70f), Offset(w * 0.86f, h * 0.70f), stroke, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.25f, h * 0.70f), Offset(w * 0.25f, h * 0.88f), thin, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.75f, h * 0.70f), Offset(w * 0.75f, h * 0.88f), thin, StrokeCap.Round)
                drawLine(accentColor, Offset(w * 0.22f, h * 0.36f), Offset(w * 0.78f, h * 0.36f), stroke, StrokeCap.Round)
                drawLine(trackColor, Offset(w * 0.50f, h * 0.62f), Offset(w * 0.50f, h * 0.16f), thin, StrokeCap.Round)
                drawCircle(accentColor, radius = 4.dp.toPx(), center = Offset(w * 0.50f, h * 0.16f))
            }
            BodyPosition.HANGING -> {
                drawLine(inkColor, Offset(w * 0.12f, h * 0.18f), Offset(w * 0.88f, h * 0.18f), stroke, StrokeCap.Round)
                drawLine(trackColor, Offset(w * 0.50f, h * 0.82f), Offset(w * 0.50f, h * 0.30f), thin, StrokeCap.Round)
                drawCircle(accentColor, radius = 6.dp.toPx(), center = Offset(w * 0.50f, h * 0.42f))
                drawLine(inkColor, Offset(w * 0.34f, h * 0.20f), Offset(w * 0.46f, h * 0.38f), thin, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.66f, h * 0.20f), Offset(w * 0.54f, h * 0.38f), thin, StrokeCap.Round)
            }
            BodyPosition.SUPPORTED -> {
                drawLine(inkColor, Offset(w * 0.16f, h * 0.78f), Offset(w * 0.68f, h * 0.32f), stroke, StrokeCap.Round)
                drawLine(trackColor, Offset(w * 0.76f, h * 0.78f), Offset(w * 0.76f, h * 0.26f), thin, StrokeCap.Round)
                drawCircle(accentColor, radius = 5.5.dp.toPx(), center = Offset(w * 0.52f, h * 0.58f))
            }
            BodyPosition.SEATED -> {
                drawLine(inkColor, Offset(w * 0.24f, h * 0.74f), Offset(w * 0.76f, h * 0.74f), stroke, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.28f, h * 0.74f), Offset(w * 0.28f, h * 0.34f), thin, StrokeCap.Round)
                drawLine(accentColor, Offset(w * 0.58f, h * 0.60f), Offset(w * 0.58f, h * 0.20f), stroke, StrokeCap.Round)
                drawCircle(accentColor, radius = 4.5.dp.toPx(), center = Offset(w * 0.58f, h * 0.20f))
            }
            BodyPosition.STANDING -> {
                drawLine(inkColor, Offset(w * 0.24f, h * 0.86f), Offset(w * 0.76f, h * 0.86f), thin, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.40f, h * 0.84f), Offset(w * 0.40f, h * 0.24f), stroke, StrokeCap.Round)
                drawLine(accentColor, Offset(w * 0.64f, h * 0.72f), Offset(w * 0.64f, h * 0.24f), stroke, StrokeCap.Round)
                drawCircle(accentColor, radius = 4.5.dp.toPx(), center = Offset(w * 0.64f, h * 0.24f))
            }
        }
    }
}

/**
 * Loads an animated or static media drawable from either a local file path or Android assets.
 * - On API 28+, uses ImageDecoder (decodeBitmap when [stillOnly] is true, decodeDrawable otherwise).
 * - On API 26/27 (where ImageDecoder does not exist), decodes a still frame safely via BitmapFactory,
 *   extracting Frame 0 from an animated WebP RIFF container if direct decoding returns null.
 * - Any IO or decode error returns null so the caller falls back cleanly to the placeholder.
 */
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

/**
 * Decodes a still Bitmap from raw WebP bytes for API 26/27 without ImageDecoder.
 * Falls back to extracting Frame 0 from an animated WebP (ANMF) chunk when BitmapFactory
 * cannot decode an extended animated container directly.
 */
internal fun decodeStillFrameFallback(bytes: ByteArray): Bitmap? {
    if (bytes.size < 12) return null
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { return it }
    val frame0 = extractFirstAnimatedWebpFrame(bytes) ?: return null
    return BitmapFactory.decodeByteArray(frame0, 0, frame0.size)
}

/**
 * Extracts the first frame payload (VP8 / VP8L, with optional ALPH) from an animated WebP
 * RIFF container and wraps it as a valid single-frame WebP image readable by BitmapFactory on API 26/27.
 */
internal fun extractFirstAnimatedWebpFrame(bytes: ByteArray): ByteArray? {
    if (bytes.size < 20) return null
    if (ascii4(bytes, 0) != "RIFF" || ascii4(bytes, 8) != "WEBP") return null

    var pos = 12
    while (pos + 8 <= bytes.size) {
        val tag = ascii4(bytes, pos)
        val chunkSize = readLe32(bytes, pos + 4)
        if (chunkSize < 0 || pos + 8 + chunkSize > bytes.size) return null
        if (tag == "ANMF" && chunkSize > 16) {
            // ANMF payload: 16-byte frame header followed by sub-chunks (ALPH?, VP8 /VP8L)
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
                    // Preserve alpha via a non-animated VP8X header (alpha flag = 0x10)
                    val frameW = readLe24(bytes, pos + 8 + 6) + 1
                    val frameH = readLe24(bytes, pos + 8 + 9) + 1
                    val riffSize = 4 + (8 + 10) + alphChunk.size + (8 + paddedImgLen)
                    out.write("RIFF".toByteArray(Charsets.US_ASCII))
                    writeLe32(out, riffSize)
                    out.write("WEBP".toByteArray(Charsets.US_ASCII))
                    out.write("VP8X".toByteArray(Charsets.US_ASCII))
                    writeLe32(out, 10)
                    out.write(0x10) // alpha only, no animation flag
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
