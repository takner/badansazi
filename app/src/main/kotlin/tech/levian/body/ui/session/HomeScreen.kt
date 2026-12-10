package tech.levian.body.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Simple Home shell for B4 so the athlete can start a session, pick short variant,
 * or resume/finish an interrupted session. B3 expands home and onboarding later.
 */
@Composable
fun HomeScreen(
    gate: TrainingGate?,
    activeSession: ActiveSession?,
    timerState: TimerState,
    preview: SessionPreview?,
    historyCount: Int,
    nowProvider: () -> Instant,
    onResumeSession: () -> Unit,
    onFinishActiveSession: () -> Unit,
    onOpenPreview: (SessionVariant) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("home_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSubtle)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_offline_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                )
            }
        }

        when {
            gate == null -> Unit
            gate == TrainingGate.NeedsScreening -> {
                StatusCard(
                    title = stringResource(R.string.first_run),
                    body = stringResource(R.string.home_first_run_desc),
                    isAlert = false,
                )
            }
            gate != TrainingGate.Open -> {
                StatusCard(
                    title = stringResource(R.string.gate_closed),
                    body = stringResource(R.string.home_gate_closed_desc),
                    isAlert = true,
                )
            }
            else -> {
                if (activeSession != null) {
                    InterruptedSessionCard(
                        session = activeSession,
                        timerState = timerState,
                        nowProvider = nowProvider,
                        onResume = onResumeSession,
                        onFinishAsIs = onFinishActiveSession,
                    )
                }

                if (preview != null) {
                    if (preview.slots.isEmpty()) {
                        StatusCard(
                            title = stringResource(R.string.filtered),
                            body = stringResource(R.string.home_all_filtered_desc),
                            isAlert = true,
                        )
                    } else {
                        NextSessionCard(
                            preview = preview,
                            showFirstSessionHint = historyCount == 0 && activeSession == null,
                            onOpenPreview = onOpenPreview,
                        )
                    }

                    if (preview.missedTrainingDate != null && preview.slots.isNotEmpty()) {
                        MissedDayCard(preview = preview)
                    }
                }
            }
        }
    }
}

@Composable
private fun InterruptedSessionCard(
    session: ActiveSession,
    timerState: TimerState,
    nowProvider: () -> Instant,
    onResume: () -> Unit,
    onFinishAsIs: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val loggedWorkSets = session.records.count { !it.position.isWarmup && it.status == SetStatus.DONE }
    val currentExerciseName = session.currentSlot?.exercise?.nameFa
    val remainingSeconds = if (timerState is TimerState.Running) {
        val ms = Duration.between(nowProvider(), timerState.endsAt).toMillis()
        if (ms <= 0L) 0 else ((ms + 999L) / 1000L).toInt()
    } else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.accentSoft)
            .border(1.5.dp, colors.accent, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("resume_session_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_resume_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_resume_sets_logged, formatPersianInt(loggedWorkSets)),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                )
            }
        }

        val sessionName = stringResource(session.preview.type.labelRes())
        val detail = if (currentExerciseName != null) "$sessionName · $currentExerciseName" else sessionName
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.inkMuted,
        )

        if (remainingSeconds != null && remainingSeconds > 0) {
            Text(
                text = stringResource(R.string.home_resume_timer_running, formatDurationMmSs(remainingSeconds)),
                style = MaterialTheme.typography.titleSmall,
                color = colors.accent,
                fontWeight = FontWeight.ExtraBold,
            )
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.resume),
            onClick = onResume,
            modifier = Modifier.testTag("home_resume_button"),
        )
        BadansaziSecondaryButton(
            text = stringResource(R.string.home_finish_as_is),
            onClick = onFinishAsIs,
            modifier = Modifier.testTag("home_finish_active_button"),
        )
    }
}

@Composable
private fun NextSessionCard(
    preview: SessionPreview,
    showFirstSessionHint: Boolean,
    onOpenPreview: (SessionVariant) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val plannedWorkSets = preview.slots.sumOf { it.plannedSets }
    val duration = formatDurationRange(preview.durationMinutes)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.bgElev)
            .border(1.5.dp, colors.border, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.home_next_session_kicker),
            style = MaterialTheme.typography.labelMedium,
            color = colors.inkMuted,
        )
        Text(
            text = stringResource(preview.type.labelRes()),
            style = MaterialTheme.typography.headlineMedium,
            color = colors.ink,
        )
        Text(
            text = stringResource(
                R.string.home_session_meta,
                formatPersianInt(preview.slots.size),
                formatPersianInt(plannedWorkSets),
                duration,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.inkMuted,
        )

        if (showFirstSessionHint) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSubtle)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_first_session_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.ink,
                )
            }
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.home_start_preview),
            onClick = { onOpenPreview(SessionVariant.FULL) },
            modifier = Modifier.testTag("home_preview_button"),
        )
        BadansaziSecondaryButton(
            text = stringResource(R.string.home_start_short),
            onClick = { onOpenPreview(SessionVariant.SHORT) },
            modifier = Modifier.testTag("home_short_button"),
        )
    }
}

@Composable
private fun MissedDayCard(preview: SessionPreview) {
    val colors = BadansaziThemeTokens.colors
    val plannedSets = preview.slots.sumOf { it.plannedSets }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.home_missed_day_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.accent,
        )
        Text(
            text = stringResource(
                R.string.home_missed_day_body,
                stringResource(preview.type.labelRes()),
                formatPersianInt(plannedSets),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )
    }
}

@Composable
private fun StatusCard(
    title: String,
    body: String,
    isAlert: Boolean,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isAlert) colors.painBg else colors.bgElev)
            .border(1.5.dp, if (isAlert) colors.painBorder else colors.border, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = if (isAlert) colors.painInk else colors.ink,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isAlert) colors.painInk else colors.inkMuted,
        )
    }
}
