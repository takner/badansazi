package tech.levian.body.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.health.ClosedGateCard
import tech.levian.body.ui.theme.BadansaziIcons
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Modern athletic Home screen:
 * - Crisp brand header with icon actions for History & Settings
 * - Quick-access pills for Health & Equipment (always accessible even when gate is closed)
 * - Rich gradient Hero Next Session card (or Interrupted / Missed Day / Closed Gate)
 * - Visual Weekly Momentum & Streak card with segmented progress bar
 * - Modern icon-led Tracking cards for Food, Goals (with progress bar), and Progress Photos
 */
@Composable
fun HomeScreen(
    gate: TrainingGate?,
    screening: HealthScreening,
    onboarding: OnboardingState,
    activeSession: ActiveSession?,
    timerState: TimerState,
    preview: SessionPreview?,
    historyCount: Int,
    nowProvider: () -> Instant,
    onResumeSession: () -> Unit,
    onFinishActiveSession: () -> Unit,
    onOpenPreview: (SessionVariant) -> Unit,
    onConfirmClearance: () -> Unit,
    onOpenHealth: (openLimitsWithSpecialist: Boolean) -> Unit,
    onOpenHealthQuestionnaire: () -> Unit,
    onOpenEquipment: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
    goal: Goal? = null,
    goalReport: GoalReport? = null,
    numbersVisible: Boolean = goalReport?.numbersHidden != true,
    onOpenGoalReport: () -> Unit = {},
    onOpenGoalSetup: () -> Unit = {},
    onQuickAddWeight: () -> Unit = {},
    photoCount: Int = 0,
    dueComparison: PhotoComparison? = null,
    comparisonDays: Int = 28,
    focusMuscles: Set<Muscle> = emptySet(),
    onOpenPhotoGallery: () -> Unit = {},
    onOpenPhotoCamera: () -> Unit = {},
    foodDay: FoodDay? = null,
    onOpenFoodToday: () -> Unit = {},
    onOpenFoodSetup: () -> Unit = {},
    weekStatus: WeekStatus? = null,
    onOpenStreak: () -> Unit = {},
    onOpenMoveSession: () -> Unit = {},
    backupReminderDue: Boolean = false,
    availableUpdate: UpdateInfo? = null,
    finishErrorRes: Int? = null,
    onRetryFinish: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("home_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Modern Brand Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Brush.linearGradient(listOf(colors.accent, colors.accentEnd))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BadansaziIcons.Dumbbell,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            HeaderActionChip(
                text = stringResource(R.string.home_nav_history),
                icon = BadansaziIcons.History,
                tag = "home_open_history",
                onClick = onOpenHistory,
            )
            HeaderActionChip(
                text = stringResource(R.string.home_nav_settings),
                icon = BadansaziIcons.Settings,
                tag = "home_open_settings",
                showDot = backupReminderDue || availableUpdate != null,
                onClick = onOpenSettings,
            )
        }

        // Quick-access icon pills for Health & Equipment
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HomeUtilityChip(
                text = stringResource(R.string.home_nav_health),
                icon = BadansaziIcons.HeartPulse,
                iconTint = colors.painBorder,
                tag = "home_open_health",
                onClick = { onOpenHealth(false) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            HomeUtilityChip(
                text = stringResource(R.string.home_nav_equipment),
                icon = BadansaziIcons.Dumbbell,
                iconTint = colors.clusterAccent,
                tag = "home_open_equipment",
                onClick = onOpenEquipment,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }

        when {
            gate == null -> Unit
            gate != TrainingGate.Open -> {
                ClosedGateCard(
                    gate = gate,
                    screening = screening,
                    onConfirmClearance = onConfirmClearance,
                    onOpenSpecialistLimits = { onOpenHealth(true) },
                    onEditHealthAnswers = onOpenHealthQuestionnaire,
                )
                if (weekStatus != null) {
                    HomeWeekStripCard(
                        weekStatus = weekStatus,
                        allowMoveSession = false,
                        onOpenStreak = onOpenStreak,
                        onOpenMoveSession = onOpenMoveSession,
                    )
                }
                HomeSectionHeader(title = stringResource(R.string.home_section_tracking))
                HomeFoodCard(
                    foodDay = foodDay,
                    onOpenFoodToday = onOpenFoodToday,
                    onOpenFoodSetup = onOpenFoodSetup,
                )
                HomeGoalCard(
                    goal = goal,
                    report = goalReport,
                    numbersHidden = !numbersVisible,
                    onQuickAddWeight = onQuickAddWeight,
                    onOpenReport = onOpenGoalReport,
                    onOpenSetup = onOpenGoalSetup,
                )
                HomePhotoCard(
                    photoCount = photoCount,
                    dueComparison = dueComparison,
                    comparisonDays = comparisonDays,
                    focusMuscles = focusMuscles,
                    onOpenGallery = onOpenPhotoGallery,
                    onOpenCamera = onOpenPhotoCamera,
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
                        finishErrorRes = finishErrorRes,
                        onRetryFinish = onRetryFinish,
                    )
                }

                val showMissedCard = preview != null && (weekStatus != null || preview.missedWeek != null) &&
                    activeSession == null &&
                    preview.slots.isNotEmpty() &&
                    weekStatus?.pausedUntil == null &&
                    (weekStatus == null || weekStatus.done < weekStatus.required) &&
                    (preview.missedTrainingDate != null || (weekStatus != null && WeekReason.MISSED in weekStatus.reasons))
                if (preview != null) {
                    if (showMissedCard) {
                        MissedDayCard(
                            preview = preview,
                            weekStatus = weekStatus,
                            onStartFull = { onOpenPreview(SessionVariant.FULL) },
                            onStartShort = { onOpenPreview(SessionVariant.SHORT) },
                            onOpenMoveSession = if (weekStatus?.pendingSession != null) onOpenMoveSession else null,
                        )
                    }

                    if (preview.slots.isEmpty()) {
                        AllFilteredCard(
                            onOpenHealth = { onOpenHealth(false) },
                            onOpenEquipment = onOpenEquipment,
                        )
                    } else if (!showMissedCard) {
                        NextSessionCard(
                            preview = preview,
                            showFirstSessionHint = historyCount == 0 && activeSession == null,
                            onOpenPreview = onOpenPreview,
                        )
                    }
                }

                // Weekly Momentum Strip
                if (weekStatus != null) {
                    HomeWeekStripCard(
                        weekStatus = weekStatus,
                        compact = showMissedCard,
                        allowMoveSession = activeSession == null && !showMissedCard,
                        onOpenStreak = onOpenStreak,
                        onOpenMoveSession = onOpenMoveSession,
                    )
                }

                // Grouped secondary section: Food, Goals & Photos
                HomeSectionHeader(title = stringResource(R.string.home_section_tracking))

                HomeFoodCard(
                    foodDay = foodDay,
                    onOpenFoodToday = onOpenFoodToday,
                    onOpenFoodSetup = onOpenFoodSetup,
                )

                HomeGoalCard(
                    goal = goal,
                    report = goalReport,
                    numbersHidden = !numbersVisible,
                    onQuickAddWeight = onQuickAddWeight,
                    onOpenReport = onOpenGoalReport,
                    onOpenSetup = onOpenGoalSetup,
                )

                HomePhotoCard(
                    photoCount = photoCount,
                    dueComparison = dueComparison,
                    comparisonDays = comparisonDays,
                    focusMuscles = focusMuscles,
                    onOpenGallery = onOpenPhotoGallery,
                    onOpenCamera = onOpenPhotoCamera,
                )

                if (backupReminderDue) {
                    BackupReminderCard(onOpenBackup = onOpenBackup)
                }

                if (availableUpdate != null) {
                    UpdateAvailableHomeNotice(
                        versionName = availableUpdate.versionName,
                        onOpenUpdates = onOpenUpdates,
                    )
                }

                TrainingSummaryFooter(
                    historyCount = historyCount,
                    onboarding = onboarding,
                    onClick = onOpenHistory,
                )
            }
        }
    }
}

