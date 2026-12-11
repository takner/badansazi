package tech.levian.body.ui.week

import android.content.Intent
import android.provider.Settings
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
import java.time.LocalTime
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.contract.RestAlerts
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

private fun shiftLocalTime(time: LocalTime, deltaMinutes: Int): LocalTime {
    val total = ((time.hour * 60 + time.minute + deltaMinutes) % 1440 + 1440) % 1440
    return LocalTime.of(total / 60, total % 60)
}

/**
 * Reminder settings screen (NTF-01..05):
 * - Permission status banner with action to open Android notification settings
 * - Every [ReminderKind] toggle + exact real-data example notification text
 * - Training reminder time, quiet hours (default 22:00..08:00), and lock-screen detail (default OFF)
 * - Fixed save footer above system navigation bar
 */
@Composable
fun ReminderSettingsScreen(
    settings: ReminderSettings,
    permission: Boolean?,
    defaultTrainingTime: LocalTime,
    weekStatus: WeekStatus?,
    nextSessionType: SessionType?,
    comparisonDays: Int,
    restAlerts: RestAlerts?,
    onSave: suspend (ReminderSettings) -> SaveResult,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var enabledKinds by remember(settings) { mutableStateOf(settings.enabled) }
    var trainingTime by remember(settings, defaultTrainingTime) {
        mutableStateOf(settings.trainingTime ?: defaultTrainingTime)
    }
    var quietStart by remember(settings) { mutableStateOf(settings.quietStart) }
    var quietEnd by remember(settings) { mutableStateOf(settings.quietEnd) }
    var lockScreenDetail by remember(settings) { mutableStateOf(settings.lockScreenDetail) }

    var savedBanner by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    fun openSystemNotificationSettings() {
        if (restAlerts != null) {
            restAlerts.enableNotifications()
            return
        }
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // No activity available in Robolectric or restricted device
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("reminders_screen"),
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
                    .testTag("reminders_back_button"),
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
                text = stringResource(R.string.reminders_screen_title),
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Permission state card
            when (permission) {
                false -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.warnBg)
                            .border(1.5.dp, colors.warnBorder, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .testTag("reminders_permission_denied_banner"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.reminders_perm_denied_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.warnInk,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.reminders_perm_denied_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warnInk,
                        )
                        BadansaziSecondaryButton(
                            text = stringResource(R.string.reminders_perm_open_settings),
                            onClick = ::openSystemNotificationSettings,
                            modifier = Modifier.testTag("reminders_open_system_settings"),
                        )
                    }
                }
                true -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.easyBg)
                            .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("reminders_permission_granted_banner"),
                    ) {
                        Text(
                            text = stringResource(R.string.reminders_perm_granted),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.easyInk,
                        )
                    }
                }
                null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgElev)
                            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("reminders_permission_checking_banner"),
                    ) {
                        Text(
                            text = stringResource(R.string.reminders_perm_checking),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkMuted,
                        )
                    }
                }
            }

            if (savedBanner) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.easyBg)
                        .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                        .testTag("reminders_saved_banner"),
                ) {
                    Text(
                        text = stringResource(R.string.reminders_saved_banner),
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
                        .testTag("reminders_error_banner"),
                ) {
                    Text(stringResource(res), style = MaterialTheme.typography.labelMedium, color = colors.painInk)
                }
            }

            // Quiet policy summary
            Text(
                text = stringResource(R.string.reminders_intro_note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )

            // Reminder kinds with exact real-data text examples
            Text(
                text = stringResource(R.string.reminders_section_kinds),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )

            ReminderKind.entries.forEach { kind ->
                val checked = kind in enabledKinds
                val exampleText = remember(kind, weekStatus, nextSessionType, comparisonDays) {
                    formatReminderExample(
                        kind = kind,
                        weekStatus = weekStatus,
                        nextSessionType = nextSessionType,
                        comparisonDays = comparisonDays,
                        context = context,
                    )
                }
                ReminderKindCard(
                    kind = kind,
                    checked = checked,
                    exampleText = exampleText,
                    onToggle = {
                        enabledKinds = if (checked) enabledKinds - kind else enabledKinds + kind
                        savedBanner = false
                        errorRes = null
                    },
                )
            }

            // Schedule & quiet hours
            Text(
                text = stringResource(R.string.reminders_section_schedule),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )

            ReminderTimeStepperCard(
                label = stringResource(R.string.reminders_time_label),
                time = trainingTime,
                tagPrefix = "reminders_time",
                onMinus = {
                    trainingTime = shiftLocalTime(trainingTime, -30)
                    savedBanner = false
                },
                onPlus = {
                    trainingTime = shiftLocalTime(trainingTime, 30)
                    savedBanner = false
                },
            )
            ReminderTimeStepperCard(
                label = stringResource(R.string.reminders_quiet_start_label),
                time = quietStart,
                tagPrefix = "reminders_quiet_start",
                onMinus = {
                    quietStart = shiftLocalTime(quietStart, -30)
                    savedBanner = false
                },
                onPlus = {
                    quietStart = shiftLocalTime(quietStart, 30)
                    savedBanner = false
                },
            )
            ReminderTimeStepperCard(
                label = stringResource(R.string.reminders_quiet_end_label),
                time = quietEnd,
                tagPrefix = "reminders_quiet_end",
                onMinus = {
                    quietEnd = shiftLocalTime(quietEnd, -30)
                    savedBanner = false
                },
                onPlus = {
                    quietEnd = shiftLocalTime(quietEnd, 30)
                    savedBanner = false
                },
            )
            Text(
                text = stringResource(R.string.reminders_quiet_note),
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted,
            )

            // Lock-screen detail privacy toggle (default OFF)
            Text(
                text = stringResource(R.string.reminders_section_privacy),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )

            Surface(
                onClick = {
                    lockScreenDetail = !lockScreenDetail
                    savedBanner = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reminders_lock_screen_toggle"),
                shape = RoundedCornerShape(12.dp),
                color = colors.bgElev,
                border = BorderStroke(
                    width = if (lockScreenDetail) 1.5.dp else 1.dp,
                    color = if (lockScreenDetail) colors.accent else colors.border,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.reminders_lock_screen_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(
                                if (lockScreenDetail) R.string.reminders_lock_screen_on_desc
                                else R.string.reminders_lock_screen_off_desc,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                    OnOffPill(checked = lockScreenDetail)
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
        ) {
            BadansaziPrimaryButton(
                text = stringResource(R.string.reminders_save_btn),
                enabled = !isSaving,
                onClick = {
                    scope.launch {
                        isSaving = true
                        try {
                            val updated = ReminderSettings(
                                enabled = enabledKinds,
                                trainingTime = trainingTime,
                                quietStart = quietStart,
                                quietEnd = quietEnd,
                                lockScreenDetail = lockScreenDetail,
                            )
                            when (val res = onSave(updated)) {
                                SaveResult.SAVED -> {
                                    errorRes = null
                                    savedBanner = true
                                }
                                else -> errorRes = res.messageRes()
                            }
                        } finally {
                            isSaving = false
                        }
                    }
                },
                modifier = Modifier.testTag("reminders_save_button"),
            )
        }
    }
}

@Composable
private fun ReminderKindCard(
    kind: ReminderKind,
    checked: Boolean,
    exampleText: String,
    onToggle: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reminder_kind_${kind.name}"),
        shape = RoundedCornerShape(12.dp),
        color = colors.bgElev,
        border = BorderStroke(
            width = if (checked) 1.5.dp else 1.dp,
            color = if (checked) colors.accent else colors.border,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(kind.titleRes()),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(kind.descRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
                OnOffPill(checked = checked)
            }

            // Exact example preview box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSubtle)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(10.dp)
                    .testTag("reminder_example_${kind.name}"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.reminders_example_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                )
                Text(
                    text = exampleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.ink,
                )
            }
        }
    }
}

