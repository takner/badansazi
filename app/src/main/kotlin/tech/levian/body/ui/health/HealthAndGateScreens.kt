package tech.levian.body.ui.health

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.SELECTABLE_MOVEMENT_LIMITS
import tech.levian.body.ui.format.exampleRes
import tech.levian.body.ui.format.formatPersianInt
import tech.levian.body.ui.format.labelRes
import tech.levian.body.ui.format.toPersianDigits
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Reusable card explaining why the training gate is closed and what to do next (HLT-02, HLT-09, HLT-10).
 * Includes explicit copy for current-pain and related-surgery holds so upcoming NeedsSpecialistLimits
 * fields wire directly into this block.
 */
@Composable
fun ClosedGateCard(
    gate: TrainingGate,
    screening: HealthScreening,
    onConfirmClearance: () -> Unit,
    onOpenSpecialistLimits: () -> Unit,
    onEditHealthAnswers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val hasCurrentPain = screening.answers.currentPain != null && screening.answers.currentPain != HealthAnswer.NO
    val hasRelatedSurgery = screening.answers.relatedSurgery != null && screening.answers.relatedSurgery != HealthAnswer.NO

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.painBg)
            .border(1.5.dp, colors.painBorder, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("closed_gate_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (gate) {
            is TrainingGate.Blocked -> {
                Text(
                    text = stringResource(R.string.gate_blocked_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.painInk,
                )
                Text(
                    text = stringResource(R.string.gate_blocked_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.painInk,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    gate.redFlags.forEach { flag ->
                        val ans = screening.answers.redFlags[flag]
                        val ansLabel = ans?.let { " (${stringResource(it.labelRes())})" } ?: ""
                        Text(
                            text = "• ${stringResource(flag.labelRes())}$ansLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.painInk,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (gate.pregnancy) {
                        Text(
                            text = "• ${stringResource(HealthTag.PREGNANCY.labelRes())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.painInk,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                BadansaziPrimaryButton(
                    text = stringResource(R.string.gate_blocked_confirm_clearance),
                    onClick = onConfirmClearance,
                    modifier = Modifier.testTag("gate_confirm_clearance_button"),
                )
                BadansaziSecondaryButton(
                    text = stringResource(R.string.gate_edit_health_answers),
                    onClick = onEditHealthAnswers,
                    modifier = Modifier.testTag("gate_edit_answers_button"),
                )
            }

            is TrainingGate.NeedsSpecialistLimits -> {
                val painBlocked = gate.currentPain || hasCurrentPain
                val surgeryBlocked = gate.relatedSurgery || hasRelatedSurgery
                val titleRes = if (painBlocked && gate.tags.isEmpty()) {
                    R.string.gate_current_pain_blocked_title
                } else {
                    R.string.gate_specialist_title
                }
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.painInk,
                )
                if (painBlocked) {
                    Text(
                        text = stringResource(R.string.gate_current_pain_blocked_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.painInk,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (surgeryBlocked) {
                    Text(
                        text = stringResource(R.string.gate_surgery_blocked_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.painInk,
                    )
                }
                if (gate.tags.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.gate_specialist_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.painInk,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        gate.tags.forEach { tag ->
                            val ans = screening.answers.conditions[tag]
                            val ansLabel = ans?.let { " (${stringResource(it.labelRes())})" } ?: ""
                            Text(
                                text = "• ${stringResource(tag.labelRes())}$ansLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.painInk,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                BadansaziPrimaryButton(
                    text = stringResource(R.string.gate_set_specialist_limits),
                    onClick = onOpenSpecialistLimits,
                    modifier = Modifier.testTag("gate_set_limits_button"),
                )
                BadansaziSecondaryButton(
                    text = stringResource(R.string.gate_edit_health_answers),
                    onClick = onEditHealthAnswers,
                    modifier = Modifier.testTag("gate_edit_answers_button"),
                )
            }

            TrainingGate.NeedsScreening -> {
                if (screening.answers.complete && (hasCurrentPain || hasRelatedSurgery)) {
                    Text(
                        text = stringResource(
                            if (hasCurrentPain) R.string.gate_current_pain_blocked_title
                            else R.string.gate_specialist_title,
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.painInk,
                    )
                    if (hasCurrentPain) {
                        Text(
                            text = stringResource(R.string.gate_current_pain_blocked_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.painInk,
                        )
                    }
                    if (hasRelatedSurgery) {
                        Text(
                            text = stringResource(R.string.gate_surgery_blocked_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.painInk,
                        )
                    }
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.gate_set_specialist_limits),
                        onClick = onOpenSpecialistLimits,
                        modifier = Modifier.testTag("gate_set_limits_button"),
                    )
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.gate_edit_health_answers),
                        onClick = onEditHealthAnswers,
                        modifier = Modifier.testTag("gate_edit_answers_button"),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.gate_closed),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.painInk,
                    )
                    Text(
                        text = stringResource(R.string.home_gate_closed_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.painInk,
                    )
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.gate_edit_health_answers),
                        onClick = onEditHealthAnswers,
                        modifier = Modifier.testTag("gate_edit_answers_button"),
                    )
                }
            }

            TrainingGate.Open -> Unit
        }
    }
}

enum class HealthTab { LIMITS, QUESTIONNAIRE }

/**
 * Full Health & Movement Limits management screen (HLT-01..HLT-10).
 * Allows editing movement limits (with owner vs specialist source) and editing all 3-state health answers.
 */
@Composable
fun HealthManagementScreen(
    gate: TrainingGate,
    screening: HealthScreening,
    initialTab: HealthTab = HealthTab.LIMITS,
    initialFromSpecialist: Boolean = false,
    today: LocalDate,
    onUpdateAnswers: (HealthAnswers) -> Unit,
    onSaveMovementLimits: (tags: Set<BioTag>, fromSpecialist: Boolean, noteFa: String?) -> Unit,
    onConfirmClearance: (LocalDate) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var fromSpecialist by remember(initialFromSpecialist) { mutableStateOf(initialFromSpecialist) }

    val existingForSource = remember(screening.limits, fromSpecialist) {
        screening.limits.lastOrNull { it.fromSpecialist == fromSpecialist }
    }
    var selectedLimits by remember(existingForSource, fromSpecialist) {
        mutableStateOf(existingForSource?.tags.orEmpty() - BioTag.FLOOR_CONTACT)
    }
    var limitNote by remember(existingForSource, fromSpecialist) {
        mutableStateOf(existingForSource?.noteFa.orEmpty())
    }
    var savedBanner by remember { mutableStateOf(false) }

    var draftAnswers by remember(screening.answers) { mutableStateOf(screening.answers) }
    val scope = rememberCoroutineScope()
    val healthRequesters = remember { allHealthQuestionKeys().associateWith { BringIntoViewRequester() } }
    var highlightedHealthKey by remember { mutableStateOf<String?>(null) }

    val fastingWarning = screening.answers.conditions[HealthTag.DIABETES]?.let { it != HealthAnswer.NO } == true ||
        screening.answers.conditions[HealthTag.GLUCOSE_LOWERING_MED]?.let { it != HealthAnswer.NO } == true

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("health_management_screen"),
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
                    .testTag("health_back_button"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.preview_back), style = MaterialTheme.typography.labelMedium, color = colors.ink)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.health_screen_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                )
                Text(
                    text = stringResource(
                        if (gate == TrainingGate.Open) R.string.health_status_open else R.string.health_status_closed,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (gate == TrainingGate.Open) colors.easyInk else colors.painInk,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

        // Tab switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bgSubtle)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HealthTabButton(
                label = stringResource(R.string.health_tab_limits),
                selected = activeTab == HealthTab.LIMITS,
                tag = "health_tab_limits",
                onClick = { activeTab = HealthTab.LIMITS },
                modifier = Modifier.weight(1f),
            )
            HealthTabButton(
                label = stringResource(R.string.health_tab_questionnaire),
                selected = activeTab == HealthTab.QUESTIONNAIRE,
                tag = "health_tab_questionnaire",
                onClick = { activeTab = HealthTab.QUESTIONNAIRE },
                modifier = Modifier.weight(1f),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!screening.rulesReviewed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.warnBg)
                        .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.notice_unreviewed_rules),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warnInk,
                    )
                }
            }

            if (fastingWarning) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.warnBg)
                        .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.notice_discuss_fasting),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warnInk,
                    )
                }
            }

            screening.clearanceDate?.let { date ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.easyBg)
                        .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.gate_blocked_cleared_note, toPersianDigits(date.toString())),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.easyInk,
                    )
                }
            }

            if (gate != TrainingGate.Open && activeTab == HealthTab.LIMITS) {
                ClosedGateCard(
                    gate = gate,
                    screening = screening,
                    onConfirmClearance = { onConfirmClearance(today) },
                    onOpenSpecialistLimits = {
                        fromSpecialist = true
                        activeTab = HealthTab.LIMITS
                    },
                    onEditHealthAnswers = { activeTab = HealthTab.QUESTIONNAIRE },
                )
            }

            if (savedBanner) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.easyBg)
                        .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                        .testTag("limits_saved_banner"),
                ) {
                    Text(
                        text = stringResource(R.string.limits_saved_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.easyInk,
                    )
                }
            }

            when (activeTab) {
                HealthTab.LIMITS -> {
                    Text(
                        text = stringResource(R.string.limits_section_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.limits_section_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )

                    // Source toggle: Owner vs Specialist (HLT-07, HLT-09, HLT-10)
                    Text(
                        text = stringResource(R.string.limits_source_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SourceChip(
                            label = stringResource(R.string.limits_source_owner),
                            selected = !fromSpecialist,
                            tag = "limits_source_owner",
                            onClick = { fromSpecialist = false },
                            modifier = Modifier.weight(1f),
                        )
                        SourceChip(
                            label = stringResource(R.string.limits_source_specialist),
                            selected = fromSpecialist,
                            tag = "limits_source_specialist",
                            onClick = { fromSpecialist = true },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Selectable BioTags (excluding FLOOR_CONTACT which is always enforced)
                    SELECTABLE_MOVEMENT_LIMITS.forEach { tag ->
                        val checked = tag in selectedLimits
                        Surface(
                            onClick = {
                                selectedLimits = if (checked) selectedLimits - tag else selectedLimits + tag
                                savedBanner = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("limit_tag_${tag.name}"),
                            shape = RoundedCornerShape(10.dp),
                            color = if (checked) colors.accentSoft else colors.bgElev,
                            border = BorderStroke(
                                if (checked) 1.5.dp else 1.dp,
                                if (checked) colors.accent else colors.border,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(tag.labelRes()),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.ink,
                                        fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                    )
                                    Text(
                                        text = stringResource(tag.exampleRes()),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.inkMuted,
                                    )
                                }
                                Text(
                                    text = if (checked) "✓" else "",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.accent,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.limits_note_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkMuted,
                        )
                        OutlinedTextField(
                            value = limitNote,
                            onValueChange = { limitNote = toPersianDigits(it, numericPunctuation = false) },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.limits_note_placeholder),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkFaint,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("limits_note_input"),
                            shape = RoundedCornerShape(8.dp),
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                }

                HealthTab.QUESTIONNAIRE -> {
                    HealthQuestionnaireForm(
                        answers = draftAnswers,
                        onAnswersChange = { updated ->
                            draftAnswers = updated
                            if (highlightedHealthKey != null && updated.firstUnansweredKey() != highlightedHealthKey) {
                                highlightedHealthKey = null
                            }
                        },
                        showUnreviewedNotice = false,
                        requesters = healthRequesters,
                        highlightedKey = highlightedHealthKey,
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
        }

        // Sticky bottom save button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgDock)
                .border(1.dp, colors.border)
                .navigationBarsPadding()
                .imePadding()
                .padding(14.dp),
        ) {
            when (activeTab) {
                HealthTab.LIMITS -> {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.limits_save),
                        onClick = {
                            onSaveMovementLimits(
                                selectedLimits,
                                fromSpecialist,
                                limitNote.trim().ifEmpty { null },
                            )
                            savedBanner = true
                        },
                        modifier = Modifier.testTag("limits_save_button"),
                    )
                }
                HealthTab.QUESTIONNAIRE -> {
                    val remaining = draftAnswers.remainingUnansweredCount()
                    if (draftAnswers.complete) {
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.onb_health_save_continue),
                            onClick = {
                                onUpdateAnswers(draftAnswers)
                                activeTab = HealthTab.LIMITS
                            },
                            modifier = Modifier.testTag("health_save_answers_button"),
                        )
                    } else {
                        BadansaziSecondaryButton(
                            text = stringResource(
                                R.string.onb_health_remaining_button,
                                formatPersianInt(remaining),
                            ),
                            onClick = {
                                val firstOpen = draftAnswers.firstUnansweredKey()
                                highlightedHealthKey = firstOpen
                                if (firstOpen != null) {
                                    scope.launch { healthRequesters[firstOpen]?.bringIntoView() }
                                }
                            },
                            modifier = Modifier.testTag("health_save_answers_button"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthTabButton(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 46.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.bgElev else colors.bgSubtle,
        border = if (selected) BorderStroke(1.5.dp, colors.borderStrong) else null,
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) colors.ink else colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SourceChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.accent else colors.bgElev,
        border = BorderStroke(1.5.dp, if (selected) colors.accent else colors.border),
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.accentInk else colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
