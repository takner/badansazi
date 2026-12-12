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
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/** Returns Saturday of the Saturday–Friday Persian training week containing [date]. */
internal fun persianTrainingWeekStart(date: LocalDate): LocalDate =
    date.minusDays(((date.dayOfWeek.value + 1) % 7).toLong())

/**
 * One-tap Move Session screen (STK-05, NTF-01).
 * Also targeted directly from notification intents via [tech.levian.body.ui.AppRoutes.MOVE_SESSION].
 */
@Composable
fun MoveSessionScreen(
    weekStatus: WeekStatus?,
    pauses: List<Pause>,
    canStartShortSession: Boolean,
    onMoveSession: suspend (LocalDate) -> SaveResult,
    onStartShortSession: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var movedFeedbackDate by remember { mutableStateOf<LocalDate?>(null) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("move_session_screen"),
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
                    .testTag("move_session_back_button"),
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
                text = stringResource(R.string.move_session_title),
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
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            movedFeedbackDate?.let { savedDate ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.easyBg)
                        .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                        .testTag("move_session_saved_banner"),
                ) {
                    Text(
                        text = stringResource(
                            R.string.move_session_saved_banner,
                            formatPersianWeekdayAndJalaliDate(savedDate, context),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.easyInk,
                        fontWeight = FontWeight.Bold,
                    )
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
                        .testTag("move_session_error_banner"),
                ) {
                    Text(stringResource(res), style = MaterialTheme.typography.labelMedium, color = colors.painInk)
                }
            }

            val pending = weekStatus?.pendingSession
            if (weekStatus == null || pending == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(16.dp)
                        .testTag("move_session_empty_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.move_session_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.move_session_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
            } else {
                // Pending session context card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.move_session_subtitle,
                            stringResource(pending.labelRes()),
                            formatPersianInt(weekStatus.done),
                            formatPersianInt(weekStatus.required),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    weekStatus.movedTo?.let { currentMoved ->
                        Text(
                            text = stringResource(
                                R.string.move_session_current_moved,
                                formatPersianWeekdayAndJalaliDate(currentMoved, context),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("move_session_current_moved"),
                        )
                    }
                    Text(
                        text = stringResource(R.string.move_session_rule_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }

                // One-tap Saturday..Friday day list
                val saturday = persianTrainingWeekStart(weekStatus.asOf)
                val weekDays = (0L..6L).map(saturday::plusDays)

                weekDays.forEach { date ->
                    val isPast = date < weekStatus.asOf
                    val isPaused = pauses.any { date in it.period.firstDay..it.period.lastDay }
                    val isSelected = date == weekStatus.movedTo
                    val isToday = date == weekStatus.asOf
                    val selectable = !isPast && !isPaused

                    Surface(
                        onClick = {
                            if (selectable && !isWorking) {
                                scope.launch {
                                    isWorking = true
                                    try {
                                        when (val res = onMoveSession(date)) {
                                            SaveResult.SAVED -> {
                                                errorRes = null
                                                movedFeedbackDate = date
                                            }
                                            else -> errorRes = res.messageRes()
                                        }
                                    } finally {
                                        isWorking = false
                                    }
                                }
                            }
                        },
                        enabled = selectable && !isWorking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("move_day_$date"),
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            isSelected -> colors.accentSoft
                            selectable -> colors.bgElev
                            else -> colors.bgSubtle
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = when {
                                isSelected -> colors.accent
                                selectable -> colors.borderStrong
                                else -> colors.border
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(date.dayOfWeek.persianLabelRes()),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (selectable) colors.ink else colors.inkMuted,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = formatJalaliDate(date),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (isToday) {
                                    DayStatusPill(
                                        text = stringResource(R.string.move_session_today_badge),
                                        accent = false,
                                    )
                                }
                                when {
                                    isSelected -> DayStatusPill(
                                        text = stringResource(R.string.move_session_selected_badge),
                                        accent = true,
                                    )
                                    isPaused -> DayStatusPill(
                                        text = stringResource(R.string.move_session_paused_badge),
                                        accent = false,
                                    )
                                    isPast -> DayStatusPill(
                                        text = stringResource(R.string.move_session_past_badge),
                                        accent = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fixed footer above system navigation bar
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgElev)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (canStartShortSession && weekStatus?.pendingSession != null) {
                BadansaziSecondaryButton(
                    text = stringResource(R.string.move_session_or_short_btn),
                    onClick = onStartShortSession,
                    modifier = Modifier.testTag("move_start_short_button"),
                )
            }
            BadansaziPrimaryButton(
                text = stringResource(R.string.move_session_back_home),
                onClick = onBack,
                modifier = Modifier.testTag("move_session_done_button"),
            )
        }
    }
}

@Composable
private fun DayStatusPill(text: String, accent: Boolean) {
    val colors = BadansaziThemeTokens.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (accent) colors.accent else colors.bgSubtle)
            .border(1.dp, if (accent) colors.accent else colors.border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) colors.accentInk else colors.inkMuted,
            fontWeight = FontWeight.Bold,
        )
    }
}
