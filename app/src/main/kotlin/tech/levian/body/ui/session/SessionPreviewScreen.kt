package tech.levian.body.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.components.LoadMeaningText
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziIcons
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Modern Session Preview screen:
 * - FULL / SHORT pill switcher
 * - Suggested start photo
 * - Simple 3-set exercise list with same-muscle "Change Exercise" button
 * - Sticky bottom dock with both start options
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
    startPhotoTaken: Boolean = false,
    onTakeStartPhoto: (() -> Unit)? = null,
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
        // Modern Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgElev)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onBack,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = BadansaziIcons.ArrowForwardRtl,
                        contentDescription = null,
                        tint = colors.ink,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.preview_back),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.Start, modifier = Modifier.weight(1f)) {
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Pill Variant toggle (FULL vs SHORT)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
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

            StartPhotoCard(
                enabled = effectiveSlots.isNotEmpty() && preview.deloadOffer == null,
                photoTaken = startPhotoTaken,
                onTakePhoto = onTakeStartPhoto ?: onStart,
            )

            if (errorMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.painBg)
                        .border(1.dp, colors.painBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                ) {
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                }
            }

            preview.deloadOffer?.let { offer ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                        .padding(16.dp)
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
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.warnBg)
                        .border(1.dp, colors.warnBorder.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = BadansaziIcons.AlertTriangle,
                        contentDescription = null,
                        tint = colors.warnInk,
                        modifier = Modifier.size(16.dp),
                    )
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
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.painBg)
                        .border(1.dp, colors.painBorder.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                        .testTag("preview_pain_followups"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                            shape = RoundedCornerShape(12.dp),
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
                                            shape = RoundedCornerShape(12.dp),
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
                                        shape = RoundedCornerShape(12.dp),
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

            // Dynamic WarmupPlan card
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
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                        .testTag("preview_warmup_card"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = BadansaziIcons.Flame,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.warmup_preview_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                    }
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
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.painBg)
                        .border(1.dp, colors.painBorder, RoundedCornerShape(18.dp))
                        .padding(16.dp),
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
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                        .padding(14.dp),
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

        val canStart = effectiveSlots.isNotEmpty() && preview.deloadOffer == null
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgDock)
                .border(1.dp, colors.border)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            BadansaziPrimaryButton(
                text = stringResource(
                    if (startPhotoTaken) R.string.preview_start_session else R.string.preview_start_with_photo,
                ),
                icon = if (startPhotoTaken) BadansaziIcons.Play else BadansaziIcons.Camera,
                enabled = canStart,
                onClick = if (startPhotoTaken) onStart else onTakeStartPhoto ?: onStart,
                modifier = Modifier.testTag("preview_start_button"),
            )
            if (!startPhotoTaken && onTakeStartPhoto != null) {
                BadansaziSecondaryButton(
                    text = stringResource(R.string.skip_start_photo),
                    enabled = canStart,
                    onClick = onStart,
                    modifier = Modifier.testTag("preview_skip_photo"),
                )
            }
        }
    }
}

@Composable
private fun StartPhotoCard(
    enabled: Boolean,
    photoTaken: Boolean,
    onTakePhoto: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val bg = if (photoTaken) colors.easyBg else colors.accentSoft
    val borderColor = if (photoTaken) colors.easyBorder.copy(alpha = 0.6f) else colors.accent.copy(alpha = 0.5f)
    val accentTint = if (photoTaken) colors.easyInk else colors.accent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(1.2.dp, borderColor, RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("preview_photo_card"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(accentTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (photoTaken) BadansaziIcons.CheckCircle else BadansaziIcons.Camera,
                contentDescription = null,
                tint = accentTint,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(
                    if (photoTaken) R.string.preview_photo_done_title else R.string.preview_photo_suggested_title,
                ),
                style = MaterialTheme.typography.titleSmall,
                color = if (photoTaken) colors.easyInk else colors.ink,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = stringResource(
                    if (photoTaken) R.string.preview_photo_done_body else R.string.preview_photo_suggested_body,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (photoTaken) colors.easyInk.copy(alpha = 0.85f) else colors.inkMuted,
            )
        }
        Surface(
            enabled = enabled,
            onClick = onTakePhoto,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("preview_take_photo_button"),
            shape = RoundedCornerShape(999.dp),
            color = if (photoTaken) colors.bgElev else colors.accent,
            border = if (photoTaken) BorderStroke(1.dp, colors.easyBorder) else null,
        ) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(
                        if (photoTaken) R.string.preview_photo_retake_btn else R.string.preview_photo_take_btn,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (photoTaken) colors.easyInk else colors.accentInk,
                    fontWeight = FontWeight.Bold,
                )
            }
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
            .heightIn(min = 46.dp)
            .testTag(tag),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.bgElev else colors.bgSubtle,
        shadowElevation = if (selected) 2.dp else 0.dp,
        border = if (selected) BorderStroke(1.dp, colors.border) else null,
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
            .clip(RoundedCornerShape(18.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Numbered circular badge
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatPersianInt(displayIndex),
                style = MaterialTheme.typography.titleSmall,
                color = colors.accent,
                fontWeight = FontWeight.Black,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .let { mod ->
                    if (onOpenExercise != null) {
                        mod
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenExercise)
                            .testTag("preview_exercise_${slot.exercise.id}")
                    } else mod
                },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = slot.exercise.nameFa,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.bgSubtle)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stringResource(slot.exercise.primaryMuscle.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.preview_slot_sets_normal,
                        formatPersianInt(slot.plannedSets),
                        formatPersianInt(slot.exercise.repMin),
                        formatPersianInt(slot.exercise.repMax),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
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
                .heightIn(min = 44.dp)
                .testTag("preview_swap_${slot.order}"),
            shape = RoundedCornerShape(12.dp),
            color = colors.bgSubtle,
            border = BorderStroke(1.dp, colors.border),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = BadansaziIcons.Swap,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.preview_machine_busy),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    maxLines = 1,
                )
            }
        }
    }
}
