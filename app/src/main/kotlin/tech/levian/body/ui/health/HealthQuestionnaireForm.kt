package tech.levian.body.ui.health

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.model.HealthAnswer
import tech.levian.body.model.HealthAnswers
import tech.levian.body.model.HealthTag
import tech.levian.body.model.RedFlag
import tech.levian.body.ui.format.formatPersianInt
import tech.levian.body.ui.format.labelRes
import tech.levian.body.ui.theme.BadansaziThemeTokens

/** All health question keys in exact visual order. */
internal fun allHealthQuestionKeys(): List<String> = buildList {
    RedFlag.entries.forEach { add("redflag_${it.name}") }
    add("health_current_pain")
    add("health_related_surgery")
    HealthTag.entries.forEach { add("condition_${it.name}") }
}

/** Number of remaining unanswered health questions. */
fun HealthAnswers.remainingUnansweredCount(): Int {
    val total = RedFlag.entries.size + HealthTag.entries.size + 2
    val answered = redFlags.size +
        conditions.size +
        (if (currentPain != null) 1 else 0) +
        (if (relatedSurgery != null) 1 else 0)
    return (total - answered).coerceAtLeast(0)
}

/** Key of the first unanswered question in visual order, or null when complete. */
fun HealthAnswers.firstUnansweredKey(): String? {
    RedFlag.entries.firstOrNull { it !in redFlags }?.let { return "redflag_${it.name}" }
    if (currentPain == null) return "health_current_pain"
    if (relatedSurgery == null) return "health_related_surgery"
    HealthTag.entries.firstOrNull { it !in conditions }?.let { return "condition_${it.name}" }
    return null
}

/**
 * Structured three-state health questionnaire (HLT-01, HLT-08).
 * - Never preselects answers; missing keys remain unanswered until tapped.
 * - Includes explicit one-tap section helpers ("None of these") for fast entry without preselection.
 * - Zero free-text fields.
 */
@Composable
fun HealthQuestionnaireForm(
    answers: HealthAnswers,
    onAnswersChange: (HealthAnswers) -> Unit,
    showUnreviewedNotice: Boolean,
    modifier: Modifier = Modifier,
    requesters: Map<String, BringIntoViewRequester> = emptyMap(),
    highlightedKey: String? = null,
) {
    val colors = BadansaziThemeTokens.colors
    val totalCount = RedFlag.entries.size + HealthTag.entries.size + 2
    val answeredCount = answers.redFlags.size +
        answers.conditions.size +
        (if (answers.currentPain != null) 1 else 0) +
        (if (answers.relatedSurgery != null) 1 else 0)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("health_questionnaire_form"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showUnreviewedNotice) {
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

        // Progress indicator for answered questions (stacked cleanly for 130% font scale)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(
                    R.string.onb_health_progress,
                    formatPersianInt(answeredCount),
                    formatPersianInt(totalCount),
                ),
                style = MaterialTheme.typography.titleSmall,
                color = if (answers.complete) colors.easyInk else colors.accent,
                modifier = Modifier.testTag("health_answered_count"),
            )
            if (!answers.complete) {
                Text(
                    text = stringResource(R.string.onb_health_incomplete_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                )
            }
        }

        // Section 1: Red Flags (6 items)
        SectionHeaderWithQuickNo(
            title = stringResource(R.string.health_section_red_flags),
            hasUnanswered = answers.redFlags.size < RedFlag.entries.size,
            quickButtonTag = "health_redflags_none_remaining",
            onMarkRemainingNo = {
                val filled = RedFlag.entries.associateWith { answers.redFlags[it] ?: HealthAnswer.NO }
                onAnswersChange(answers.copy(redFlags = filled))
            },
        )
        RedFlag.entries.forEach { flag ->
            val key = "redflag_${flag.name}"
            ThreeStateQuestionRow(
                label = stringResource(flag.labelRes()),
                selected = answers.redFlags[flag],
                keyPrefix = key,
                isUrgent = true,
                highlighted = highlightedKey == key && answers.redFlags[flag] == null,
                requester = requesters[key],
                onSelect = { ans ->
                    onAnswersChange(answers.copy(redFlags = answers.redFlags + (flag to ans)))
                },
            )
        }

        // Section 2: Current pain & related surgery (2 items)
        Text(
            text = stringResource(R.string.health_section_current),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            modifier = Modifier.padding(top = 4.dp),
        )
        ThreeStateQuestionRow(
            label = stringResource(R.string.health_q_current_pain),
            selected = answers.currentPain,
            keyPrefix = "health_current_pain",
            isUrgent = false,
            highlighted = highlightedKey == "health_current_pain" && answers.currentPain == null,
            requester = requesters["health_current_pain"],
            onSelect = { ans -> onAnswersChange(answers.copy(currentPain = ans)) },
        )
        ThreeStateQuestionRow(
            label = stringResource(R.string.health_q_related_surgery),
            selected = answers.relatedSurgery,
            keyPrefix = "health_related_surgery",
            isUrgent = false,
            highlighted = highlightedKey == "health_related_surgery" && answers.relatedSurgery == null,
            requester = requesters["health_related_surgery"],
            onSelect = { ans -> onAnswersChange(answers.copy(relatedSurgery = ans)) },
        )

        // Section 3: Conditions (12 HealthTags)
        SectionHeaderWithQuickNo(
            title = stringResource(R.string.health_section_conditions),
            hasUnanswered = answers.conditions.size < HealthTag.entries.size,
            quickButtonTag = "health_conditions_none_remaining",
            onMarkRemainingNo = {
                val filled = HealthTag.entries.associateWith { answers.conditions[it] ?: HealthAnswer.NO }
                onAnswersChange(answers.copy(conditions = filled))
            },
        )
        HealthTag.entries.forEach { tag ->
            val key = "condition_${tag.name}"
            ThreeStateQuestionRow(
                label = stringResource(tag.labelRes()),
                selected = answers.conditions[tag],
                keyPrefix = key,
                isUrgent = tag == HealthTag.PREGNANCY,
                highlighted = highlightedKey == key && answers.conditions[tag] == null,
                requester = requesters[key],
                onSelect = { ans ->
                    onAnswersChange(answers.copy(conditions = answers.conditions + (tag to ans)))
                },
            )
        }
    }
}

