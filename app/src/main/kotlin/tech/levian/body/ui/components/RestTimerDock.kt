package tech.levian.body.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.contract.RestAvailability
import tech.levian.body.model.TimerKind
import tech.levian.body.ui.format.formatDurationMmSs
import tech.levian.body.ui.format.labelRes
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * High-contrast dark rest timer dock (TMR-01, TMR-02).
 * Replaces rating buttons while resting so the next set cannot be logged accidentally.
 */
@Composable
fun RestTimerDock(
    kind: TimerKind,
    remainingSeconds: Int,
    totalSeconds: Int,
    canUndo: Boolean,
    canEditLast: Boolean,
    onAdjustSeconds: (Int) -> Unit,
    onSkip: () -> Unit,
    onUndo: () -> Unit,
    onEditLast: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val safeTotal = totalSeconds.coerceAtLeast(1)
    val progress = (remainingSeconds.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(colors.timerBg)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("rest_timer_dock"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(kind.labelRes()),
                style = MaterialTheme.typography.titleSmall,
                color = colors.timerMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = formatDurationMmSs(remainingSeconds),
                style = MaterialTheme.typography.displayLarge,
                color = colors.timerInk,
                maxLines = 1,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .widthIn(min = 122.dp)
                    .testTag("timer_countdown"),
            )
        }

        // Progress track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(colors.timerBarTrack)
                .progressSemantics(progress)
                .testTag("timer_progress"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.timerBar),
            )
        }

        // Primary timer controls (>= 56dp touch height)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TimerControlButton(
                text = stringResource(R.string.timer_minus_30),
                containerColor = Color(0x14FFFFFF),
                borderColor = Color(0x3DFFFFFF),
                textColor = Color.White,
                tag = "timer_minus_30",
                onClick = { onAdjustSeconds(-30) },
                modifier = Modifier.weight(1f),
            )
            TimerControlButton(
                text = stringResource(R.string.timer_plus_30),
                containerColor = Color(0x14FFFFFF),
                borderColor = Color(0x3DFFFFFF),
                textColor = Color.White,
                tag = "timer_plus_30",
                onClick = { onAdjustSeconds(30) },
                modifier = Modifier.weight(1f),
            )
            TimerControlButton(
                text = stringResource(R.string.timer_skip),
                containerColor = colors.timerBar,
                borderColor = colors.timerBar,
                textColor = Color(0xFF151B27),
                bold = true,
                tag = "timer_skip",
                onClick = onSkip,
                modifier = Modifier.weight(1.35f),
            )
        }

        // Secondary undo / edit row
        if (canUndo || canEditLast) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canUndo) {
                    TimerSecondaryButton(
                        text = stringResource(R.string.timer_undo_last),
                        tag = "timer_undo",
                        onClick = onUndo,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (canEditLast) {
                    TimerSecondaryButton(
                        text = stringResource(R.string.timer_edit_last),
                        tag = "timer_edit_last",
                        onClick = onEditLast,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimerControlButton(
    text: String,
    containerColor: Color,
    borderColor: Color,
    textColor: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = BadansaziThemeTokens.touchMin)
            .testTag(tag),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        contentColor = textColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (bold) FontWeight.Black else FontWeight.ExtraBold,
                color = textColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TimerSecondaryButton(
    text: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(tag),
        shape = RoundedCornerShape(12.dp),
        color = Color(0x12FFFFFF),
        contentColor = Color(0xFFE2E8F0),
        border = BorderStroke(1.dp, Color(0x28FFFFFF)),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFE2E8F0),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Quiet banner shown when TimerState.Finished arrives so the athlete knows rest is over. */
@Composable
fun TimerFinishedBanner(
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.accentSoft)
            .border(1.dp, colors.accent, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.timer_finished_banner),
            style = MaterialTheme.typography.labelMedium,
            color = colors.accent,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
    }
}

/** Non-blocking banner explaining what is missed when rest timer alerts are unavailable (TMR-04). */
@Composable
fun RestAvailabilityBanner(
    availability: RestAvailability,
    onEnableNotifications: (() -> Unit)?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (availability == RestAvailability.AVAILABLE) return
    val colors = BadansaziThemeTokens.colors
    if (compact) {
        val enable = onEnableNotifications.takeIf { availability == RestAvailability.NOTIFICATIONS_DISABLED }
        Box(modifier.testTag("rest_availability_banner")) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.warnBg)
                    .border(1.dp, colors.warnBorder, RoundedCornerShape(12.dp))
                    .then(if (enable != null) Modifier.clickable(onClick = enable)
                        .testTag("enable_notifications_button") else Modifier)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.timer_alerts_compact),
                    style = MaterialTheme.typography.labelSmall, color = colors.warnInk)
                if (enable != null) {
                    Text(stringResource(R.string.timer_notif_enable_btn), fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelSmall, color = colors.warnInk)
                }
            }
        }
        return
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.warnBg)
            .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("rest_availability_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                when (availability) {
                    RestAvailability.NOTIFICATIONS_DISABLED -> R.string.timer_notif_disabled_banner
                    RestAvailability.START_RESTRICTED -> R.string.timer_start_restricted_banner
                    RestAvailability.AVAILABLE -> R.string.timer_notif_disabled_banner
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = colors.warnInk,
            modifier = Modifier.weight(1f),
        )
        if (availability == RestAvailability.NOTIFICATIONS_DISABLED && onEnableNotifications != null) {
            Surface(
                onClick = onEnableNotifications,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("enable_notifications_button"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgElev,
                border = BorderStroke(1.dp, colors.warnBorder),
            ) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.timer_notif_enable_btn),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.warnInk,
                    )
                }
            }
        }
    }
}