@Composable
private fun HeaderActionChip(
    text: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    showDot: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 40.dp)
            .testTag(tag),
        shape = RoundedCornerShape(999.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.border),
        shadowElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
            }
        }
    }
}

@Composable
private fun BackupReminderCard(
    onOpenBackup: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.warnBg)
            .border(1.dp, colors.warnBorder.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("home_backup_reminder_card"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.home_backup_reminder_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.warnInk,
            )
            Text(
                text = stringResource(R.string.home_backup_reminder_body),
                style = MaterialTheme.typography.bodySmall,
                color = colors.warnInk,
            )
        }
        Surface(
            onClick = onOpenBackup,
            modifier = Modifier
                .heightIn(min = 42.dp)
                .testTag("home_open_backup_from_reminder"),
            shape = RoundedCornerShape(999.dp),
            color = colors.bgElev,
            border = BorderStroke(1.dp, colors.warnBorder),
        ) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.home_backup_reminder_action),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.warnInk,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun UpdateAvailableHomeNotice(
    versionName: String,
    onOpenUpdates: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("home_update_notice_card"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.home_update_available_title, toPersianDigits(versionName)),
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
            )
            Text(
                text = stringResource(R.string.home_update_available_body),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }
        Surface(
            onClick = onOpenUpdates,
            modifier = Modifier
                .heightIn(min = 42.dp)
                .testTag("home_open_updates_from_notice"),
            shape = RoundedCornerShape(999.dp),
            color = colors.accentSoft,
            border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.5f)),
        ) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.home_update_available_action),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accent,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun HomeUtilityChip(
    text: String,
    icon: ImageVector,
    iconTint: Color,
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
        shape = RoundedCornerShape(16.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.border),
        shadowElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                textAlign = TextAlign.Start,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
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
    finishErrorRes: Int? = null,
    onRetryFinish: () -> Unit = {},
) {
    val colors = BadansaziThemeTokens.colors
    val loggedWorkSets = session.doneWorkSets
    val currentExerciseName = session.currentSlot?.exercise?.nameFa
    val remainingSeconds = if (timerState is TimerState.Running) {
        val ms = Duration.between(nowProvider(), timerState.endsAt).toMillis()
        if (ms <= 0L) 0 else ((ms + 999L) / 1000L).toInt()
    } else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.accentSoft)
            .border(1.5.dp, colors.accent.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
            .padding(16.dp)
            .testTag("resume_session_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    if (session.resumeConfirmationRequired) R.string.session_old_resume_title
                    else R.string.home_resume_title,
                ),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_resume_sets_logged, formatPersianInt(loggedWorkSets)),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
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

        if (session.resumeConfirmationRequired) {
            Text(
                text = stringResource(R.string.session_old_resume_body),
                style = MaterialTheme.typography.bodySmall,
                color = colors.ink,
            )
        }

        if (remainingSeconds != null && remainingSeconds > 0) {
            Text(
                text = stringResource(R.string.home_resume_timer_running, formatDurationMmSs(remainingSeconds)),
                style = MaterialTheme.typography.titleSmall,
                color = colors.accent,
                fontWeight = FontWeight.ExtraBold,
            )
        }

        if (finishErrorRes != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.painBg)
                    .border(1.dp, colors.painBorder, RoundedCornerShape(12.dp))
                    .padding(10.dp)
                    .testTag("home_finish_error_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(finishErrorRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.painInk,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = onRetryFinish,
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("home_retry_finish_button"),
                    shape = RoundedCornerShape(999.dp),
                    color = colors.painSolidBg,
                    contentColor = colors.painSolidInk,
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.session_retry_save),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.painSolidInk,
                        )
                    }
                }
            }
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.resume),
            icon = BadansaziIcons.Play,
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
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(colors.heroStart, colors.heroEnd)))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.accent.copy(alpha = 0.2f))
                    .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_next_session_kicker),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFFA588),
                    fontWeight = FontWeight.Bold,
                )
            }
            Icon(
                imageVector = BadansaziIcons.Dumbbell,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.25f),
                modifier = Modifier.size(26.dp),
            )
        }

        Text(
            text = stringResource(preview.type.labelRes()),
            style = MaterialTheme.typography.headlineMedium,
            color = colors.heroInk,
            fontWeight = FontWeight.Black,
        )

        Text(
            text = stringResource(
                R.string.home_session_meta,
                formatPersianInt(preview.slots.size),
                formatPersianInt(plannedWorkSets),
                duration,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.heroMuted,
        )

        if (showFirstSessionHint) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_first_session_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.heroInk,
                )
            }
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.home_start_preview),
            icon = BadansaziIcons.Play,
            onClick = { onOpenPreview(SessionVariant.FULL) },
            modifier = Modifier.testTag("home_preview_button"),
        )

        Surface(
            onClick = { onOpenPreview(SessionVariant.SHORT) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .testTag("home_short_button"),
            shape = RoundedCornerShape(16.dp),
            color = Color.White.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = BadansaziIcons.Bolt,
                    contentDescription = null,
                    tint = Color(0xFFFFB088),
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.home_start_short),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.heroInk,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Missed-day card grounded strictly in real numbers.
 */
@Composable
private fun MissedDayCard(
    preview: SessionPreview,
    weekStatus: WeekStatus?,
    onStartFull: () -> Unit,
    onStartShort: () -> Unit,
    onOpenMoveSession: (() -> Unit)?,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val fallbackWeek = preview.missedWeek
    if (weekStatus == null && fallbackWeek == null) return

    val sessionType = weekStatus?.pendingSession ?: preview.type
    val daysUntilFriday = weekStatus?.daysLeft ?: fallbackWeek!!.daysUntilFriday
    val sessionsLeft = weekStatus?.let { (it.required - it.done).coerceAtLeast(0) } ?: fallbackWeek!!.sessionsLeft
    val remainingSetsMap = weekStatus?.debt ?: fallbackWeek!!.remainingSets
    val muscleBreakdown = remainingSetsMap.entries
        .filter { it.value > 0 }
        .sortedByDescending { it.value }
        .map { (muscle, sets) ->
            stringResource(R.string.home_muscle_sets, stringResource(muscle.labelRes()), formatPersianInt(sets))
        }
        .joinToString("، ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.warnBg)
            .border(1.2.dp, colors.warnBorder.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
            .padding(16.dp)
            .testTag("home_missed_day_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = BadansaziIcons.Clock,
                contentDescription = null,
                tint = colors.warnInk,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.home_missed_day_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.warnInk,
            )
        }
        preview.missedTrainingDate?.let { missedDate ->
            Text(
                text = stringResource(
                    R.string.home_missed_day_body,
                    stringResource(sessionType.labelRes()),
                    formatJalaliDate(missedDate),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.warnInk,
            )
        }
        fallbackWeek?.daysSinceSession?.let { days ->
            Text(
                text = stringResource(R.string.home_days_since_session, toPersianDigits(days.toString())),
                style = MaterialTheme.typography.bodySmall,
                color = colors.warnInk,
            )
        }
        Text(
            text = context.daysThroughFridayText(daysUntilFriday) + " " +
                stringResource(R.string.home_sessions_left, formatPersianInt(sessionsLeft)),
            style = MaterialTheme.typography.bodySmall,
            color = colors.warnInk,
            modifier = Modifier.testTag("missed_day_remaining_text"),
        )
        if (weekStatus != null) {
            weekStatus.movedTo?.let { movedDate ->
                Text(
                    text = stringResource(
                        R.string.home_missed_day_moved_note,
                        formatPersianWeekdayAndJalaliDate(movedDate, context),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warnInk,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = if (muscleBreakdown.isEmpty()) stringResource(R.string.home_week_no_sets_left)
            else stringResource(R.string.home_missed_day_muscles, muscleBreakdown),
            style = MaterialTheme.typography.labelMedium,
            color = colors.warnInk,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = onStartFull,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 52.dp)
                    .testTag("missed_day_full_button"),
                shape = RoundedCornerShape(14.dp),
                color = colors.accent,
            ) {
                Box(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.home_missed_day_action_full),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accentInk,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            }
            Surface(
                onClick = onStartShort,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 52.dp)
                    .testTag("missed_day_short_button"),
                shape = RoundedCornerShape(14.dp),
                color = colors.bgElev,
                border = BorderStroke(1.dp, colors.warnBorder),
            ) {
                Box(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.home_missed_day_action_short),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            }
        }
        if (onOpenMoveSession != null) {
            Surface(
                onClick = onOpenMoveSession,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .testTag("missed_day_move_button"),
                shape = RoundedCornerShape(14.dp),
                color = colors.bgElev,
                border = BorderStroke(1.dp, colors.warnBorder),
            ) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.home_missed_day_action_move),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.warnInk,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSectionHeader(title: String) {
    val colors = BadansaziThemeTokens.colors
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = colors.inkMuted,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
    )
}

/**
 * Modern week momentum card with segmented progress bar, flame streak & shield indicators.
 */
@Composable
private fun HomeWeekStripCard(
    weekStatus: WeekStatus,
    allowMoveSession: Boolean,
    compact: Boolean = false,
    onOpenStreak: () -> Unit,
    onOpenMoveSession: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val left = (weekStatus.required - weekStatus.done).coerceAtLeast(0)
    val primaryReason = listOf(
        WeekReason.PAUSED,
        WeekReason.AT_RISK,
        WeekReason.MISSED,
        WeekReason.SESSION_MOVED,
        WeekReason.SHIELD_USED,
        WeekReason.STREAK_RESET,
        WeekReason.COMPLETE,
        WeekReason.SHIELD_EARNED,
        WeekReason.ON_TRACK,
    ).firstOrNull { it in weekStatus.reasons } ?: weekStatus.reasons.firstOrNull()
    val isWarn = primaryReason == WeekReason.AT_RISK || primaryReason == WeekReason.MISSED || primaryReason == WeekReason.STREAK_RESET
    val isGood = primaryReason == WeekReason.COMPLETE || primaryReason == WeekReason.SHIELD_EARNED

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.bgElev)
            .border(
                width = if (isWarn) 1.4.dp else 1.dp,
                color = if (isWarn) colors.warnBorder else colors.border,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(16.dp)
            .testTag("home_week_strip_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BadansaziIcons.Flame,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (weekStatus.required == 0) {
                            stringResource(R.string.home_week_strip_neutral)
                        } else {
                            stringResource(
                                R.string.home_week_strip_title,
                                formatPersianInt(weekStatus.done),
                                formatPersianInt(weekStatus.required),
                            )
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                        modifier = Modifier.testTag("home_week_progress_text"),
                    )
                    if (!compact) Text(
                        text = context.daysThroughFridayText(weekStatus.daysLeft) +
                            if (left > 0) " " + stringResource(R.string.home_sessions_left, formatPersianInt(left)) else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                        modifier = Modifier.testTag("home_week_left_text"),
                    )
                }
            }
            if (!compact && primaryReason != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            when {
                                isWarn -> colors.warnBg
                                isGood -> colors.easyBg
                                else -> colors.bgSubtle
                            },
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("home_week_reason_badge"),
                ) {
                    Text(
                        text = stringResource(primaryReason.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isWarn -> colors.warnInk
                            isGood -> colors.easyInk
                            else -> colors.inkMuted
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Visual segmented progress bar for the week
        if (weekStatus.required > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in 0 until weekStatus.required) {
                    val filled = i < weekStatus.done
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (filled) colors.accent else colors.bgSubtle),
                    )
                }
            }
        }

        // Streak, shields, pause / moved line
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = BadansaziIcons.Shield,
                contentDescription = null,
                tint = colors.clusterAccent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = buildString {
                    append(
                        stringResource(
                            R.string.home_week_strip_streak_shields,
                            formatPersianInt(weekStatus.streakWeeks),
                            formatPersianInt(weekStatus.shields),
                        ),
                    )
                    weekStatus.pausedUntil?.let { until ->
                        append(" · ")
                        append(stringResource(R.string.home_week_strip_paused_until, formatJalaliDate(until)))
                    }
                    weekStatus.movedTo?.takeUnless { compact }?.let { moved ->
                        append(" · ")
                        append(
                            stringResource(
                                R.string.home_week_strip_moved_to,
                                formatPersianWeekdayAndJalaliDate(moved, context),
                            ),
                        )
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = colors.inkMuted,
                modifier = Modifier.testTag("home_week_meta_text"),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = onOpenStreak,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 44.dp)
                    .testTag("home_open_streak_button"),
                shape = RoundedCornerShape(12.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.home_week_open_streak_btn),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (allowMoveSession && weekStatus.pendingSession != null) {
                Surface(
                    onClick = onOpenMoveSession,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 44.dp)
                        .testTag("home_open_move_session_button"),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                ) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.home_week_move_session_btn),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AllFilteredCard(
    onOpenHealth: () -> Unit,
    onOpenEquipment: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.painBg)
            .border(1.2.dp, colors.painBorder, RoundedCornerShape(20.dp))
            .padding(16.dp)
            .testTag("home_all_filtered_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.filtered),
            style = MaterialTheme.typography.titleLarge,
            color = colors.painInk,
        )
        Text(
            text = stringResource(R.string.home_all_filtered_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.painInk,
        )
        BadansaziPrimaryButton(
            text = stringResource(R.string.home_open_equipment_btn),
            onClick = onOpenEquipment,
        )
        BadansaziSecondaryButton(
            text = stringResource(R.string.home_open_health_btn),
            onClick = onOpenHealth,
        )
    }
}

