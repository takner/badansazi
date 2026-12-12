package tech.levian.body.ui.session

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.goals.GoalFormulaSheet
import tech.levian.body.ui.goals.GoalReportSummaryCard
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Post-session summary showing completed vs incomplete status, sets/reps/warmups/pain counts,
 * unfinished cluster parts, pain events, and per-exercise set breakdown (SES-09).
 */
@Composable
fun SessionSummaryScreen(
    summary: SessionSummary,
    dumbbellMode: DumbbellEntryMode,
    exerciseLookup: (String) -> Exercise?,
    equipmentLookup: (String) -> Equipment?,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier,
    @StringRes backButtonTextRes: Int = R.string.summary_back_home,
    onOpenExercise: ((String) -> Unit)? = null,
    goal: Goal? = null,
    goalReport: GoalReport? = null,
    showGoalReport: Boolean = false,
    zoneId: ZoneId = ZoneId.systemDefault(),
    onSetNumbersVisible: suspend (Boolean) -> SaveResult = { SaveResult.SAVED },
    onOpenGoalReport: () -> Unit = {},
    onOpenGoalSetup: () -> Unit = {},
    showPhotoOffer: Boolean = false,
    onTakeSessionPhoto: () -> Unit = {},
    showReminderOffer: Boolean = false,
    onOpenReminders: () -> Unit = {},
    onDismissReminderOffer: () -> Unit = {},
) {
    val colors = BadansaziThemeTokens.colors
    val isCompleted = summary.status == SessionStatus.COMPLETED
    val warmupCount = summary.records.count { it.position.isWarmup && it.status == SetStatus.DONE }
    val groupedByExercise = summary.records.groupBy { it.exerciseId }
    var showFormulaSheet by remember { mutableStateOf(false) }
    var photoOfferDismissed by remember(summary.id) { mutableStateOf(false) }
    var reminderOfferDismissed by remember(summary.id) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("summary_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgElev)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = stringResource(R.string.summary_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                Text(
                    text = "${stringResource(summary.type.labelRes())} · ${stringResource(summary.variant.labelRes())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isCompleted) colors.easyBg else colors.bgSubtle)
                    .border(
                        1.dp,
                        if (isCompleted) colors.easyBorder else colors.border,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = stringResource(
                        if (isCompleted) R.string.summary_status_completed else R.string.summary_status_incomplete,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCompleted) colors.easyInk else colors.inkMuted,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

        // Scrollable summary body
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Headline banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isCompleted) colors.accentSoft else colors.bgElev)
                    .border(
                        1.5.dp,
                        if (isCompleted) colors.accent else colors.border,
                        RoundedCornerShape(12.dp),
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(
                        if (isCompleted) R.string.summary_completed_headline else R.string.summary_incomplete_headline,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Text(
                    text = stringResource(
                        if (isCompleted) R.string.summary_completed_body else R.string.summary_incomplete_body,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
            }

            // 2x2 metrics grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SummaryMetricCard(
                    value = stringResource(
                        R.string.summary_work_sets_value,
                        formatPersianInt(summary.doneWorkSets),
                        formatPersianInt(summary.plannedWorkSets),
                    ),
                    label = stringResource(R.string.summary_work_sets_label),
                    modifier = Modifier.weight(1f),
                )
                SummaryMetricCard(
                    value = formatPersianInt(summary.workReps),
                    label = stringResource(R.string.summary_work_reps_label),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SummaryMetricCard(
                    value = formatPersianInt(warmupCount),
                    label = stringResource(R.string.summary_warmup_sets_label),
                    modifier = Modifier.weight(1f),
                )
                SummaryMetricCard(
                    value = formatPersianInt(summary.skippedPainSets),
                    label = stringResource(R.string.summary_pain_sets_label),
                    highlightPain = summary.skippedPainSets > 0,
                    modifier = Modifier.weight(1f),
                )
            }

            // Unfinished cluster notice (if any)
            summary.unfinishedCluster?.let { partial ->
                val exName = exerciseLookup(partial.exerciseId)?.nameFa ?: partial.exerciseId
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.warnBg)
                        .border(1.dp, colors.warnBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.summary_partial_cluster_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.warnInk,
                    )
                    Text(
                        text = stringResource(
                            R.string.summary_partial_cluster_body,
                            exName,
                            formatWeightKg(partial.loadGrams),
                            formatClusterReps(partial.reps),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warnInk,
                    )
                }
            }

            // Pain events report
            if (summary.painEvents.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.painBg)
                        .border(1.5.dp, colors.painBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.summary_pain_section_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.painInk,
                    )
                    summary.painEvents.forEach { pain ->
                        val exName = exerciseLookup(pain.exerciseId)?.nameFa ?: pain.exerciseId
                        val areaName = stringResource(pain.area.labelRes())
                        val text = if (!pain.noteFa.isNullOrBlank()) {
                            stringResource(R.string.summary_pain_item_note, exName, areaName, pain.noteFa!!)
                        } else {
                            stringResource(R.string.summary_pain_item, exName, areaName)
                        }
                        Text("• $text", style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                    }
                    Text(
                        text = stringResource(R.string.summary_pain_footer),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.painInk.copy(alpha = 0.85f),
                    )
                }
            }

            // Goal Report card on finished session summary (GOL-03)
            if (showGoalReport) {
                GoalReportSummaryCard(
                    goal = goal,
                    report = goalReport,
                    zoneId = zoneId,
                    onSetNumbersVisible = onSetNumbersVisible,
                    onOpenGoalReport = onOpenGoalReport,
                    onOpenGoalSetup = onOpenGoalSetup,
                    onOpenFormula = { showFormulaSheet = true },
                )
            }

            // Quiet, skippable post-session photo offer (PHO-03)
            if (showPhotoOffer && !photoOfferDismissed) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("summary_photo_offer_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.summary_photo_offer_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.summary_photo_offer_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            onClick = onTakeSessionPhoto,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 46.dp)
                                .testTag("summary_photo_offer_take_button"),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.accentSoft,
                            border = BorderStroke(1.dp, colors.accent),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.summary_photo_offer_take),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accent,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Surface(
                            onClick = { photoOfferDismissed = true },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 46.dp)
                                .testTag("summary_photo_offer_skip_button"),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.bgSubtle,
                            border = BorderStroke(1.dp, colors.border),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.summary_photo_offer_skip),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkMuted,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }

            // Quiet, one-time reminder offer after 2nd finished session (G2)
            if (showReminderOffer && !reminderOfferDismissed) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("summary_reminder_offer_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.summary_reminder_offer_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.summary_reminder_offer_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            onClick = {
                                reminderOfferDismissed = true
                                onOpenReminders()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 46.dp)
                                .testTag("summary_reminder_offer_open"),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.accentSoft,
                            border = BorderStroke(1.dp, colors.accent),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.summary_reminder_offer_open),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accent,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                reminderOfferDismissed = true
                                onDismissReminderOffer()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 46.dp)
                                .testTag("summary_reminder_offer_dismiss"),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.bgSubtle,
                            border = BorderStroke(1.dp, colors.border),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.summary_reminder_offer_dismiss),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkMuted,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }

            // Exercise details
            if (groupedByExercise.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.summary_details_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.inkMuted,
                    )
                    groupedByExercise.forEach { (exerciseId, records) ->
                        val exercise = exerciseLookup(exerciseId)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .let { mod ->
                                        if (onOpenExercise != null) {
                                            mod
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { onOpenExercise(exerciseId) }
                                                .testTag("summary_exercise_$exerciseId")
                                        } else mod
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = exercise?.nameFa ?: exerciseId,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                if (onOpenExercise != null) {
                                    Surface(
                                        onClick = { onOpenExercise(exerciseId) },
                                        shape = RoundedCornerShape(6.dp),
                                        color = colors.bgSubtle,
                                        border = BorderStroke(1.dp, colors.border),
                                    ) {
                                        Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                            Text(
                                                text = stringResource(R.string.exercise_detail_open_hint),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.accent,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }
                            records.forEach { record ->
                                val gear = equipmentLookup(record.equipmentId)
                                SummarySetChip(
                                    record = record,
                                    implementCount = exercise?.implementCount ?: 2,
                                    dumbbellMode = dumbbellMode,
                                    barWeightGrams = gear?.barWeightGrams,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom return button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgDock)
                .border(1.dp, colors.border)
                .navigationBarsPadding()
                .padding(14.dp),
        ) {
            BadansaziPrimaryButton(
                text = stringResource(backButtonTextRes),
                onClick = onBackHome,
                modifier = Modifier.testTag("summary_home_button"),
            )
        }
        }

        if (showFormulaSheet && goalReport != null && !goalReport.numbersHidden) {
            GoalFormulaSheet(
                report = goalReport,
                onDismiss = { showFormulaSheet = false },
            )
        }
    }
}

@Composable
private fun SummaryMetricCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    highlightPain: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlightPain) colors.painBg else colors.bgElev)
            .border(1.dp, if (highlightPain) colors.painBorder else colors.border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            color = if (highlightPain) colors.painInk else colors.ink,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlightPain) colors.painInk else colors.inkMuted,
        )
    }
}

