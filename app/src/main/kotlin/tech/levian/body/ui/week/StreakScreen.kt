package tech.levian.body.ui.week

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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.session.BadansaziBottomSheetOverlay
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Streak, pauses (illness / injury / travel), per-muscle weekly volume debt, and plain-Persian rules (STK-01..06, 9.9).
 */
@Composable
fun StreakScreen(
    weekStatus: WeekStatus?,
    pauses: List<Pause>,
    today: LocalDate,
    onAddPause: suspend (PauseDraft) -> SaveResult,
    onEndPause: suspend (Long, LocalDate) -> SaveResult,
    onOpenMoveSession: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val referenceDate = weekStatus?.asOf ?: today
    var showAddPauseSheet by remember { mutableStateOf(false) }
    var endingPause by remember { mutableStateOf<Pause?>(null) }
    var feedbackBannerRes by remember { mutableStateOf<Int?>(null) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("streak_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                        .testTag("streak_back_button"),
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
                    text = stringResource(R.string.streak_screen_title),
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
                    .navigationBarsPadding()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                feedbackBannerRes?.let { res ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.easyBg)
                            .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("streak_feedback_banner"),
                    ) {
                        Text(stringResource(res), style = MaterialTheme.typography.labelMedium, color = colors.easyInk)
                    }
                }
                errorRes?.let { res ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.painBg)
                            .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("streak_error_banner"),
                    ) {
                        Text(stringResource(res), style = MaterialTheme.typography.labelMedium, color = colors.painInk)
                    }
                }

                // 1. Current week summary + streak & shields
                if (weekStatus != null) {
                    WeekOverviewCard(
                        weekStatus = weekStatus,
                        onOpenMoveSession = onOpenMoveSession,
                    )
                }

                // 2. Per-muscle volume debt (this week only)
                VolumeDebtCard(debt = weekStatus?.debt.orEmpty())

                // 3. Pauses (illness / injury / travel)
                PausesCard(
                    pauses = pauses,
                    onOpenAdd = {
                        errorRes = null
                        feedbackBannerRes = null
                        showAddPauseSheet = true
                    },
                    onOpenEnd = { pause ->
                        errorRes = null
                        feedbackBannerRes = null
                        endingPause = pause
                    },
                )

                // 4. Plain-Persian rules card
                StreakRulesCard()
            }
        }

        if (showAddPauseSheet) {
            AddPauseSheet(
                defaultStart = referenceDate,
                isWorking = isWorking,
                onSave = { draft ->
                    scope.launch {
                        isWorking = true
                        try {
                            when (val res = onAddPause(draft)) {
                                SaveResult.SAVED -> {
                                    showAddPauseSheet = false
                                    errorRes = null
                                    feedbackBannerRes = R.string.streak_pause_saved_banner
                                }
                                else -> errorRes = res.messageRes()
                            }
                        } finally {
                            isWorking = false
                        }
                    }
                },
                onDismiss = { showAddPauseSheet = false },
            )
        }

        endingPause?.let { pause ->
            EndPauseSheet(
                pause = pause,
                referenceDate = referenceDate,
                isWorking = isWorking,
                onConfirm = { newLastDay ->
                    scope.launch {
                        isWorking = true
                        try {
                            when (val res = onEndPause(pause.id, newLastDay)) {
                                SaveResult.SAVED -> {
                                    endingPause = null
                                    errorRes = null
                                    feedbackBannerRes = R.string.streak_pause_ended_banner
                                }
                                else -> errorRes = res.messageRes()
                            }
                        } finally {
                            isWorking = false
                        }
                    }
                },
                onDismiss = { endingPause = null },
            )
        }
    }
}

