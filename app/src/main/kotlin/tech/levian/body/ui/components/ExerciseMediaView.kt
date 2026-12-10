package tech.levian.body.ui.components

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.core.graphics.drawable.toDrawable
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
import tech.levian.body.R
import tech.levian.body.model.BodyPosition
import tech.levian.body.model.Exercise
import tech.levian.body.model.ExerciseMedia
import tech.levian.body.model.YoutubeLink
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Occupies the central area of Direction A for the exercise animation (CAT-05)
 * alongside execution cues and a direct YouTube button (CAT-07).
 * Falls back cleanly to a tidy placeholder if the media is Placeholder or missing on disk.
 */
@Composable
fun ExerciseMediaStage(
    exercise: Exercise,
    media: ExerciseMedia,
    onOpenYoutube: (YoutubeLink) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current

    val decodedDrawable: Drawable? = remember(media) {
        if (media is ExerciseMedia.Animated) {
            loadAssetDrawableSafely(context, media.path)
        } else {
            null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(10.dp)
            .testTag("exercise_media_stage"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Animation viewport (or tidy schematic placeholder)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 88.dp, max = 104.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgSubtle)
                .border(1.dp, colors.border, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (decodedDrawable != null) {
                AndroidView(
                    factory = { ctx ->
                        ImageView(ctx).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            adjustViewBounds = true
                        }
                    },
                    update = { view ->
                        view.setImageDrawable(decodedDrawable)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && decodedDrawable is AnimatedImageDrawable) {
                            decodedDrawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                            decodedDrawable.start()
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                )
                if (media is ExerciseMedia.Animated && !media.releaseReady) {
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
                            text = stringResource(R.string.session_media_temp_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                        )
                    }
                }
            } else {
                // Tidy offline placeholder (CAT-05)
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MovementSchematicCanvas(
                        position = exercise.bodyPosition,
                        inkColor = colors.ink,
                        accentColor = colors.accent,
                        trackColor = colors.border,
                        modifier = Modifier
                            .size(width = 64.dp, height = 64.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgElev)
                            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                            .padding(6.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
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

        // Execution cues + YouTube link row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                exercise.cuesFa.take(2).forEach { cue ->
                    Text(
                        text = "• $cue",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                        maxLines = 2,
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
            .heightIn(min = 44.dp)
            .semantics { contentDescription = cd }
            .testTag("youtube_button"),
        shape = RoundedCornerShape(8.dp),
        color = colors.bgSubtle,
        contentColor = colors.ink,
        border = BorderStroke(1.dp, colors.borderStrong),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                // Bench + vertical press path
                drawLine(inkColor, Offset(w * 0.14f, h * 0.70f), Offset(w * 0.86f, h * 0.70f), stroke, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.25f, h * 0.70f), Offset(w * 0.25f, h * 0.88f), thin, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.75f, h * 0.70f), Offset(w * 0.75f, h * 0.88f), thin, StrokeCap.Round)
                drawLine(accentColor, Offset(w * 0.22f, h * 0.36f), Offset(w * 0.78f, h * 0.36f), stroke, StrokeCap.Round)
                drawLine(trackColor, Offset(w * 0.50f, h * 0.62f), Offset(w * 0.50f, h * 0.16f), thin, StrokeCap.Round)
                drawCircle(accentColor, radius = 4.dp.toPx(), center = Offset(w * 0.50f, h * 0.16f))
            }
            BodyPosition.HANGING -> {
                // Overhead pull-up bar + vertical pull path
                drawLine(inkColor, Offset(w * 0.12f, h * 0.18f), Offset(w * 0.88f, h * 0.18f), stroke, StrokeCap.Round)
                drawLine(trackColor, Offset(w * 0.50f, h * 0.82f), Offset(w * 0.50f, h * 0.30f), thin, StrokeCap.Round)
                drawCircle(accentColor, radius = 6.dp.toPx(), center = Offset(w * 0.50f, h * 0.42f))
                drawLine(inkColor, Offset(w * 0.34f, h * 0.20f), Offset(w * 0.46f, h * 0.38f), thin, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.66f, h * 0.20f), Offset(w * 0.54f, h * 0.38f), thin, StrokeCap.Round)
            }
            BodyPosition.SUPPORTED -> {
                // Incline bench support + rowing arrow
                drawLine(inkColor, Offset(w * 0.16f, h * 0.78f), Offset(w * 0.68f, h * 0.32f), stroke, StrokeCap.Round)
                drawLine(trackColor, Offset(w * 0.76f, h * 0.78f), Offset(w * 0.76f, h * 0.26f), thin, StrokeCap.Round)
                drawCircle(accentColor, radius = 5.5.dp.toPx(), center = Offset(w * 0.52f, h * 0.58f))
            }
            BodyPosition.SEATED -> {
                // Seat + upright press/pull axis
                drawLine(inkColor, Offset(w * 0.24f, h * 0.74f), Offset(w * 0.76f, h * 0.74f), stroke, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.28f, h * 0.74f), Offset(w * 0.28f, h * 0.34f), thin, StrokeCap.Round)
                drawLine(accentColor, Offset(w * 0.58f, h * 0.60f), Offset(w * 0.58f, h * 0.20f), stroke, StrokeCap.Round)
                drawCircle(accentColor, radius = 4.5.dp.toPx(), center = Offset(w * 0.58f, h * 0.20f))
            }
            BodyPosition.STANDING -> {
                // Upright stance + range arc
                drawLine(inkColor, Offset(w * 0.24f, h * 0.86f), Offset(w * 0.76f, h * 0.86f), thin, StrokeCap.Round)
                drawLine(inkColor, Offset(w * 0.40f, h * 0.84f), Offset(w * 0.40f, h * 0.24f), stroke, StrokeCap.Round)
                drawLine(accentColor, Offset(w * 0.64f, h * 0.72f), Offset(w * 0.64f, h * 0.24f), stroke, StrokeCap.Round)
                drawCircle(accentColor, radius = 4.5.dp.toPx(), center = Offset(w * 0.64f, h * 0.24f))
            }
        }
    }
}

private fun loadAssetDrawableSafely(context: android.content.Context, assetPath: String): Drawable? {
    val cleanPath = assetPath.removePrefix("assets/").removePrefix("/")
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.assets, cleanPath)
            ImageDecoder.decodeDrawable(source)
        } else {
            context.assets.open(cleanPath).use { stream ->
                val bmp = BitmapFactory.decodeStream(stream) ?: return null
                bmp.toDrawable(context.resources)
            }
        }
    }.getOrNull()
}
