package tech.levian.body.ui.settings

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalTime
import tech.levian.body.BuildConfig
import tech.levian.body.R
import tech.levian.body.contract.FeedbackSettings
import tech.levian.body.contract.RestAlerts
import tech.levian.body.contract.RestAvailability
import tech.levian.body.model.DumbbellEntryMode
import tech.levian.body.model.OnboardingAnswer
import tech.levian.body.model.OnboardingState
import tech.levian.body.ui.ThemeMode
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.RestAvailabilityBanner
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Settings screen (B5):
 * - Rest timer sound & vibration + notification availability (RestAlerts)
 * - Dumbbell entry mode, training style (bodyweight & clusters), training days & usual time
 * - Navigation to Equipment, Health & Movement Limits, Backup & Restore (with reminder badge), Updates
 * - Note that light/dark theme follows the system setting
 */
@Composable
fun SettingsScreen(
    onboarding: OnboardingState,
    restAlerts: RestAlerts?,
    backupReminderDue: Boolean,
    onSaveDumbbellMode: (DumbbellEntryMode) -> Unit,
    onSaveStyle: (OnboardingAnswer.TrainingStyle) -> Unit,
    onSaveSchedule: (OnboardingAnswer.Schedule) -> Unit,
    onOpenEquipment: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenFoodSetup: () -> Unit = {},
    onOpenReminders: () -> Unit = {},
    onOpenStreak: () -> Unit = {},
    onOpenBackup: () -> Unit,
    onOpenUpdates: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onSelectThemeMode: ((ThemeMode) -> Unit)? = null,
) {
    val colors = BadansaziThemeTokens.colors
    val dumbbellMode = onboarding.gym?.dumbbellMode ?: DumbbellEntryMode.PER_HAND
    val style = onboarding.style ?: OnboardingAnswer.TrainingStyle(bodyweight = true, clusters = false)
    val savedSchedule = onboarding.schedule ?: OnboardingAnswer.Schedule(
        days = setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY),
        time = LocalTime.of(18, 0),
        canReschedule = true,
    )

    val restAvailability by remember(restAlerts) {
        restAlerts?.availability ?: kotlinx.coroutines.flow.flowOf(RestAvailability.AVAILABLE)
    }.collectAsState(initial = RestAvailability.AVAILABLE)

    val feedbackSettings by remember(restAlerts) {
        restAlerts?.settings ?: kotlinx.coroutines.flow.flowOf(FeedbackSettings(sound = true, vibration = true))
    }.collectAsState(initial = FeedbackSettings(sound = true, vibration = true))

    var editingSchedule by remember { mutableStateOf(false) }
    var draftDays by remember(savedSchedule) { mutableStateOf(savedSchedule.days) }
    var draftHour by remember(savedSchedule) { mutableIntStateOf(savedSchedule.time.hour) }
    var draftMinute by remember(savedSchedule) { mutableIntStateOf(savedSchedule.time.minute) }
    var draftReschedule by remember(savedSchedule) { mutableStateOf(savedSchedule.canReschedule) }
    var savedBannerVisible by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("settings_screen"),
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
                    .testTag("settings_back_button"),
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
                text = stringResource(R.string.settings_screen_title),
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (savedBannerVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.easyBg)
                        .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("settings_saved_banner"),
                ) {
                    Text(
                        text = stringResource(R.string.settings_saved_feedback),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.easyInk,
                    )
                }
            }

            // Section 1: Rest timer alerts
            SettingsSectionCard(title = stringResource(R.string.settings_section_timer)) {
                if (restAlerts != null) {
                    RestAvailabilityBanner(
                        availability = restAvailability,
                        onEnableNotifications = { restAlerts.enableNotifications() },
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_sound_title),
                        description = stringResource(R.string.settings_sound_desc),
                        checked = feedbackSettings.sound,
                        tag = "settings_sound_toggle",
                        onToggle = { restAlerts.setSound(!feedbackSettings.sound) },
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_vibration_title),
                        description = stringResource(R.string.settings_vibration_desc),
                        checked = feedbackSettings.vibration,
                        tag = "settings_vibration_toggle",
                        onToggle = { restAlerts.setVibration(!feedbackSettings.vibration) },
                    )
                } else {
                    Text(
                        text = stringResource(R.string.settings_alerts_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
            }

            // Section 2: Training preferences
            SettingsSectionCard(title = stringResource(R.string.settings_section_training)) {
                Text(
                    text = stringResource(R.string.settings_dumbbell_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ModeChoiceChip(
                        text = stringResource(R.string.load_per_hand),
                        selected = dumbbellMode == DumbbellEntryMode.PER_HAND,
                        tag = "settings_db_per_hand",
                        onClick = {
                            onSaveDumbbellMode(DumbbellEntryMode.PER_HAND)
                            savedBannerVisible = true
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    ModeChoiceChip(
                        text = stringResource(R.string.load_both_hands),
                        selected = dumbbellMode == DumbbellEntryMode.BOTH_HANDS,
                        tag = "settings_db_both_hands",
                        onClick = {
                            onSaveDumbbellMode(DumbbellEntryMode.BOTH_HANDS)
                            savedBannerVisible = true
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }

                SettingsToggleRow(
                    title = stringResource(R.string.onb_style_bw_title),
                    description = stringResource(R.string.onb_style_bw_desc),
                    checked = style.bodyweight,
                    tag = "settings_bw_toggle",
                    onToggle = {
                        onSaveStyle(style.copy(bodyweight = !style.bodyweight, clusters = false))
                        savedBannerVisible = true
                    },
                )

                // Training days & usual time
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.settings_schedule_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                        val dayLabels = PERSIAN_WEEK_DAYS
                            .filter { it in savedSchedule.days }
                            .map { stringResource(it.persianLabelRes()) }
                        Text(
                            text = "${dayLabels.joinToString("، ")} · ${formatTimeHhMm(savedSchedule.time)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                    Surface(
                        onClick = { editingSchedule = !editingSchedule },
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .testTag("settings_edit_schedule_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgSubtle,
                        border = BorderStroke(1.dp, colors.borderStrong),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(
                                    if (editingSchedule) R.string.equip_done_steps
                                    else R.string.settings_schedule_edit,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.ink,
                            )
                        }
                    }
                }

                if (editingSchedule) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bgSubtle)
                            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .testTag("settings_schedule_editor"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.onb_schedule_days_label, formatPersianInt(draftDays.size)),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                        )
                        PERSIAN_WEEK_DAYS.chunked(4).forEach { rowDays ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                rowDays.forEach { day ->
                                    val selected = day in draftDays
                                    ModeChoiceChip(
                                        text = stringResource(day.persianLabelRes()),
                                        selected = selected,
                                        tag = "settings_day_${day.name}",
                                        onClick = {
                                            draftDays = if (selected && draftDays.size > 1) {
                                                draftDays - day
                                            } else if (!selected) {
                                                draftDays + day
                                            } else {
                                                draftDays
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(4 - rowDays.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.onb_schedule_time_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.ink,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SmallStepButton("+", "settings_time_plus") {
                                    val total = (draftHour * 60 + draftMinute + 30) % (24 * 60)
                                    draftHour = total / 60
                                    draftMinute = total % 60
                                }
                                Text(
                                    text = formatTimeHhMm(LocalTime.of(draftHour, draftMinute)),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink,
                                    fontWeight = FontWeight.Black,
                                )
                                SmallStepButton("−", "settings_time_minus") {
                                    val total = (draftHour * 60 + draftMinute - 30 + 24 * 60) % (24 * 60)
                                    draftHour = total / 60
                                    draftMinute = total % 60
                                }
                            }
                        }

                        SettingsToggleRow(
                            title = stringResource(R.string.onb_schedule_reschedule),
                            description = null,
                            checked = draftReschedule,
                            tag = "settings_reschedule_toggle",
                            onToggle = { draftReschedule = !draftReschedule },
                        )

                        BadansaziPrimaryButton(
                            text = stringResource(R.string.settings_schedule_done),
                            onClick = {
                                onSaveSchedule(
                                    OnboardingAnswer.Schedule(
                                        days = draftDays,
                                        time = LocalTime.of(draftHour, draftMinute),
                                        canReschedule = draftReschedule,
                                    ),
                                )
                                editingSchedule = false
                                savedBannerVisible = true
                            },
                            modifier = Modifier.testTag("settings_save_schedule_button"),
                        )
                    }
                }
            }

            // Section 3: Management links
            SettingsSectionCard(title = stringResource(R.string.settings_section_manage)) {
                SettingsNavRow(
                    title = stringResource(R.string.settings_item_equipment_title),
                    subtitle = stringResource(R.string.settings_item_equipment_desc),
                    tag = "settings_open_equipment",
                    onClick = onOpenEquipment,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_item_health_title),
                    subtitle = stringResource(R.string.settings_item_health_desc),
                    tag = "settings_open_health",
                    onClick = onOpenHealth,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_item_food_title),
                    subtitle = stringResource(R.string.settings_item_food_desc),
                    tag = "settings_open_food",
                    onClick = onOpenFoodSetup,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_item_reminders_title),
                    subtitle = stringResource(R.string.settings_item_reminders_desc),
                    tag = "settings_open_reminders",
                    onClick = onOpenReminders,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_item_streak_title),
                    subtitle = stringResource(R.string.settings_item_streak_desc),
                    tag = "settings_open_streak",
                    onClick = onOpenStreak,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_item_backup_title),
                    subtitle = stringResource(R.string.settings_item_backup_desc),
                    badgeText = if (backupReminderDue) stringResource(R.string.settings_item_backup_due_badge) else null,
                    tag = "settings_open_backup",
                    onClick = onOpenBackup,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_item_updates_title),
                    subtitle = stringResource(R.string.settings_item_updates_desc),
                    tag = "settings_open_updates",
                    onClick = onOpenUpdates,
                )
            }

            // Section 4: Appearance & version
            SettingsSectionCard(title = stringResource(R.string.settings_section_appearance)) {
                if (onSelectThemeMode != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ModeChoiceChip(
                            text = stringResource(R.string.settings_theme_system),
                            selected = themeMode == ThemeMode.SYSTEM,
                            tag = "settings_theme_system",
                            onClick = { onSelectThemeMode(ThemeMode.SYSTEM) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        ModeChoiceChip(
                            text = stringResource(R.string.settings_theme_dark),
                            selected = themeMode == ThemeMode.DARK,
                            tag = "settings_theme_dark",
                            onClick = { onSelectThemeMode(ThemeMode.DARK) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        ModeChoiceChip(
                            text = stringResource(R.string.settings_theme_light),
                            selected = themeMode == ThemeMode.LIGHT,
                            tag = "settings_theme_light",
                            onClick = { onSelectThemeMode(ThemeMode.LIGHT) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.settings_theme_follows_system),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.settings_version_label,
                        toPersianDigits(BuildConfig.VERSION_NAME),
                        formatPersianInt(BuildConfig.VERSION_CODE),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
        content()
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    description: String?,
    checked: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = colors.bgSubtle,
        border = BorderStroke(1.dp, if (checked) colors.accent else colors.border),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                if (description != null) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (checked) colors.accent else colors.bgElev)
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
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
    badgeText: String? = null,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = colors.bgSubtle,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                    if (badgeText != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.warnBg)
                                .border(1.dp, colors.warnBorder, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.warnInk,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "‹",
                style = MaterialTheme.typography.titleLarge,
                color = colors.inkMuted,
            )
        }
    }
}

@Composable
private fun ModeChoiceChip(
    text: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 44.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.accent else colors.bgSubtle,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.borderStrong),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.accentInk else colors.ink,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun SmallStepButton(
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.borderStrong),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                fontWeight = FontWeight.Black,
            )
        }
    }
}