@Composable
private fun WeekOverviewCard(
    weekStatus: WeekStatus,
    onOpenMoveSession: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.bgElev)
            .border(1.5.dp, colors.border, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("streak_overview_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (weekStatus.required == 0) {
                stringResource(R.string.home_week_strip_neutral)
            } else {
                stringResource(
                    R.string.streak_week_progress,
                    formatPersianInt(weekStatus.done),
                    formatPersianInt(weekStatus.required),
                )
            },
            style = MaterialTheme.typography.headlineSmall,
            color = colors.ink,
        )

        Text(
            text = stringResource(R.string.streak_days_until_friday, formatPersianInt(weekStatus.daysLeft)),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )

        if (weekStatus.reasons.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                weekStatus.reasons.distinct().take(3).forEach { reason ->
                    val isWarn = reason == WeekReason.AT_RISK || reason == WeekReason.MISSED || reason == WeekReason.STREAK_RESET
                    val isGood = reason == WeekReason.COMPLETE || reason == WeekReason.SHIELD_EARNED || reason == WeekReason.ON_TRACK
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
                            .testTag("streak_reason_${reason.name}"),
                    ) {
                        Text(
                            text = stringResource(reason.labelRes()),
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
        }

        // Streak & Shield tiles
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StreakStatTile(
                label = stringResource(R.string.streak_stat_weeks_label),
                value = stringResource(R.string.streak_stat_weeks_value, formatPersianInt(weekStatus.streakWeeks)),
                tag = "streak_stat_weeks",
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            StreakStatTile(
                label = stringResource(R.string.streak_stat_shields_label),
                value = stringResource(R.string.streak_stat_shields_value, formatPersianInt(weekStatus.shields)),
                tag = "streak_stat_shields",
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }

        weekStatus.pausedUntil?.let { until ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSubtle)
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(8.dp))
                    .padding(10.dp)
                    .testTag("streak_paused_banner"),
            ) {
                Text(
                    text = stringResource(R.string.streak_paused_banner, formatJalaliDate(until)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.ink,
                )
            }
        }

        weekStatus.movedTo?.let { movedDate ->
            val sessionLabel = stringResource((weekStatus.pendingSession ?: SessionType.UPPER_A).labelRes())
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent, RoundedCornerShape(8.dp))
                    .padding(10.dp)
                    .testTag("streak_moved_banner"),
            ) {
                Text(
                    text = stringResource(
                        R.string.streak_moved_banner,
                        sessionLabel,
                        formatPersianWeekdayAndJalaliDate(movedDate, context),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.accent,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        weekStatus.pendingSession?.let { pending ->
            BadansaziSecondaryButton(
                text = stringResource(R.string.streak_move_pending_btn, stringResource(pending.labelRes())),
                onClick = onOpenMoveSession,
                modifier = Modifier.testTag("streak_move_session_button"),
            )
        }
    }
}

@Composable
private fun StreakStatTile(
    label: String,
    value: String,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSubtle)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun VolumeDebtCard(debt: Map<Muscle, Int>) {
    val colors = BadansaziThemeTokens.colors
    val activeDebt = debt.entries.filter { it.value > 0 }.sortedByDescending { it.value }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(14.dp)
            .testTag("streak_debt_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.streak_debt_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
        Text(
            text = stringResource(R.string.streak_debt_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )

        if (activeDebt.isEmpty()) {
            Text(
                text = stringResource(R.string.streak_debt_empty),
                style = MaterialTheme.typography.bodySmall,
                color = colors.easyInk,
            )
        } else {
            activeDebt.forEach { (muscle, sets) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSubtle)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("streak_debt_${muscle.name}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(muscle.labelRes()),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.streak_debt_sets, formatPersianInt(sets)),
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
private fun PausesCard(
    pauses: List<Pause>,
    onOpenAdd: () -> Unit,
    onOpenEnd: (Pause) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(14.dp)
            .testTag("streak_pauses_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.streak_pauses_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
        Text(
            text = stringResource(R.string.streak_pauses_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )

        if (pauses.isEmpty()) {
            Text(
                text = stringResource(R.string.streak_pauses_empty),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        } else {
            pauses.forEach { pause ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSubtle)
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("streak_pause_row_${pause.id}"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.streak_pause_range,
                            stringResource(pause.period.kind.labelRes()),
                            formatJalaliDate(pause.period.firstDay),
                            formatJalaliDate(pause.period.lastDay),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    if (pause.period.lastDay > pause.period.firstDay) {
                        Surface(
                            onClick = { onOpenEnd(pause) },
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("streak_end_pause_${pause.id}"),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.bgElev,
                            border = BorderStroke(1.dp, colors.borderStrong),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.streak_pause_end_btn),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.ink,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.streak_pause_add_btn),
            onClick = onOpenAdd,
            modifier = Modifier.testTag("streak_add_pause_button"),
        )
    }
}

@Composable
private fun StreakRulesCard() {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(14.dp)
            .testTag("streak_rules_card"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.streak_rules_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
        Text(stringResource(R.string.streak_rule_week), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        Text(stringResource(R.string.streak_rule_shield), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        Text(stringResource(R.string.streak_rule_pause), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        Text(stringResource(R.string.streak_rule_debt), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
    }
}

@Composable
private fun AddPauseSheet(
    defaultStart: LocalDate,
    isWorking: Boolean,
    onSave: (PauseDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current

    var kind by remember { mutableStateOf(PauseKind.ILLNESS) }
    var firstDay by remember(defaultStart) { mutableStateOf(defaultStart) }
    var lastDay by remember(defaultStart) { mutableStateOf(defaultStart.plusDays(2)) }

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.pause_sheet_title),
        onDismiss = onDismiss,
        sheetTag = "add_pause_sheet",
        footer = {
            BadansaziPrimaryButton(
                text = stringResource(R.string.pause_sheet_save_btn),
                enabled = !isWorking,
                onClick = { onSave(PauseDraft(kind = kind, firstDay = firstDay, lastDay = lastDay)) },
                modifier = Modifier.testTag("pause_save_button"),
            )
            BadansaziSecondaryButton(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            )
        },
    ) {
        Text(
            text = stringResource(R.string.pause_sheet_kind_label),
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PauseKind.entries.forEach { option ->
                val selected = kind == option
                Surface(
                    onClick = { kind = option },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .testTag("pause_kind_${option.name}"),
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) colors.accent else colors.bgSubtle,
                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.borderStrong),
                ) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(option.labelRes()),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) colors.accentInk else colors.ink,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        DateStepperRow(
            label = stringResource(R.string.pause_sheet_start_label),
            value = formatPersianWeekdayAndJalaliDate(firstDay, context),
            minusTag = "pause_start_minus",
            plusTag = "pause_start_plus",
            onMinus = {
                firstDay = firstDay.minusDays(1)
            },
            onPlus = {
                firstDay = firstDay.plusDays(1)
                if (lastDay < firstDay) lastDay = firstDay
            },
        )

        DateStepperRow(
            label = stringResource(R.string.pause_sheet_end_label),
            value = formatPersianWeekdayAndJalaliDate(lastDay, context),
            minusTag = "pause_end_minus",
            plusTag = "pause_end_plus",
            minusEnabled = lastDay > firstDay,
            onMinus = {
                if (lastDay > firstDay) lastDay = lastDay.minusDays(1)
            },
            onPlus = {
                lastDay = lastDay.plusDays(1)
            },
        )
    }
}

@Composable
private fun EndPauseSheet(
    pause: Pause,
    referenceDate: LocalDate,
    isWorking: Boolean,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current

    val initialEnd = remember(pause, referenceDate) {
        val clamped = referenceDate.coerceIn(pause.period.firstDay, pause.period.lastDay)
        if (clamped == pause.period.lastDay && pause.period.lastDay > pause.period.firstDay) {
            pause.period.lastDay.minusDays(1)
        } else {
            clamped
        }
    }
    var selectedEnd by remember(pause, initialEnd) { mutableStateOf(initialEnd) }

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.pause_end_sheet_title),
        onDismiss = onDismiss,
        sheetTag = "end_pause_sheet",
        footer = {
            BadansaziPrimaryButton(
                text = stringResource(R.string.pause_end_sheet_save_btn),
                enabled = !isWorking,
                onClick = { onConfirm(selectedEnd) },
                modifier = Modifier.testTag("pause_end_confirm_button"),
            )
            BadansaziSecondaryButton(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            )
        },
    ) {
        Text(
            text = stringResource(R.string.pause_end_sheet_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )
        DateStepperRow(
            label = stringResource(R.string.pause_sheet_end_label),
            value = formatPersianWeekdayAndJalaliDate(selectedEnd, context),
            minusTag = "pause_shorten_minus",
            plusTag = "pause_shorten_plus",
            minusEnabled = selectedEnd > pause.period.firstDay,
            plusEnabled = selectedEnd < pause.period.lastDay,
            onMinus = { if (selectedEnd > pause.period.firstDay) selectedEnd = selectedEnd.minusDays(1) },
            onPlus = { if (selectedEnd < pause.period.lastDay) selectedEnd = selectedEnd.plusDays(1) },
        )
    }
}

@Composable
private fun DateStepperRow(
    label: String,
    value: String,
    minusTag: String,
    plusTag: String,
    minusEnabled: Boolean = true,
    plusEnabled: Boolean = true,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSubtle)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.inkMuted,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onMinus,
                enabled = minusEnabled,
                modifier = Modifier
                    .size(44.dp)
                    .testTag(minusTag),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgElev,
                border = BorderStroke(1.dp, colors.borderStrong),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "−",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (minusEnabled) colors.ink else colors.inkMuted,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Surface(
                onClick = onPlus,
                enabled = plusEnabled,
                modifier = Modifier
                    .size(44.dp)
                    .testTag(plusTag),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgElev,
                border = BorderStroke(1.dp, colors.borderStrong),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "+",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (plusEnabled) colors.ink else colors.inkMuted,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }
    }
}
