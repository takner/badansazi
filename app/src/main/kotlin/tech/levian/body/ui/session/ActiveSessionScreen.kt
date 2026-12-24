package tech.levian.body.ui.session

import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.net.toUri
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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import tech.levian.body.ui.theme.BadansaziIcons
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.contract.RestAvailability
import tech.levian.body.model.*
import tech.levian.body.ui.components.*
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

private sealed interface ActiveSheet {
    data object WeightKeypad : ActiveSheet
    data object Pain : ActiveSheet
    data class Substitute(val candidates: List<Exercise>, val afterPain: Boolean) : ActiveSheet
    data object LoggedSets : ActiveSheet
    data class EditSet(val record: SetRecord) : ActiveSheet
    data object ConfirmFinish : ActiveSheet
    data object ConfirmSkip : ActiveSheet
}

private data class RetryableLogAction(
    val position: SetPosition,
    val loadGrams: Int,
    val reps: Int,
    val rating: SetRating?,
    val isClusterPart: Boolean,
    val isFinishCluster: Boolean,
)

/**
 * Direction A active workout screen against AppContainer.
 * Keeps the middle area dedicated to ExerciseMedia (with tidy placeholder + YouTube link),
 * full-width weight & reps rows, thumb-reach rating/timer dock, and fixed separate pain button.
 */
