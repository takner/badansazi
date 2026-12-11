package tech.levian.body.ui.session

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.components.LoadMeaningText
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Session preview screen: switch FULL / SHORT variant, swap busy equipment,
 * inspect health notices & removed slots, and start the session.
 */
@Composable
fun SessionPreviewScreen(
    preview: SessionPreview,
    swaps: Map<Int, Exercise>,
    equipment: List<Equipment>,
    dumbbellMode: DumbbellEntryMode,
    errorMessage: String?,
    exerciseName: (String) -> String,
    equipmentName: (String) -> String,
    onSelectVariant: (SessionVariant) -> Unit,
    onRequestSwap: (PlannedSlot) -> Unit,
    onAnswerDeload: (DeloadOffer, Boolean) -> Unit = { _, _ -> },
    onAnswerStillInPain: (exerciseId: String, yes: Boolean) -> Unit = { _, _ -> },
    onReactivateManually: (exerciseId: String) -> Unit = {},
    onOpenExercise: ((String) -> Unit)? = null,
    onStart: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val effectiveSlots = preview.slots.map { slot ->
        val swapped = swaps[slot.order]
        if (swapped != null) slot.copy(exercise = swapped) else slot
    }
    val totalWorkSets = effectiveSlots.sumOf { it.plannedSets }
    val equipmentNames = effectiveSlots
        .map { slot -> equipment.firstOrNull { it.id == slot.equipmentId }?.nameFa ?: equipmentName(slot.exercise.equipmentType) }
        .distinct()
        .joinToString("، ")

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("preview_screen"),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgElev)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onBack,
                modifier = Modifier.heightIn(min = 44.dp),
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
            Column(horizontalAlignment = Alignment.Start, modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    text = stringResource(R.string.preview_title, stringResource(preview.type.labelRes())),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        R.string.home_session_meta,
                        formatPersianInt(effectiveSlots.size),
                        formatPersianInt(totalWorkSets),
                        formatDurationRange(preview.durationMinutes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

        // Scrollable content
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Variant toggle (FULL vs SHORT)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.bgSubtle)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                VariantTab(
                    title = stringResource(R.string.session_variant_full),
                    selected = preview.variant == SessionVariant.FULL,
                    onClick = { onSelectVariant(SessionVariant.FULL) },
                    tag = "variant_full",
                    modifier = Modifier.weight(1f),
                )
                VariantTab(
                    title = stringResource(R.string.preview_short_hint),
                    selected = preview.variant == SessionVariant.SHORT,
                    onClick = { onSelectVariant(SessionVariant.SHORT) },
                    tag = "variant_short",
                    modifier = Modifier.weight(1f),
                )
            }

            if (errorMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.painBg)
                        .border(1.5.dp, colors.painBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                ) {
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                }
            }

            preview.deloadOffer?.let { offer ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentSoft)
                        .border(1.5.dp, colors.accent, RoundedCornerShape(12.dp))
                        .padding(14.dp)
                        .testTag("preview_deload_offer_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.deload_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(
                            when (offer.cause) {
                                DeloadCause.HARD_SETS_AND_REGRESSIONS -> R.string.deload_hard
                                DeloadCause.TRAINING_WEEKS -> R.string.deload_weeks
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.ink,
                    )
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.deload_accept),
                        onClick = { onAnswerDeload(offer, true) },
                        modifier = Modifier.testTag("deload_accept_button"),
                    )
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.deload_decline),
                        onClick = { onAnswerDeload(offer, false) },
                        modifier = Modifier.testTag("deload_decline_button"),
                    )
                }
            }

            if (preview.deload != null && preview.deloadOffer == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("preview_deload_active_banner"),
                ) {
                    Text(
                        text = stringResource(
                            when (preview.deload!!) {
                                DeloadCause.HARD_SETS_AND_REGRESSIONS -> R.string.deload_active_banner_hard
                                DeloadCause.TRAINING_WEEKS -> R.string.deload_active_banner_weeks
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Health notices
            preview.healthNotices.forEach { notice ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.warnBg)
                        .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(notice.labelRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warnInk,
                    )
                }
            }

            // Pain follow-ups from previous sessions
            if (preview.painFollowUps.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.painBg)
                        .border(1.5.dp, colors.painBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                        .testTag("preview_pain_followups"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.pain_followup_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.painInk,
                    )
                    preview.painFollowUps.forEach { followUp ->
                        val name = exerciseName(followUp.exerciseId)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            when (followUp.kind) {
                                PainFollowUpKind.ASK_IF_STILL_IN_PAIN -> {
                                    Text(
                                        text = "• ${stringResource(R.string.pain_followup_ask, name)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.painInk,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            onClick = { onAnswerStillInPain(followUp.exerciseId, true) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 44.dp)
                                                .testTag("pain_followup_yes_${followUp.exerciseId}"),
                                            shape = RoundedCornerShape(8.dp),
                                            color = colors.bgElev,
                                            border = BorderStroke(1.dp, colors.painBorder),
                                        ) {
                                            Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = stringResource(R.string.pain_followup_yes),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = colors.painInk,
                                                )
                                            }
                                        }
                                        Surface(
                                            onClick = { onAnswerStillInPain(followUp.exerciseId, false) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 44.dp)
                                                .testTag("pain_followup_no_${followUp.exerciseId}"),
                                            shape = RoundedCornerShape(8.dp),
                                            color = colors.easyBg,
                                            border = BorderStroke(1.dp, colors.easyBorder),
                                        ) {
                                            Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = stringResource(R.string.pain_followup_no),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = colors.easyInk,
                                                )
                                            }
                                        }
                                    }
                                }
                                PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN -> {
                                    Text(
                                        text = "• ${stringResource(R.string.pain_followup_clinician, name)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.painInk,
                                    )
                                    Surface(
                                        onClick = { onReactivateManually(followUp.exerciseId) },
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("pain_followup_reactivate_${followUp.exerciseId}"),
                                        shape = RoundedCornerShape(8.dp),
                                        color = colors.bgElev,
                                        border = BorderStroke(1.dp, colors.painBorder),
                                    ) {
                                        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                            Text(
                                                text = stringResource(R.string.pain_followup_reactivate),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = colors.painInk,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Dynamic WarmupPlan card (filtered by health & equipment)
            preview.warmup?.let { warmupPlan ->
                val activityLabels = warmupPlan.activities.map { stringResource(it.labelRes()) }
                val cardioLine = if (activityLabels.isNotEmpty()) {
                    stringResource(
                        R.string.warmup_cardio_plan_body,
                        formatPersianInt(warmupPlan.cardioMinutes),
                        activityLabels.joinToString(" یا "),
                    )
                } else {
                    stringResource(R.string.warmup_cardio_fallback_body)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                        .testTag("preview_warmup_card"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.warmup_preview_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                    Text(
                        text = cardioLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                    if (warmupPlan.ramp.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.warmup_preview_ramp,
                                formatPersianInt(warmupPlan.ramp.size),
                                warmupPlan.slot.exercise.nameFa,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accent,
                        )
                    }
                }
            }

            if (equipmentNames.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.preview_equipment_summary, equipmentNames),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
            }

            if (effectiveSlots.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.painBg)
                        .border(1.5.dp, colors.painBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.preview_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.painInk,
                    )
                    Text(
                        text = stringResource(R.string.preview_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.painInk,
                    )
                }
            } else {
                effectiveSlots.forEachIndexed { index, slot ->
                    val gear = equipment.firstOrNull { it.id == slot.equipmentId }
                    PreviewSlotRow(
                        displayIndex = index + 1,
                        slot = slot,
                        barWeightGrams = gear?.barWeightGrams,
                        dumbbellMode = dumbbellMode,
                        onOpenExercise = onOpenExercise?.let { open -> { open(slot.exercise.id) } },
                        onSwap = { onRequestSwap(slot) },
                    )
                }
            }

            if (preview.removed.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.preview_removed_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                    preview.removed.forEach { removed ->
                        val reason = formatReason(removed.reason, exerciseName, equipmentName)
                        Text(
                            text = "• ${exerciseName(removed.exerciseId)}: $reason",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                }
            }
        }

        // Sticky start dock
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgDock)
                .border(1.dp, colors.border)
                .navigationBarsPadding()
                .padding(14.dp),
        ) {
            BadansaziPrimaryButton(
                text = stringResource(R.string.preview_start_session),
                enabled = effectiveSlots.isNotEmpty() && preview.deloadOffer == null,
                onClick = onStart,
                modifier = Modifier.testTag("preview_start_button"),
            )
        }
    }
}