@Composable
private fun SectionHeaderWithQuickNo(
    title: String,
    hasUnanswered: Boolean,
    quickButtonTag: String,
    onMarkRemainingNo: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
        if (hasUnanswered) {
            Surface(
                onClick = onMarkRemainingNo,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(quickButtonTag),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.borderStrong),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.health_mark_remaining_no),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThreeStateQuestionRow(
    label: String,
    selected: HealthAnswer?,
    keyPrefix: String,
    isUrgent: Boolean,
    highlighted: Boolean,
    requester: BringIntoViewRequester?,
    onSelect: (HealthAnswer) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val rowBorder = when {
        highlighted -> colors.accent
        selected == null -> colors.border
        selected == HealthAnswer.NO -> colors.border
        isUrgent -> colors.painBorder
        else -> colors.warnBorder
    }
    val rowBg = if (highlighted) colors.accentSoft else colors.bgElev
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (requester != null) Modifier.bringIntoViewRequester(requester) else Modifier)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .border(if (highlighted) 2.dp else 1.dp, rowBorder, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .testTag("question_row_$keyPrefix"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
            fontWeight = FontWeight.Medium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(HealthAnswer.NO, HealthAnswer.YES, HealthAnswer.UNKNOWN).forEach { option ->
                val isSelected = selected == option
                val bg = when {
                    !isSelected -> colors.bgSubtle
                    option == HealthAnswer.NO -> colors.easyBg
                    option == HealthAnswer.YES && isUrgent -> colors.painBg
                    else -> colors.warnBg
                }
                val border = when {
                    !isSelected -> colors.border
                    option == HealthAnswer.NO -> colors.easyBorder
                    option == HealthAnswer.YES && isUrgent -> colors.painBorder
                    else -> colors.warnBorder
                }
                val fg = when {
                    !isSelected -> colors.inkMuted
                    option == HealthAnswer.NO -> colors.easyInk
                    option == HealthAnswer.YES && isUrgent -> colors.painInk
                    else -> colors.warnInk
                }
                Surface(
                    onClick = { onSelect(option) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("${keyPrefix}_${option.name}"),
                    shape = RoundedCornerShape(8.dp),
                    color = bg,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, border),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(option.labelRes()),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