@Composable
fun ActiveSessionScreen(
    dependencies: AppContainer,
    active: ActiveSession,
    timerState: TimerState,
    equipment: List<Equipment>,
    dumbbellMode: DumbbellEntryMode,
    nowProvider: () -> Instant,
    onGoHome: () -> Unit,
    onSessionFinished: (SessionSummary) -> Unit,
    onOpenExercise: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    armingDelayMs: Long = 400L,
    reduceMotion: Boolean? = null,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    // Keep screen awake while training (PRD section 12)
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }

    val renderedPosition = active.position
    val scroll = rememberScrollState()
    LaunchedEffect(renderedPosition) { scroll.scrollTo(0) }
    val slot = active.currentSlot
    val target = active.target
    val gear = slot?.let { s -> equipment.firstOrNull { it.id == s.equipmentId } }

    // Draft weight & reps keyed by the exact SetPosition (including revision)
    var draftLoadGrams by remember(renderedPosition, target?.loadGrams) {
        mutableStateOf(target?.loadGrams)
    }
    var draftReps by remember(renderedPosition, target?.reps) {
        mutableIntStateOf(target?.reps ?: slot?.exercise?.repMin ?: 8)
    }

    var cardioDismissed by remember(active.id) { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<ActiveSheet?>(null) }
    var feedbackMessageRes by remember { mutableStateOf<Int?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }
    var retryAction by remember { mutableStateOf<RetryableLogAction?>(null) }
    var retryFinish by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var oldSessionConfirmed by remember(active.id, active.resumeConfirmationRequired) {
        mutableStateOf(!active.resumeConfirmationRequired)
    }

    val restAvailability by remember(dependencies.restAlerts) {
        dependencies.restAlerts?.availability
            ?: kotlinx.coroutines.flow.flowOf(RestAvailability.AVAILABLE)
    }.collectAsState(initial = RestAvailability.AVAILABLE)

    val loggingWork = renderedPosition?.isWarmup == false && slot != null &&
        oldSessionConfirmed && !active.awaitingPainDecision
    val enableNotifications = dependencies.restAlerts?.let { alerts -> { alerts.enableNotifications() } }

    // Live wall-clock countdown for RestTimerDock (recomputes from endsAt every 250ms)
    var now by remember(timerState) { mutableStateOf(nowProvider()) }
    LaunchedEffect(timerState) {
        if (timerState is TimerState.Running) {
            while (true) {
                now = nowProvider()
                val remainingMs = Duration.between(now, timerState.endsAt).toMillis()
                if (remainingMs <= 0L) break
                delay(250L)
            }
        }
    }

    val runningTimer = timerState as? TimerState.Running
    val remainingSeconds = runningTimer?.let {
        val ms = Duration.between(now, it.endsAt).toMillis()
        if (ms <= 0L) 0 else ((ms + 999L) / 1000L).toInt()
    } ?: 0
    val isResting = runningTimer != null && remainingSeconds > 0

    // Historical sets for the current exercise (excluding the current active session)
    val exerciseHistory by remember(slot?.exercise?.id) {
        slot?.exercise?.id?.let { dependencies.history.exercise(it) }
            ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val lastComparableSet = remember(exerciseHistory, active.id, slot?.equipmentId, renderedPosition) {
        val priorSets = exerciseHistory.filter {
            it.position.sessionId != active.id &&
                it.equipmentId == slot?.equipmentId &&
                !it.position.isWarmup &&
                it.status == SetStatus.DONE
        }
        val latestSessionId = priorSets.firstOrNull()?.position?.sessionId ?: return@remember null
        val latestSessionSets = priorSets.filter { it.position.sessionId == latestSessionId }
        val desiredSetIndex = if (renderedPosition?.isWarmup == true) 0 else renderedPosition?.setIndex ?: 0
        latestSessionSets.firstOrNull { it.position.setIndex == desiredSetIndex }
            ?: latestSessionSets.firstOrNull()
    }

    val lastEditableWorkRecord = remember(active.records) {
        active.records.lastOrNull { !it.position.isWarmup && it.status == SetStatus.DONE }
    }

    fun handleLogResult(result: LogResult, retry: RetryableLogAction? = null) {
        when (result) {
            is LogResult.Saved -> {
                feedbackMessageRes = null
                feedbackIsError = false
                retryAction = null
                retryFinish = false
            }
            is LogResult.AlreadyLogged -> {
                feedbackMessageRes = R.string.log_already_logged
                feedbackIsError = false
                retryAction = null
                retryFinish = false
            }
            is LogResult.StalePosition -> {
                feedbackMessageRes = R.string.log_stale_position
                feedbackIsError = false
                retryAction = null
                retryFinish = false
            }
            is LogResult.Failed -> {
                feedbackMessageRes = result.cause.messageRes()
                feedbackIsError = true
                retryAction = if (result.cause == LogFailure.SAVE_FAILED) retry else null
                retryFinish = false
            }
        }
    }

    fun attemptFinish() {
        if (isSubmitting) return
        scope.launch {
            isSubmitting = true
            try {
                val summary = dependencies.session.finish()
                if (summary != null) {
                    feedbackMessageRes = null
                    feedbackIsError = false
                    retryAction = null
                    retryFinish = false
                    onSessionFinished(summary)
                } else {
                    feedbackMessageRes = R.string.session_finish_failed
                    feedbackIsError = true
                    retryAction = null
                    retryFinish = true
                }
            } finally {
                isSubmitting = false
            }
        }
    }

    fun requestFinish() {
        if (active.hasUnfinishedWork) activeSheet = ActiveSheet.ConfirmFinish else attemptFinish()
    }

    fun submitLog(action: RetryableLogAction) {
        if (isSubmitting) return
        scope.launch {
            isSubmitting = true
            try {
                val result = when {
                    action.position.isWarmup -> dependencies.session.logWarmup(
                        at = action.position,
                        loadGrams = action.loadGrams,
                        reps = action.reps,
                    )
                    action.isFinishCluster -> dependencies.session.finishCluster(
                        at = action.position,
                        loadGrams = action.loadGrams,
                        reps = action.reps,
                        rating = requireNotNull(action.rating),
                    )
                    action.isClusterPart -> dependencies.session.logClusterPart(
                        at = action.position,
                        loadGrams = action.loadGrams,
                        reps = action.reps,
                    )
                    else -> dependencies.session.logSet(
                        at = action.position,
                        loadGrams = action.loadGrams,
                        reps = action.reps,
                        rating = requireNotNull(action.rating),
                    )
                }
                handleLogResult(result, retry = action)
            } finally {
                isSubmitting = false
            }
        }
    }

    fun openYoutube(link: YoutubeLink) {
        val url = when (link) {
            is YoutubeLink.Verified -> "https://www.youtube.com/watch?v=${link.videoId}"
            is YoutubeLink.Search -> link.url
        }
        val launched = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
        if (!launched) {
            feedbackMessageRes = R.string.session_youtube_unavailable
            feedbackIsError = false
        }
    }

    val slotIdx = slot?.let { s -> active.preview.slots.indexOfFirst { it.order == s.order } } ?: -1
    val totalSlots = active.preview.slots.size.coerceAtLeast(1)
    val plannedWorkSets = active.plannedWorkSets.coerceAtLeast(1)
    val completedWorkSets = active.doneWorkSets
    val sessionProgress = (completedWorkSets.toFloat() / plannedWorkSets.toFloat()).coerceIn(0.05f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("active_session_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Home + Session Progress + Fixed Separate "I had pain" button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgElev)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onGoHome,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("session_home_button"),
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
                            text = stringResource(R.string.session_home_btn),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        text = stringResource(active.preview.type.labelRes()),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    if (slot != null && slotIdx >= 0) {
                        Text(
                            text = stringResource(
                                R.string.session_slot_progress,
                                formatPersianInt(slotIdx + 1),
                                formatPersianInt(totalSlots),
                                stringResource(slot.exercise.primaryMuscle.labelRes()),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                        )
                    }
                }

                PainActionButton(
                    enabled = renderedPosition != null && !active.awaitingPainDecision,
                    onClick = { activeSheet = ActiveSheet.Pain },
                )
            }

            // Glowing gradient progress indicator
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(colors.bgSubtle),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(sessionProgress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(topEnd = 999.dp, bottomEnd = 999.dp))
                        .background(Brush.horizontalGradient(listOf(colors.accent, colors.accentEnd))),
                )
            }

            // Main scrollable body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scroll)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!loggingWork) {
                    RestAvailabilityBanner(restAvailability, enableNotifications)
                }

                // Inline feedback / Save failure banner (never marks set as saved!)
                feedbackMessageRes?.let { @StringRes val msgRes = it
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (feedbackIsError) colors.painBg else colors.warnBg)
                            .border(
                                1.5.dp,
                                if (feedbackIsError) colors.painBorder else colors.warnBorder,
                                RoundedCornerShape(10.dp),
                            )
                            .padding(10.dp)
                            .testTag("session_feedback_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(msgRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feedbackIsError) colors.painInk else colors.warnInk,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        retryAction?.let { pendingRetry ->
                            Surface(
                                onClick = { submitLog(pendingRetry) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("retry_save_button"),
                                shape = RoundedCornerShape(8.dp),
                                color = colors.painSolidBg,
                                contentColor = colors.painSolidInk,
                            ) {
                                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.session_retry_save),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.painSolidInk,
                                    )
                                }
                            }
                        } ?: if (retryFinish) {
                            Surface(
                                onClick = { attemptFinish() },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("retry_finish_button"),
                                shape = RoundedCornerShape(8.dp),
                                color = colors.painSolidBg,
                                contentColor = colors.painSolidInk,
                            ) {
                                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.session_retry_save),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.painSolidInk,
                                    )
                                }
                            }
                        } else Unit
                    }
                }

                if (timerState is TimerState.Finished && renderedPosition != null &&
                    (!loggingWork || target == null)
                ) {
                    TimerFinishedBanner()
                }

                when {
                    // Case 0: Old session (>12h) requires explicit confirmation before resuming
                    !oldSessionConfirmed -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.warnBg)
                                .border(1.5.dp, colors.warnBorder, RoundedCornerShape(14.dp))
                                .padding(16.dp)
                                .testTag("old_session_confirm_card"),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.session_old_resume_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.warnInk,
                            )
                            Text(
                                text = stringResource(R.string.session_old_resume_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.warnInk,
                            )
                            BadansaziPrimaryButton(
                                text = stringResource(R.string.resume),
                                onClick = { oldSessionConfirmed = true },
                                modifier = Modifier.testTag("confirm_old_resume_button"),
                            )
                            BadansaziSecondaryButton(
                                text = stringResource(R.string.home_finish_as_is),
                                onClick = { requestFinish() },
                                modifier = Modifier.testTag("finish_old_session_button"),
                            )
                        }
                        Spacer(Modifier.navigationBarsPadding())
                    }

                    // Case 1: All exercises done — prompt to review sets or finish session
                    renderedPosition == null || slot == null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.bgElev)
                                .border(1.5.dp, colors.accent, RoundedCornerShape(14.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.session_all_done_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.session_all_done_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted,
                            )
                            BadansaziSecondaryButton(
                                text = stringResource(R.string.edit_list_title),
                                onClick = { activeSheet = ActiveSheet.LoggedSets },
                            )
                            BadansaziPrimaryButton(
                                text = stringResource(R.string.session_finish_and_summary),
                                onClick = { requestFinish() },
                                enabled = !isSubmitting,
                                modifier = Modifier.testTag("finish_session_button"),
                            )
                        }
                        Spacer(Modifier.navigationBarsPadding())
                    }

                    // Case 2: Awaiting decision after reporting pain on this exercise
                    active.awaitingPainDecision -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.painBg)
                                .border(1.5.dp, colors.painBorder, RoundedCornerShape(14.dp))
                                .padding(16.dp)
                                .testTag("awaiting_pain_decision_card"),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = slot.exercise.nameFa,
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.painInk,
                            )
                            Text(
                                text = stringResource(R.string.session_awaiting_pain_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.painInk,
                            )
                            Text(
                                text = stringResource(R.string.session_awaiting_pain_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.painInk,
                            )
                            BadansaziPrimaryButton(
                                text = stringResource(R.string.session_choose_substitute),
                                onClick = {
                                    scope.launch {
                                        val subs = dependencies.plan.substitutes(active.preview.type, renderedPosition.slotOrder)
                                        activeSheet = ActiveSheet.Substitute(subs, afterPain = true)
                                    }
                                },
                                modifier = Modifier.testTag("choose_substitute_after_pain"),
                            )
                            BadansaziSecondaryButton(
                                text = stringResource(R.string.session_skip_slot_after_pain),
                                onClick = {
                                    scope.launch {
                                        val res = dependencies.session.skipSlot(renderedPosition)
                                        handleLogResult(res)
                                    }
                                },
                                modifier = Modifier.testTag("skip_slot_after_pain"),
                            )
                        }
                        Spacer(Modifier.navigationBarsPadding())
                    }

                    // Case 3: Active exercise logging / resting (Direction A)
                    else -> {
                        // Exercise title + 3-set indicator + full-width action row
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = slot.exercise.nameFa,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = colors.ink,
                                    modifier = Modifier
                                        .let { mod ->
                                            if (onOpenExercise != null) mod.clickable { onOpenExercise(slot.exercise.id) }
                                            else mod
                                        }
                                        .testTag("exercise_title")
                                        .heightIn(min = 48.dp)
                                        .wrapContentHeight(),
                                )
                                if (renderedPosition.clusterPart != null && slot.clusterPattern != null) {
                                    ClusterPartsStrip(
                                        clusterIndex = renderedPosition.setIndex,
                                        totalSets = slot.plannedSets,
                                        currentPart = renderedPosition.clusterPart!!,
                                        pattern = slot.clusterPattern!!,
                                        pendingReps = active.pendingClusterReps,
                                    )
                                } else {
                                    val totalWarmupSets = (active.preview.warmup?.ramp?.size ?: 1)
                                        .coerceAtLeast(renderedPosition.setIndex + 1)
                                    val subtitle = when {
                                        renderedPosition.isWarmup -> stringResource(
                                            R.string.session_set_warmup,
                                            formatPersianInt(renderedPosition.setIndex + 1),
                                            formatPersianInt(totalWarmupSets),
                                        )
                                        else -> stringResource(
                                            R.string.session_set_normal,
                                            formatPersianInt(renderedPosition.setIndex + 1),
                                            formatPersianInt(slot.plannedSets),
                                            formatPersianInt(slot.exercise.repMin),
                                            formatPersianInt(slot.exercise.repMax),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (renderedPosition.isWarmup) colors.accent else colors.inkMuted,
                                            modifier = Modifier.testTag("set_subtitle"),
                                        )
                                        if (!renderedPosition.isWarmup && slot.plannedSets > 0) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                for (i in 0 until slot.plannedSets) {
                                                    val isDone = i < renderedPosition.setIndex
                                                    val isCurrent = i == renderedPosition.setIndex
                                                    Box(
                                                        modifier = Modifier
                                                            .height(6.dp)
                                                            .width(if (isCurrent) 24.dp else 12.dp)
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(
                                                                when {
                                                                    isDone -> colors.easyBorder
                                                                    isCurrent -> colors.accent
                                                                    else -> colors.borderStrong
                                                                },
                                                            ),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CompactActionChip(
                                    text = stringResource(R.string.session_swap_btn),
                                    tag = "session_swap_button",
                                    icon = BadansaziIcons.Swap,
                                    emphasized = true,
                                    onClick = {
                                        scope.launch {
                                            val subs = dependencies.plan.substitutes(active.preview.type, renderedPosition.slotOrder)
                                            activeSheet = ActiveSheet.Substitute(subs, afterPain = false)
                                        }
                                    },
                                )
                                CompactActionChip(
                                    text = stringResource(R.string.session_skip_btn),
                                    tag = "session_skip_button",
                                    onClick = { activeSheet = ActiveSheet.ConfirmSkip },
                                )
                                CompactActionChip(
                                    text = stringResource(R.string.session_history_btn),
                                    tag = "session_logged_sets_button",
                                    onClick = { activeSheet = ActiveSheet.LoggedSets },
                                )
                                if (!renderedPosition.isWarmup) {
                                    RestAvailabilityBanner(restAvailability, enableNotifications, compact = true)
                                }
                            }
                        }

                        // Standing warm-up cardio card on warmup set 0 (driven by WarmupPlan, never hardcoded)
                        if (renderedPosition.isWarmup && renderedPosition.setIndex == 0 && !cardioDismissed) {
                            val warmupPlan = active.preview.warmup
                            val activityLabels = warmupPlan?.activities.orEmpty().map { stringResource(it.labelRes()) }
                            val cardioText = if (warmupPlan != null && activityLabels.isNotEmpty()) {
                                stringResource(
                                    R.string.warmup_cardio_plan_body,
                                    formatPersianInt(warmupPlan.cardioMinutes),
                                    activityLabels.joinToString(" یا "),
                                )
                            } else {
                                stringResource(R.string.warmup_cardio_fallback_body)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.accentSoft)
                                    .border(1.dp, colors.accent, RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                                    .testTag("warmup_cardio_card"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.session_warmup_cardio_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.ink,
                                    )
                                    Text(
                                        text = cardioText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted,
                                    )
                                }
                                Surface(
                                    onClick = { cardioDismissed = true },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("skip_cardio_button"),
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.bgElev,
                                    border = BorderStroke(1.dp, colors.borderStrong),
                                ) {
                                    Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = stringResource(R.string.session_warmup_cardio_skip),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.ink,
                                        )
                                    }
                                }
                            }
                        }

                        val currentExercise = dependencies.catalog.exercise(slot.exercise.id) ?: slot.exercise
                        ExerciseMediaStage(
                            exercise = currentExercise,
                            compact = !renderedPosition.isWarmup,
                            onExpand = onOpenExercise?.let { open -> { open(slot.exercise.id) } },
                            media = dependencies.catalog.media(slot.exercise.id),
                            onOpenYoutube = ::openYoutube,
                            reduceMotion = reduceMotion,
                        )

                        // Last comparable set & typed Reason strip (SES-01, SES-02)
                        LastRecordAndReasonStrip(
                            lastRecord = if (target?.reason?.code == ReasonCode.PREVIOUS_SET_THIS_SESSION)
                                active.records.lastOrNull { it.isWorkingSetOf(slot) } else lastComparableSet,
                            showFirstLog = renderedPosition.isWarmup || renderedPosition.setIndex == 0,
                            reason = target?.reason,
                            exercise = slot.exercise,
                            dumbbellMode = dumbbellMode,
                            exerciseName = { id -> dependencies.catalog.exercise(id)?.nameFa ?: id },
                            equipmentName = { type -> equipment.firstOrNull { it.type == type }?.nameFa ?: type },
                        )

                        target?.dropQuestion?.let { question ->
                            RepeatedDropQuestionCard(
                                question = question,
                                exercise = slot.exercise,
                                isCluster = slot.clusterPattern != null,
                                dumbbellMode = dumbbellMode,
                                onChoose = { choice ->
                                    scope.launch {
                                        handleLogResult(dependencies.session.answerDrop(renderedPosition, question, choice))
                                    }
                                },
                            )
                        }

                        if (runningTimer != null && remainingSeconds > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.bgSubtle)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.timer_next_preview_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.inkMuted,
                                )
                            }
                        }

                        // Weight & Reps full-width Direction A stepper rows
                        val stepStored = gear?.stepGrams ?: 2500
                        val stepDisplay = displayGramsForMode(
                            stepStored,
                            slot.exercise.loadType,
                            slot.exercise.implementCount,
                            dumbbellMode,
                        )
                        val clusterLoadLocked = active.pendingClusterReps.isNotEmpty()
                        val nextUpGrams = draftLoadGrams?.let { current ->
                            dependencies.equipment.loadStep(slot.equipmentId, current, up = true)
                                ?: (current + stepStored)
                        } ?: gear?.minGrams ?: stepStored
                        val nextDownGrams = draftLoadGrams?.let { current ->
                            val candidate = dependencies.equipment.loadStep(slot.equipmentId, current, up = false)
                                ?: (current - stepStored)
                            if (candidate >= 0 || slot.exercise.loadType == LoadType.BODYWEIGHT) candidate else null
                        }

                        WeightStepperRow(
                            loadGrams = draftLoadGrams,
                            loadType = slot.exercise.loadType,
                            stepDisplayGrams = stepDisplay,
                            canStepUp = true,
                            canStepDown = nextDownGrams != null,
                            onStepUp = { draftLoadGrams = nextUpGrams },
                            onStepDown = { nextDownGrams?.let { draftLoadGrams = it } },
                            onOpenKeypad = { activeSheet = ActiveSheet.WeightKeypad },
                            implementCount = slot.exercise.implementCount,
                            dumbbellMode = dumbbellMode,
                            barWeightGrams = gear?.barWeightGrams,
                            locked = clusterLoadLocked,
                        )

                        val minReps = if (renderedPosition.clusterPart != null) 0 else 1
                        val repsHeader = if (renderedPosition.clusterPart != null) {
                            stringResource(R.string.session_reps_cluster_header, formatPersianInt(renderedPosition.clusterPart!! + 1))
                        } else {
                            stringResource(R.string.session_reps_header)
                        }
                        val repsRangeHint = if (slot.clusterPattern != null && !renderedPosition.isWarmup) {
                            formatClusterReps(slot.clusterPattern!!)
                        } else {
                            stringResource(
                                R.string.session_reps_range,
                                formatPersianInt(slot.exercise.repMin),
                                formatPersianInt(slot.exercise.repMax),
                            )
                        }

                        RepsStepperRow(
                            reps = draftReps,
                            headerTitle = repsHeader,
                            rangeHint = repsRangeHint,
                            minReps = minReps,
                            onStepUp = { draftReps = (draftReps + 1).coerceAtMost(99) },
                            onStepDown = { draftReps = (draftReps - 1).coerceAtLeast(minReps) },
                        )

                        if (!renderedPosition.isWarmup) {
                            ExerciseCues(currentExercise)
                        }

                        // Quiet end-session option below steppers
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Surface(
                                onClick = { requestFinish() },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("session_finish_early_button"),
                                shape = RoundedCornerShape(8.dp),
                                color = colors.bgSubtle,
                                border = BorderStroke(1.dp, colors.border),
                            ) {
                                Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.session_finish_btn),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.inkMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Thumb-Reach Dock
            if (oldSessionConfirmed && renderedPosition != null && slot != null && !active.awaitingPainDecision) {
                if (runningTimer != null && remainingSeconds > 0) {
                    RestTimerDock(
                        kind = runningTimer.kind,
                        remainingSeconds = remainingSeconds,
                        totalSeconds = runningTimer.totalSeconds,
                        canUndo = active.undoPosition != null,
                        canEditLast = lastEditableWorkRecord != null,
                        onAdjustSeconds = { delta -> scope.launch { dependencies.timer.adjust(delta) } },
                        onSkip = { scope.launch { dependencies.timer.skip() } },
                        onUndo = {
                            val undoPos = active.undoPosition ?: return@RestTimerDock
                            scope.launch {
                                val res = dependencies.session.undo(undoPos)
                                handleLogResult(res)
                            }
                        },
                        onEditLast = {
                            lastEditableWorkRecord?.let { rec ->
                                activeSheet = ActiveSheet.EditSet(rec)
                            }
                        },
                    )
                } else if (target == null) {
                    Text(
                        stringResource(R.string.log_fail_exercise_unavailable),
                        color = colors.warnInk,
                        modifier = Modifier.fillMaxWidth().background(colors.warnBg).navigationBarsPadding()
                            .padding(12.dp).testTag("unavailable_slot"),
                    )
                } else {
                    BottomLoggingDock(
                        restFinished = timerState is TimerState.Finished,
                        position = renderedPosition,
                        slot = slot,
                        loadGrams = draftLoadGrams,
                        reps = draftReps,
                        isSubmitting = isSubmitting,
                        armingDelayMs = armingDelayMs,
                        onWarmupDone = {
                            submitLog(
                                RetryableLogAction(
                                    position = renderedPosition,
                                    loadGrams = draftLoadGrams ?: 0,
                                    reps = draftReps,
                                    rating = null,
                                    isClusterPart = false,
                                    isFinishCluster = false,
                                ),
                            )
                        },
                        onClusterPartDone = {
                            val grams = draftLoadGrams ?: return@BottomLoggingDock
                            submitLog(
                                RetryableLogAction(
                                    position = renderedPosition,
                                    loadGrams = grams,
                                    reps = draftReps,
                                    rating = null,
                                    isClusterPart = true,
                                    isFinishCluster = false,
                                ),
                            )
                        },
                        onRate = { rating ->
                            val grams = draftLoadGrams ?: return@BottomLoggingDock
                            val isLastCluster = renderedPosition.clusterPart != null &&
                                renderedPosition.clusterPart == slot.clusterPattern?.lastIndex
                            submitLog(
                                RetryableLogAction(
                                    position = renderedPosition,
                                    loadGrams = grams,
                                    reps = draftReps,
                                    rating = rating,
                                    isClusterPart = false,
                                    isFinishCluster = isLastCluster,
                                ),
                            )
                        },
                    )
                }
            }
        }

        // Modal overlays / sheets
        when (val sheet = activeSheet) {
            null -> Unit
            ActiveSheet.WeightKeypad -> if (slot != null) {
                WeightKeypadSheet(
                    initialStoredGrams = draftLoadGrams,
                    loadType = slot.exercise.loadType,
                    equipment = gear,
                    implementCount = slot.exercise.implementCount,
                    dumbbellMode = dumbbellMode,
                    onConfirmStoredGrams = { grams ->
                        draftLoadGrams = grams
                        activeSheet = null
                    },
                    onDismiss = { activeSheet = null },
                )
            }
            ActiveSheet.Pain -> if (slot != null && renderedPosition != null) {
                PainReportSheet(
                    exerciseName = slot.exercise.nameFa,
                    onSubmit = { area, note ->
                        scope.launch {
                            val substitutes = dependencies.session.reportPain(renderedPosition, area, note)
                            activeSheet = ActiveSheet.Substitute(substitutes, afterPain = true)
                        }
                    },
                    onDismiss = { activeSheet = null },
                )
            }
            is ActiveSheet.Substitute -> if (slot != null && renderedPosition != null) {
                SubstitutePickerSheet(
                    originalExerciseName = slot.exercise.nameFa,
                    muscle = slot.exercise.primaryMuscle,
                    substitutes = sheet.candidates,
                    equipment = equipment,
                    dumbbellMode = dumbbellMode,
                    allowSkipSlot = true,
                    onSelect = { chosen ->
                        // IMPORTANT: always pass the latest renderedPosition (with updated revision after reportPain!)
                        val currentPos = active.position ?: return@SubstitutePickerSheet
                        scope.launch {
                            val res = dependencies.session.swap(currentPos, chosen.id)
                            handleLogResult(res)
                            activeSheet = null
                        }
                    },
                    onSkipSlot = {
                        val currentPos = active.position ?: return@SubstitutePickerSheet
                        scope.launch {
                            val res = dependencies.session.skipSlot(currentPos)
                            handleLogResult(res)
                            activeSheet = null
                        }
                    },
                    onDismiss = { activeSheet = null },
                )
            }
            ActiveSheet.LoggedSets -> {
                LoggedSetsSheet(
                    records = active.records,
                    exerciseLookup = dependencies.catalog::exercise,
                    equipmentLookup = { id -> equipment.firstOrNull { it.id == id } },
                    dumbbellMode = dumbbellMode,
                    onEditRecord = { rec -> activeSheet = ActiveSheet.EditSet(rec) },
                    onDismiss = { activeSheet = null },
                )
            }
            is ActiveSheet.EditSet -> {
                val rec = sheet.record
                val recEx = dependencies.catalog.exercise(rec.exerciseId)
                val recGear = equipment.firstOrNull { it.id == rec.equipmentId }
                EditSetSheet(
                    record = rec,
                    exercise = recEx,
                    equipment = recGear,
                    dumbbellMode = dumbbellMode,
                    stepLoad = { from, up -> dependencies.equipment.loadStep(rec.equipmentId, from, up) },
                    onSave = { newLoad, newReps, newRating ->
                        scope.launch {
                            val res = dependencies.session.editSet(rec.id, newLoad, newReps, newRating)
                            handleLogResult(res)
                            if (res is LogResult.Saved) activeSheet = null
                        }
                    },
                    onDelete = {
                        scope.launch {
                            val res = dependencies.session.deleteSet(rec.id)
                            handleLogResult(res)
                            if (res is LogResult.Saved) activeSheet = null
                        }
                    },
                    onDismiss = { activeSheet = null },
                )
            }
            ActiveSheet.ConfirmFinish -> FinishSessionConfirmSheet(active, onConfirm = {
                activeSheet = null
                attemptFinish()
            }, onDismiss = { activeSheet = null })
            ActiveSheet.ConfirmSkip -> if (slot != null && renderedPosition != null) {
                SkipSlotConfirmSheet(
                    exerciseName = slot.exercise.nameFa,
                    onConfirmSkip = {
                        scope.launch {
                            val res = dependencies.session.skipSlot(renderedPosition)
                            handleLogResult(res)
                            activeSheet = null
                        }
                    },
                    onDismiss = { activeSheet = null },
                )
            }
        }
    }
}