@Composable
private fun OnOffPill(checked: Boolean) {
    val colors = BadansaziThemeTokens.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (checked) colors.accent else colors.bgSubtle)
            .border(1.dp, if (checked) colors.accent else colors.borderStrong, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = stringResource(if (checked) R.string.onb_style_on else R.string.onb_style_off),
            style = MaterialTheme.typography.labelMedium,
            color = if (checked) colors.accentInk else colors.inkMuted,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ReminderTimeStepperCard(
    label: String,
    time: LocalTime,
    tagPrefix: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        Surface(
            onClick = onMinus,
            modifier = Modifier
                .size(44.dp)
                .testTag("${tagPrefix}_minus"),
            shape = RoundedCornerShape(8.dp),
            color = colors.bgSubtle,
            border = BorderStroke(1.dp, colors.borderStrong),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("−", style = MaterialTheme.typography.titleMedium, color = colors.ink, fontWeight = FontWeight.Black)
            }
        }
        Text(
            text = formatTimeHhMm(time),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            fontWeight = FontWeight.Black,
            modifier = Modifier.testTag("${tagPrefix}_value"),
        )
        Surface(
            onClick = onPlus,
            modifier = Modifier
                .size(44.dp)
                .testTag("${tagPrefix}_plus"),
            shape = RoundedCornerShape(8.dp),
            color = colors.bgSubtle,
            border = BorderStroke(1.dp, colors.borderStrong),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("+", style = MaterialTheme.typography.titleMedium, color = colors.ink, fontWeight = FontWeight.Black)
            }
        }
    }
}