@Composable
private fun TrainingSummaryFooter(
    historyCount: Int,
    onboarding: OnboardingState,
    onClick: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val styleLabel = stringResource(R.string.home_style_simple_3sets)
    val dumbbellLabel = stringResource(
        if (onboarding.gym?.dumbbellMode == DumbbellEntryMode.BOTH_HANDS) {
            R.string.load_both_hands
        } else {
            R.string.load_per_hand
        },
    )
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_history_count, formatPersianInt(historyCount)),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.bgSubtle)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = stringResource(R.string.home_offline_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                    )
                }
            }
            Text(
                text = stringResource(R.string.home_style_summary, styleLabel, dumbbellLabel),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }
    }
}

@Composable
private fun HomeFoodCard(
    foodDay: FoodDay?,
    onOpenFoodToday: () -> Unit,
    onOpenFoodSetup: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(20.dp))
            .padding(14.dp)
            .testTag("home_food_card"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(colors.easyBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = BadansaziIcons.Utensils,
                contentDescription = null,
                tint = colors.easyBorder,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.home_food_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
            )
            val subtitle = when {
                foodDay == null -> stringResource(R.string.home_food_setup_desc)
                foodDay.referral -> stringResource(R.string.home_food_referral_summary)
                foodDay.windowStart != null && foodDay.windowEnd != null && foodDay.shape != null -> stringResource(
                    R.string.home_food_window_summary,
                    formatTimeHhMm(foodDay.windowStart!!),
                    formatTimeHhMm(foodDay.windowEnd!!),
                    stringResource(foodDay.shape!!.labelRes()),
                )
                else -> stringResource(R.string.home_food_title)
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(
            onClick = if (foodDay == null) onOpenFoodSetup else onOpenFoodToday,
            modifier = Modifier
                .heightIn(min = 44.dp)
                .testTag("home_open_food_button"),
            shape = RoundedCornerShape(12.dp),
            color = colors.bgSubtle,
            border = BorderStroke(1.dp, colors.border),
        ) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(
                        if (foodDay == null) R.string.home_food_setup_btn else R.string.home_food_open_btn,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun HomeGoalCard(
    goal: Goal?,
    report: GoalReport?,
    numbersHidden: Boolean,
    onQuickAddWeight: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenSetup: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val percent = if (goal != null && !numbersHidden) report?.overallPercent else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(20.dp))
            .padding(14.dp)
            .testTag("home_goal_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BadansaziIcons.Target,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.home_goal_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                val subtitle = when {
                    goal == null -> stringResource(R.string.home_goal_empty)
                    numbersHidden -> stringResource(R.string.home_goal_hidden_note)
                    percent != null -> stringResource(
                        R.string.home_goal_overall_label,
                        formatPersianInt(percent),
                    )
                    else -> "${stringResource(goal.direction.labelRes())} · ${stringResource(R.string.home_goal_overall_pending)}"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (percent != null) colors.accent else colors.inkMuted,
                    fontWeight = if (percent != null) FontWeight.Bold else FontWeight.Normal,
                )
            }
            if (percent != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                        .testTag("home_goal_percent_badge"),
                ) {
                    Text(
                        text = "${formatPersianInt(percent)}٪",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.accent,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }

        if (percent != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.bgSubtle),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((percent / 100f).coerceIn(0.04f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(Brush.horizontalGradient(listOf(colors.accent, colors.accentEnd))),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = if (goal == null) onOpenSetup else onOpenReport,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 44.dp)
                    .testTag("home_open_goals_button"),
                shape = RoundedCornerShape(12.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(if (goal == null) R.string.home_goal_setup_btn else R.string.home_goal_report_btn),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (!numbersHidden) {
                Surface(
                    onClick = onQuickAddWeight,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 44.dp)
                        .testTag("home_quick_weight_button"),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                ) {
                    Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.home_quick_weight_btn),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomePhotoCard(
    photoCount: Int,
    dueComparison: PhotoComparison?,
    comparisonDays: Int,
    focusMuscles: Set<Muscle>,
    onOpenGallery: () -> Unit,
    onOpenCamera: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.bgElev)
            .border(
                width = if (dueComparison != null) 1.4.dp else 1.dp,
                color = if (dueComparison != null) colors.accent else colors.border,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(14.dp)
            .testTag("home_photo_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(colors.clusterSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BadansaziIcons.Camera,
                    contentDescription = null,
                    tint = colors.clusterAccent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.home_photo_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                Text(
                    text = if (photoCount == 0) {
                        stringResource(R.string.home_photo_empty)
                    } else {
                        stringResource(R.string.home_photo_count, formatPersianInt(photoCount))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
            }
            if (dueComparison != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("home_photo_due_badge"),
                ) {
                    Text(
                        text = stringResource(R.string.home_photo_due_badge, formatPersianInt(comparisonDays)),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        if (focusMuscles.isNotEmpty()) {
            val names = focusMuscles.map { stringResource(it.labelRes()) }.joinToString("، ")
            Text(
                text = stringResource(R.string.home_photo_focus_summary, names),
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("home_photo_focus_summary"),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = onOpenGallery,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 44.dp)
                    .testTag("home_open_photos_gallery"),
                shape = RoundedCornerShape(12.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.home_photo_gallery_btn),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Surface(
                onClick = onOpenCamera,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 44.dp)
                    .testTag("home_open_photos_camera"),
                shape = RoundedCornerShape(12.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.home_photo_capture_btn),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
