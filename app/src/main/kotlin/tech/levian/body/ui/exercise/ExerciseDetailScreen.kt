package tech.levian.body.ui.exercise

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.ZoneId
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.components.ExerciseMediaStage
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Exercise detail screen (CAT-07, SES-10):
 * - Exercise animation in the calm #E6E9E6 stage (or honest placeholder)
 * - Full list of execution cues & YouTube link
 * - Media source & review status
 * - Complete history of logged sets (Jalali date, load, reps/cluster, rating)
 */
@Composable
fun ExerciseDetailScreen(
    exercise: Exercise?,
    media: ExerciseMedia,
    history: List<SetRecord>,
    equipment: List<Equipment>,
    dumbbellMode: DumbbellEntryMode,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean? = null,
    zoneId: ZoneId = ZoneId.systemDefault(),
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    var youtubeError by remember { mutableStateOf(false) }

    fun openYoutube(link: YoutubeLink) {
        val url = when (link) {
            is YoutubeLink.Verified -> "https://www.youtube.com/watch?v=${link.videoId}"
            is YoutubeLink.Search -> link.url
        }
        val launched = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
        youtubeError = !launched
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("exercise_detail_screen"),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgElev)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onBack,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("exercise_detail_back"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.preview_back),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = exercise?.nameFa ?: stringResource(R.string.exercise_detail_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (exercise != null) {
                    Text(
                        text = stringResource(
                            R.string.exercise_detail_muscle_rep,
                            stringResource(exercise.primaryMuscle.labelRes()),
                            formatPersianInt(exercise.repMin),
                            formatPersianInt(exercise.repMax),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

        if (exercise == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.exercise_detail_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.inkMuted,
                )
            }
            return
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Animation stage (reuses the calm #E6E9E6 canvas & remove-animations behavior)
            ExerciseMediaStage(
                exercise = exercise,
                media = media,
                onOpenYoutube = ::openYoutube,
                reduceMotion = reduceMotion,
                showFooterRow = false,
            )

            if (youtubeError) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.warnBg)
                        .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.session_youtube_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warnInk,
                    )
                }
            }

            // Full execution cues + dedicated YouTube CTA
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .testTag("exercise_cues_card"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.exercise_detail_cues_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                exercise.cuesFa.forEach { cue ->
                    Text(
                        text = "• $cue",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted,
                    )
                }
                Spacer(Modifier.height(2.dp))
                BadansaziSecondaryButton(
                    text = stringResource(R.string.exercise_detail_youtube_btn),
                    onClick = { openYoutube(exercise.youtube) },
                    modifier = Modifier.testTag("exercise_detail_youtube"),
                )
            }

            // Media source & review status
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .testTag("exercise_media_source_card"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.exercise_detail_media_source_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                val sourceText = when (media) {
                    is ExerciseMedia.Animated -> stringResource(
                        if (media.releaseReady) R.string.exercise_detail_media_source_ready
                        else R.string.exercise_detail_media_source_draft,
                        media.sourceNote,
                    )
                    ExerciseMedia.Placeholder -> stringResource(R.string.exercise_detail_media_placeholder)
                }
                Text(
                    text = sourceText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
                if (exercise.tags.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.exercise_detail_tags_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                    )
                    val tagLabels = exercise.tags.map { stringResource(it.labelRes()) }
                    Text(
                        text = tagLabels.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
            }

            // Exercise set history (SES-10)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .testTag("exercise_history_section"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.exercise_detail_history_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                val visibleRecords = remember(history) {
                    history.filter { it.status == SetStatus.DONE || it.status == SetStatus.SKIPPED_PAIN }
                        .sortedByDescending { it.loggedAt }
                        .take(30)
                }
                if (visibleRecords.isEmpty()) {
                    Text(
                        text = stringResource(R.string.exercise_detail_history_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted,
                        modifier = Modifier.testTag("exercise_history_empty"),
                    )
                } else {
                    visibleRecords.forEach { rec ->
                        val gear = equipment.firstOrNull { it.id == rec.equipmentId }
                        ExerciseHistoryRow(
                            record = rec,
                            exercise = exercise,
                            equipment = gear,
                            dumbbellMode = dumbbellMode,
                            zoneId = zoneId,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseHistoryRow(
    record: SetRecord,
    exercise: Exercise,
    equipment: Equipment?,
    dumbbellMode: DumbbellEntryMode,
    zoneId: ZoneId,
) {
    val colors = BadansaziThemeTokens.colors
    val dateLabel = formatJalaliDate(record.loggedAt, zoneId)
    val loadLabel = record.loadGrams?.let { g ->
        val shown = displayGramsForMode(g, exercise.loadType, exercise.implementCount, dumbbellMode)
        val meaning = shortLoadTypeLabel(exercise.loadType, g, exercise.implementCount, dumbbellMode)
        if (exercise.loadType == LoadType.BODYWEIGHT && g == 0) {
            meaning
        } else {
            val weightText = formatWeightKg(shown, showPlusSign = exercise.loadType == LoadType.BODYWEIGHT)
            "$weightText ${stringResource(R.string.unit_kg_short)} $meaning"
        }
    } ?: stringResource(R.string.load_empty_dash)
    val repsText = if (record.reps.size > 1) {
        formatClusterReps(record.reps)
    } else {
        formatPersianInt(record.reps.firstOrNull() ?: 0)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (record.status == SetStatus.SKIPPED_PAIN) colors.painBg else colors.bgSubtle)
            .border(
                1.dp,
                if (record.status == SetStatus.SKIPPED_PAIN) colors.painBorder else colors.border,
                RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (record.status == SetStatus.SKIPPED_PAIN) {
                    stringResource(R.string.summary_set_chip_pain)
                } else {
                    "$loadLabel × $repsText"
                },
                style = MaterialTheme.typography.titleSmall,
                color = if (record.status == SetStatus.SKIPPED_PAIN) colors.painInk else colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = buildString {
                append(dateLabel)
                if (equipment != null) {
                    append(" · ")
                    append(equipment.nameFa)
                }
            }
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val badgeText = when {
            record.position.isWarmup -> stringResource(R.string.summary_warmup_sets_label).substringBefore(" ")
            record.status == SetStatus.SKIPPED_PAIN -> stringResource(R.string.summary_set_chip_pain)
            record.rating != null -> stringResource(record.rating!!.labelRes())
            else -> null
        }
        if (badgeText != null) {
            val (bg, fg) = when (record.rating) {
                SetRating.EASY -> colors.easyBg to colors.easyInk
                SetRating.OK -> colors.okBg to colors.okInk
                SetRating.HARD -> colors.hardBg to colors.hardInk
                null -> if (record.status == SetStatus.SKIPPED_PAIN) {
                    colors.painSolidBg to colors.painSolidInk
                } else {
                    colors.bgElev to colors.inkMuted
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(bg)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
