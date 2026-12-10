package tech.levian.body.ui.history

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.ZoneId
import tech.levian.body.R
import tech.levian.body.model.SessionStatus
import tech.levian.body.model.SessionSummary
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Session history screen showing all finished sessions (newest first) with Jalali dates,
 * completion status, work sets/reps, pain badges, and one-tap drill-down into details.
 */
@Composable
fun HistoryScreen(
    sessions: List<SessionSummary>,
    onOpenSession: (SessionSummary) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    zoneId: ZoneId = ZoneId.systemDefault(),
) {
    val colors = BadansaziThemeTokens.colors

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("history_screen"),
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
                    .testTag("history_back_button"),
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
            Text(
                text = stringResource(R.string.history_screen_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (sessions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                        .padding(18.dp)
                        .testTag("history_empty_card"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.history_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.history_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted,
                    )
                }
            } else {
                sessions.forEach { summary ->
                    HistorySessionCard(
                        summary = summary,
                        zoneId = zoneId,
                        onClick = { onOpenSession(summary) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistorySessionCard(
    summary: SessionSummary,
    zoneId: ZoneId,
    onClick: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val durationMinutes = Duration.between(summary.startedAt, summary.endedAt).toMinutes().coerceAtLeast(1L).toInt()
    val isCompleted = summary.status == SessionStatus.COMPLETED
    val statusText = stringResource(
        when (summary.status) {
            SessionStatus.COMPLETED -> R.string.history_status_completed
            SessionStatus.INCOMPLETE -> R.string.history_status_incomplete
            SessionStatus.ACTIVE -> R.string.history_status_active
        },
    )

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_session_${summary.id}"),
        shape = RoundedCornerShape(12.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(summary.type.labelRes()),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isCompleted) colors.easyBg else colors.warnBg)
                        .border(1.dp, if (isCompleted) colors.easyBorder else colors.warnBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isCompleted) colors.easyInk else colors.warnInk,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Text(
                text = "${formatJalaliDateTime(summary.endedAt, zoneId)} · ${stringResource(summary.variant.labelRes())} · ${stringResource(R.string.history_card_duration, formatPersianInt(durationMinutes))}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.history_card_stats,
                        formatPersianInt(summary.doneWorkSets),
                        formatPersianInt(summary.plannedWorkSets),
                        formatPersianInt(summary.workReps),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                )
                if (summary.painEvents.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.painBg)
                            .border(1.dp, colors.painBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.history_card_pain_badge, formatPersianInt(summary.painEvents.size)),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.painInk,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
