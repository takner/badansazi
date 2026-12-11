package tech.levian.body.ui.session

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
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Finished B3 Home screen:
 * - Shows interrupted session resume card (if active)
 * - Shows closed-gate card with actionable clearance/limits steps (if gate != Open; zero session route!)
 * - Shows missed-day card using real planned sets & muscle counts (never insults, never guesses)
 * - Shows next session card with FULL & SHORT preview entry
 * - Quick access to Health & Movement Limits and Gym Equipment editor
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
            .padding(16.dp)
            .testTag("home_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header: App title + one-tap History & Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            HeaderActionChip(
                text = stringResource(R.string.home_nav_history),
                tag = "home_open_history",
                onClick = onOpenHistory,
            )
            HeaderActionChip(
                text = stringResource(R.string.home_nav_settings),
                tag = "home_open_settings",
                showDot = backupReminderDue || availableUpdate != null,
                onClick = onOpenSettings,
            )
        }

        // Quick-access bar for Health & Equipment (always accessible even when gate is closed)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HomeUtilityChip(
                text = stringResource(R.string.home_nav_health),
                tag = "home_open_health",
                onClick = { onOpenHealth(false) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            HomeUtilityChip(
                text = stringResource(R.string.home_nav_equipment),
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

                if (preview != null) {
                    val showMissedCard = activeSession == null &&
                        preview.slots.isNotEmpty() &&
                        weekStatus?.pausedUntil == null &&
                        (weekStatus == null || weekStatus.done < weekStatus.required) &&
                        (preview.missedTrainingDate != null || (weekStatus != null && WeekReason.MISSED in weekStatus.reasons))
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
                    } else {
                        NextSessionCard(
                            preview = preview,
                            showFirstSessionHint = historyCount == 0 && activeSession == null,
                            onOpenPreview = onOpenPreview,
                        )
                    }
                }

                // Compact Week Strip (done & left until Friday, streak, shields, pause)
                if (weekStatus != null) {
                    HomeWeekStripCard(
                        weekStatus = weekStatus,
                        allowMoveSession = activeSession == null,
                        onOpenStreak = onOpenStreak,
                        onOpenMoveSession = onOpenMoveSession,
                    )
                }

                // Grouped secondary section: Food, Goals & Photos
                HomeSectionHeader(title = stringResource(R.string.home_section_tracking))

                // Today's Food (one tap from Home)
                HomeFoodCard(
                    foodDay = foodDay,
                    onOpenFoodToday = onOpenFoodToday,
                    onOpenFoodSetup = onOpenFoodSetup,
                )

                // Calm Goal & Quick Body-Weight entry card (stays below Next Session)
                HomeGoalCard(
                    goal = goal,
                    report = goalReport,
                    numbersHidden = !numbersVisible,
                    onQuickAddWeight = onQuickAddWeight,
                    onOpenReport = onOpenGoalReport,
                    onOpenSetup = onOpenGoalSetup,
                )

                // Calm Progress Photos & Muscle Focus card
                HomePhotoCard(
                    photoCount = photoCount,
                    dueComparison = dueComparison,
                    comparisonDays = comparisonDays,
                    focusMuscles = focusMuscles,
                    onOpenGallery = onOpenPhotoGallery,
                    onOpenCamera = onOpenPhotoCamera,
                )

                // BAK-06: Backup reminder after 7 sessions since last backup
                if (backupReminderDue) {
                    BackupReminderCard(onOpenBackup = onOpenBackup)
                }

                // UPD-01: Small calm notice when a background check found a newer release
                if (availableUpdate != null) {
                    UpdateAvailableHomeNotice(
                        versionName = availableUpdate.versionName,
                        onOpenUpdates = onOpenUpdates,
                    )
                }

                // Quiet training summary footer (history count + active style & dumbbell mode)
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
    tag: String,
    onClick: () -> Unit,
    showDot: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 42.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.borderStrong),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(4.dp))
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
            .clip(RoundedCornerShape(12.dp))
            .background(colors.warnBg)
            .border(1.dp, colors.warnBorder, RoundedCornerShape(12.dp))
            .padding(12.dp)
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
            shape = RoundedCornerShape(8.dp),
            color = colors.bgElev,
            border = BorderStroke(1.dp, colors.warnBorder),
        ) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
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
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.accent, RoundedCornerShape(12.dp))
            .padding(12.dp)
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
            shape = RoundedCornerShape(8.dp),
            color = colors.accentSoft,
            border = BorderStroke(1.dp, colors.accent),
        ) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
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
        shape = RoundedCornerShape(10.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                textAlign = TextAlign.Center,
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
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.painBg)
                    .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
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
                    shape = RoundedCornerShape(8.dp),
                    color = colors.painSolidBg,
                    contentColor = colors.painSolidInk,
                ) {
                    Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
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

/**
 * Missed-day card grounded strictly in real numbers.
 * When [weekStatus] is present, reads remaining sessions, days left until Friday, pending session,
 * volume debt, streak, shields, and moved date from [weekStatus] so it NEVER contradicts [HomeWeekStripCard].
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
            .clip(RoundedCornerShape(12.dp))
            .background(colors.warnBg)
            .border(1.5.dp, colors.warnBorder, RoundedCornerShape(12.dp))
            .padding(14.dp)
            .testTag("home_missed_day_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.home_missed_day_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.warnInk,
        )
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
            text = stringResource(
                R.string.home_week_remaining,
                formatPersianInt(daysUntilFriday),
                formatPersianInt(sessionsLeft),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = colors.warnInk,
            modifier = Modifier.testTag("missed_day_remaining_text"),
        )
        if (weekStatus != null) {
            Text(
                text = stringResource(
                    R.string.home_missed_day_streak_line,
                    formatPersianInt(weekStatus.streakWeeks),
                    formatPersianInt(weekStatus.shields),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = colors.warnInk,
            )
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
                shape = RoundedCornerShape(8.dp),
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
                shape = RoundedCornerShape(8.dp),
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
                shape = RoundedCornerShape(8.dp),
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
        style = MaterialTheme.typography.labelLarge,
        color = colors.inkMuted,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/**
 * Compact week status strip on Home: done/required, days left until Friday, streak, shields, pause,
 * moved date, and one-tap navigation to Streak/Pauses or Move Session (STK-01..05).
 */
@Composable
private fun HomeWeekStripCard(
    weekStatus: WeekStatus,
    allowMoveSession: Boolean,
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
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(
                width = if (isWarn) 1.5.dp else 1.dp,
                color = if (isWarn) colors.warnBorder else colors.border,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(12.dp)
            .testTag("home_week_strip_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                Text(
                    text = if (left > 0) {
                        stringResource(
                            R.string.home_week_strip_left,
                            formatPersianInt(left),
                            formatPersianInt(weekStatus.daysLeft),
                        )
                    } else {
                        stringResource(R.string.home_week_strip_complete_days, formatPersianInt(weekStatus.daysLeft))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                    modifier = Modifier.testTag("home_week_left_text"),
                )
            }
            if (primaryReason != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                isWarn -> colors.warnBg
                                isGood -> colors.easyBg
                                else -> colors.bgSubtle
                            },
                        )
                        .border(
                            1.dp,
                            when {
                                isWarn -> colors.warnBorder
                                isGood -> colors.easyBorder
                                else -> colors.border
                            },
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("home_week_reason_badge"),
                ) {
                    Text(
                        text = stringResource(primaryReason.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isWarn -> colors.warnInk
                            isGood -> colors.easyInk
                            else -> colors.ink
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Streak, shields, pause / moved line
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
                weekStatus.movedTo?.let { moved ->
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
            color = colors.ink,
            modifier = Modifier.testTag("home_week_meta_text"),
        )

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
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.borderStrong),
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
                    shape = RoundedCornerShape(8.dp),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.accent),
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
            .clip(RoundedCornerShape(14.dp))
            .background(colors.painBg)
            .border(1.5.dp, colors.painBorder, RoundedCornerShape(14.dp))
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
    val style = onboarding.style
    val styleLabel = when {
        style == null || (style.bodyweight && style.clusters) -> stringResource(R.string.home_style_both)
        style.bodyweight -> stringResource(R.string.home_style_bw_only)
        style.clusters -> stringResource(R.string.home_style_cluster_only)
        else -> stringResource(R.string.home_style_standard)
    }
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
        shape = RoundedCornerShape(10.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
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
                Text(
                    text = stringResource(R.string.home_offline_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                )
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
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("home_food_card"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
                .heightIn(min = 46.dp)
                .testTag("home_open_food_button"),
            shape = RoundedCornerShape(8.dp),
            color = colors.bgSubtle,
            border = BorderStroke(1.dp, colors.borderStrong),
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("home_goal_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.home_goal_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                val subtitle = when {
                    goal == null -> stringResource(R.string.home_goal_empty)
                    numbersHidden -> stringResource(R.string.home_goal_hidden_note)
                    report?.overallPercent != null -> stringResource(
                        R.string.home_goal_overall_label,
                        formatPersianInt(report.overallPercent!!),
                    )
                    else -> "${stringResource(goal.direction.labelRes())} · ${stringResource(R.string.home_goal_overall_pending)}"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (report?.overallPercent != null && !numbersHidden) colors.accent else colors.inkMuted,
                    fontWeight = if (report?.overallPercent != null && !numbersHidden) FontWeight.Bold else FontWeight.Normal,
                )
            }
            if (goal != null && !numbersHidden && report?.overallPercent != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("home_goal_percent_badge"),
                ) {
                    Text(
                        text = "${formatPersianInt(report.overallPercent!!)}٪",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.accent,
                        fontWeight = FontWeight.Black,
                    )
                }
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
                    .heightIn(min = 46.dp)
                    .testTag("home_open_goals_button"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.borderStrong),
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
                        .heightIn(min = 46.dp)
                        .testTag("home_quick_weight_button"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.accent),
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
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(
                width = if (dueComparison != null) 1.5.dp else 1.dp,
                color = if (dueComparison != null) colors.accent else colors.border,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(12.dp)
            .testTag("home_photo_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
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
                    .heightIn(min = 46.dp)
                    .testTag("home_open_photos_gallery"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.borderStrong),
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
                    .heightIn(min = 46.dp)
                    .testTag("home_open_photos_camera"),
                shape = RoundedCornerShape(8.dp),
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