@Composable
private fun SummarySetChip(
    record: SetRecord,
    implementCount: Int,
    dumbbellMode: DumbbellEntryMode,
    barWeightGrams: Int?,
) {
    val colors = BadansaziThemeTokens.colors
    val isPain = record.status == SetStatus.SKIPPED_PAIN
    val text = when (record.status) {
        SetStatus.SKIPPED -> stringResource(R.string.summary_set_chip_skipped)
        SetStatus.SKIPPED_PAIN -> stringResource(R.string.summary_set_chip_pain)
        SetStatus.DONE -> {
            val loadStr = record.loadGrams?.let { grams ->
                if (record.loadType == LoadType.BODYWEIGHT) {
                    if (grams == 0) stringResource(R.string.load_bodyweight)
                    else "${formatWeightKg(grams, showPlusSign = true)} ${stringResource(R.string.unit_kg_short)}"
                } else {
                    val shown = displayGramsForMode(grams, record.loadType, implementCount, dumbbellMode)
                    "${formatWeightKg(shown)} ${stringResource(R.string.unit_kg_short)}"
                }
            } ?: stringResource(R.string.load_empty_dash)
            val meaning = loadTypeLabel(
                loadType = record.loadType,
                grams = record.loadGrams,
                implementCount = implementCount,
                dumbbellMode = dumbbellMode,
                barWeightGrams = barWeightGrams,
            )
            val repsStr = if (record.reps.size > 1) {
                "${formatClusterReps(record.reps)} (${formatPersianInt(record.reps.sum())})"
            } else {
                formatPersianInt(record.reps.firstOrNull() ?: 0)
            }
            if (record.position.isWarmup) {
                stringResource(R.string.summary_set_chip_warmup, loadStr, meaning, repsStr)
            } else {
                val ratingStr = record.rating?.let { stringResource(it.labelRes()) } ?: ""
                stringResource(R.string.summary_set_chip_done, loadStr, meaning, repsStr, ratingStr)
            }
        }
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isPain) colors.painBg else colors.bgSubtle)
            .border(1.dp, if (isPain) colors.painBorder else colors.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isPain) colors.painInk else colors.ink,
        )
    }
}