@Composable
private fun BottomLoggingDock(
    restFinished: Boolean,
    position: SetPosition,
    slot: PlannedSlot,
    loadGrams: Int?,
    reps: Int,
    isSubmitting: Boolean,
    armingDelayMs: Long,
    onWarmupDone: () -> Unit,
    onClusterPartDone: () -> Unit,
    onRate: (SetRating) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val hasValidLoad = loadGrams != null
    val clusterPart = position.clusterPart
    val pattern = slot.clusterPattern
    val isIntermediateCluster = clusterPart != null && pattern != null && clusterPart < pattern.lastIndex

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgDock)
            .border(1.dp, colors.border)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            position.isWarmup -> {
                Text(
                    text = stringResource(R.string.session_warmup_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                BadansaziPrimaryButton(
                    text = stringResource(R.string.session_warmup_done),
                    enabled = !isSubmitting && reps > 0,
                    onClick = onWarmupDone,
                    modifier = Modifier.testTag("warmup_done_button"),
                )
            }
            isIntermediateCluster -> {
                Text(
                    text = stringResource(if (restFinished) R.string.session_cluster_ready else R.string.session_cluster_part_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                BadansaziPrimaryButton(
                    text = stringResource(
                        R.string.session_cluster_part_done,
                        formatPersianInt(clusterPart + 1),
                        formatPersianInt(pattern.size),
                    ),
                    enabled = !isSubmitting && hasValidLoad,
                    containerColor = colors.clusterAccent,
                    contentColor = if (colors.isDark) colors.bg else colors.accentInk,
                    onClick = onClusterPartDone,
                    modifier = Modifier.testTag("cluster_part_done_button"),
                )
            }
            else -> {
                val hint = when {
                    clusterPart != null && restFinished -> stringResource(R.string.session_cluster_last_ready)
                    clusterPart != null -> stringResource(R.string.session_cluster_last_hint)
                    restFinished -> stringResource(R.string.timer_finished_banner)
                    else -> stringResource(R.string.session_normal_hint)
                }
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                RatingButtonsRow(
                    enabled = !isSubmitting && hasValidLoad && (clusterPart != null || reps > 0),
                    onRate = onRate,
                    armKey = position,
                    armingDelayMs = armingDelayMs,
                )
            }
        }
    }
}

@Composable
private fun LastRecordAndReasonStrip(
    lastRecord: SetRecord?,
    showFirstLog: Boolean,
    reason: Reason?,
    exercise: Exercise,
    dumbbellMode: DumbbellEntryMode,
    exerciseName: (String) -> String,
    equipmentName: (String) -> String,
) {
    val colors = BadansaziThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .height(IntrinsicSize.Min)
            .testTag("last_record_strip"),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(colors.accent),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (lastRecord != null) {
                val loadWithShortMeaning = lastRecord.loadGrams?.let { g ->
                    val meaning = shortLoadTypeLabel(
                        loadType = exercise.loadType,
                        grams = g,
                        implementCount = exercise.implementCount,
                        dumbbellMode = dumbbellMode,
                    )
                    if (exercise.loadType == LoadType.BODYWEIGHT) {
                        if (g == 0) meaning
                        else "${formatWeightKg(g, showPlusSign = true)} ${stringResource(R.string.unit_kg_short)} $meaning"
                    } else {
                        val shown = displayGramsForMode(g, exercise.loadType, exercise.implementCount, dumbbellMode)
                        "${formatWeightKg(shown)} ${stringResource(R.string.unit_kg_short)} $meaning"
                    }
                } ?: stringResource(R.string.load_empty_dash)
                val repsText = if (lastRecord.reps.size > 1) {
                    formatClusterReps(lastRecord.reps)
                } else {
                    formatPersianInt(lastRecord.reps.firstOrNull() ?: 0)
                }
                val ratingText = lastRecord.rating?.let { stringResource(it.labelRes()) } ?: ""
                Text(
                    text = stringResource(R.string.session_last_record, loadWithShortMeaning, repsText, ratingText),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("last_record_line"),
                )
            } else if (showFirstLog) {
                Text(
                    text = stringResource(R.string.session_first_log_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accent,
                    fontWeight = FontWeight.Bold,
                )
            }
            reason?.let {
                Text(
                    text = formatReason(it, exerciseName, equipmentName),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun ClusterPartsStrip(
    clusterIndex: Int,
    totalSets: Int,
    currentPart: Int,
    pattern: List<Int>,
    pendingReps: List<Int>,
) {
    val colors = BadansaziThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.clusterSoft)
            .border(1.dp, colors.clusterAccent, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag("cluster_progress_strip"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(
                R.string.session_cluster_strip,
                formatPersianInt(clusterIndex + 1),
                formatPersianInt(totalSets),
                formatPersianInt(currentPart + 1),
                formatPersianInt(pattern.size),
            ),
            style = MaterialTheme.typography.labelMedium,
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            pattern.forEachIndexed { idx, targetReps ->
                val done = idx < pendingReps.size
                val isCurrent = idx == currentPart
                val displayReps = if (done) pendingReps[idx] else targetReps
                val bg = when {
                    done -> colors.clusterAccent
                    isCurrent -> colors.bgElev
                    else -> colors.bgSubtle
                }
                val border = when {
                    done -> colors.clusterAccent
                    isCurrent -> colors.accent
                    else -> colors.border
                }
                val fg = when {
                    done -> if (colors.isDark) colors.bg else colors.accentInk
                    else -> colors.ink
                }
                Box(
                    modifier = Modifier
                        .size(width = 34.dp, height = 32.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(bg)
                        .border(if (isCurrent) 2.dp else 1.dp, border, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = formatPersianInt(displayReps),
                        style = MaterialTheme.typography.titleSmall,
                        color = fg,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactActionChip(
    text: String,
    tag: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    emphasized: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .sizeIn(minHeight = 48.dp, minWidth = 48.dp)
            .testTag(tag),
        shape = RoundedCornerShape(12.dp),
        color = if (emphasized) colors.accentSoft else colors.bgElev,
        border = BorderStroke(1.dp, if (emphasized) colors.accent.copy(alpha = 0.4f) else colors.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (emphasized) colors.accent else colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = if (emphasized) colors.accent else colors.ink,
                fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun RepeatedDropQuestionCard(
    question: DropQuestion,
    exercise: Exercise,
    isCluster: Boolean,
    dumbbellMode: DumbbellEntryMode,
    onChoose: (DropChoice) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.warnBg)
            .border(1.5.dp, colors.warnBorder, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("drop_question_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.drop_card_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.warnInk,
        )
        Text(
            text = stringResource(R.string.drop_prompt),
            style = MaterialTheme.typography.bodySmall,
            color = colors.warnInk,
        )

        listOf(
            Triple(DropChoice.KEEP, question.keep, "drop_choice_keep"),
            Triple(DropChoice.LIGHTER, question.lighter, "drop_choice_lighter"),
        ).forEach { (choice, option, tag) ->
            val isKeep = choice == DropChoice.KEEP
            val loadStr = option.loadGrams?.let { grams ->
                val shortLabel = shortLoadTypeLabel(
                    loadType = exercise.loadType,
                    grams = grams,
                    implementCount = exercise.implementCount,
                    dumbbellMode = dumbbellMode,
                )
                if (exercise.loadType == LoadType.BODYWEIGHT) {
                    if (grams == 0) shortLabel
                    else "${formatWeightKg(grams, showPlusSign = true)} ${stringResource(R.string.unit_kg_short)} ($shortLabel)"
                } else {
                    val shown = displayGramsForMode(grams, exercise.loadType, exercise.implementCount, dumbbellMode)
                    "${formatWeightKg(shown)} ${stringResource(R.string.unit_kg_short)} ($shortLabel)"
                }
            }
            val detail = when {
                loadStr == null -> stringResource(
                    R.string.drop_option_detail_no_load,
                    formatPersianInt(option.sets),
                    formatPersianInt(option.reps),
                )
                isCluster -> stringResource(
                    R.string.drop_option_detail_cluster,
                    loadStr,
                    formatPersianInt(option.sets),
                )
                else -> stringResource(
                    R.string.drop_option_detail,
                    loadStr,
                    formatPersianInt(option.sets),
                    formatPersianInt(option.reps),
                )
            }

            Surface(
                onClick = { onChoose(choice) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag(tag),
                shape = RoundedCornerShape(10.dp),
                color = colors.bgElev,
                border = BorderStroke(1.5.dp, if (isKeep) colors.borderStrong else colors.accent),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(if (isKeep) R.string.drop_keep_title else R.string.drop_lighter_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isKeep) colors.ink else colors.accent,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.drop_manual_hint),
            style = MaterialTheme.typography.labelSmall,
            color = colors.warnInk,
        )
    }
}