@Composable
private fun VariantTab(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.bgElev else colors.bgSubtle,
        border = if (selected) BorderStroke(1.5.dp, colors.borderStrong) else null,
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                color = if (selected) colors.ink else colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PreviewSlotRow(
    displayIndex: Int,
    slot: PlannedSlot,
    barWeightGrams: Int?,
    dumbbellMode: DumbbellEntryMode,
    onOpenExercise: (() -> Unit)?,
    onSwap: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .let { mod ->
                    if (onOpenExercise != null) {
                        mod
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenExercise)
                            .testTag("preview_exercise_${slot.exercise.id}")
                    } else mod
                },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${formatPersianInt(displayIndex)}. ${slot.exercise.nameFa}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            val pattern = slot.clusterPattern
            Text(
                text = if (pattern != null) {
                    stringResource(
                        R.string.preview_slot_sets_cluster,
                        formatPersianInt(slot.plannedSets),
                        formatClusterReps(pattern),
                    )
                } else {
                    stringResource(
                        R.string.preview_slot_sets_normal,
                        formatPersianInt(slot.plannedSets),
                        formatPersianInt(slot.exercise.repMin),
                        formatPersianInt(slot.exercise.repMax),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
            if (pattern != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.clusterSoft)
                        .border(1.dp, colors.clusterAccent, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.preview_cluster_badge, formatClusterReps(pattern)),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.clusterAccent,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            LoadMeaningText(
                loadType = slot.exercise.loadType,
                implementCount = slot.exercise.implementCount,
                dumbbellMode = dumbbellMode,
                barWeightGrams = barWeightGrams,
                emphasized = false,
            )
        }

        Surface(
            onClick = onSwap,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("preview_swap_${slot.order}"),
            shape = RoundedCornerShape(8.dp),
            color = colors.bgSubtle,
            border = BorderStroke(1.dp, colors.border),
        ) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.preview_machine_busy),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    maxLines = 2,
                )
            }
        }
    }
}
