package tech.levian.body.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.health.ClosedGateCard
import tech.levian.body.ui.health.HealthQuestionnaireForm
import tech.levian.body.ui.health.allHealthQuestionKeys
import tech.levian.body.ui.health.firstUnansweredKey
import tech.levian.body.ui.health.remainingUnansweredCount
import tech.levian.body.ui.theme.BadansaziThemeTokens

private val DEFAULT_DAYS = setOf(
    DayOfWeek.SATURDAY,
    DayOfWeek.MONDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
)
private val DURATION_PRESETS = listOf(25, 45, 60, 75)
private val TIME_PRESETS = listOf(
    LocalTime.of(8, 0),
    LocalTime.of(12, 0),
    LocalTime.of(17, 0),
    LocalTime.of(18, 0),
    LocalTime.of(20, 0),
)

/**
 * Six-step onboarding wizard in the exact PRD ONB order:
 * DISCLAIMER -> PROFILE -> HEALTH -> EQUIPMENT -> TRAINING_STYLE -> SCHEDULE.
 * Saves step-by-step via [onSaveStep] and resumes automatically at [state.currentStep].
 * Never allows advancing past HEALTH while [gate] is closed (HLT-02, HLT-10).
 */
@Composable
fun OnboardingWizardScreen(
    state: OnboardingState,
    gate: TrainingGate,
    screening: HealthScreening,
    equipment: List<Equipment>,
    nowProvider: () -> Instant,
    today: LocalDate,
    onSaveStep: (OnboardingAnswer) -> Unit,
    onConfirmClearance: (LocalDate) -> Unit,
    onOpenSpecialistLimits: () -> Unit,
    onRestoreBackup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    // Start at the exact persisted step so closing mid-wizard resumes cleanly (ONB-01),
    // and only advance viewedStep forward when Room finishes older async writes so fast taps never bounce backward.
    var viewedStep by remember { mutableStateOf(state.currentStep) }
    LaunchedEffect(state.currentStep) {
        if (state.currentStep.ordinal > viewedStep.ordinal) {
            viewedStep = state.currentStep
        }
    }

    // If health answers are saved but gate is closed, stop at the closed-gate screen (HLT-02 / HLT-10)
    val healthSavedAndBlocked = state.health?.answers?.complete == true && gate != TrainingGate.Open &&
        viewedStep != OnboardingStep.DISCLAIMER && viewedStep != OnboardingStep.PROFILE && viewedStep != OnboardingStep.HEALTH

    val effectiveStep = if (viewedStep == OnboardingStep.COMPLETE) OnboardingStep.SCHEDULE else viewedStep
    val stepNumber = when (effectiveStep) {
        OnboardingStep.DISCLAIMER -> 1
        OnboardingStep.PROFILE -> 2
        OnboardingStep.HEALTH -> 3
        OnboardingStep.EQUIPMENT -> 4
        OnboardingStep.TRAINING_STYLE -> 5
        OnboardingStep.SCHEDULE, OnboardingStep.COMPLETE -> 6
    }

    // Step 1: Disclaimer
    var disclaimerChecked by remember(state.disclaimer) { mutableStateOf(state.disclaimer != null) }

    // Step 2: Profile (sensible defaults, no height, optional body weight)
    var goal by remember(state.profile) { mutableStateOf(state.profile?.goal ?: GoalType.PERFORMANCE) }
    var focusMuscle by remember(state.profile) { mutableStateOf(state.profile?.focus ?: Muscle.CHEST) }
    var ageYears by remember(state.profile) { mutableIntStateOf(state.profile?.ageYears ?: 30) }
    var experience by remember(state.profile) { mutableStateOf(state.profile?.experience ?: Experience.INTERMEDIATE) }
    var durationMinutes by remember(state.profile) { mutableIntStateOf(state.profile?.durationMinutes ?: 60) }
    var weightText by remember(state.profile) {
        mutableStateOf(
            state.profile?.bodyWeightGrams?.let {
                toLatinDigits(formatBodyWeightKg(it)).replace("\u2066", "").replace("\u2069", "")
            } ?: "",
        )
    }

    // Step 3: Health (NEVER preselected)
    var healthAnswers by remember(state.health, screening.answers) {
        mutableStateOf(state.health?.answers ?: screening.answers)
    }

    // Step 4: Equipment + dumbbell mode
    var gymItems by remember(state.gym, equipment) {
        mutableStateOf(state.gym?.items ?: equipment)
    }
    var dumbbellMode by remember(state.gym) {
        mutableStateOf(state.gym?.dumbbellMode ?: DumbbellEntryMode.PER_HAND)
    }

    // Step 5: Training style (both ON by default, completely independent)
    var allowBodyweight by remember(state.style) { mutableStateOf(state.style?.bodyweight ?: true) }
    var allowClusters by remember(state.style) { mutableStateOf(state.style?.clusters ?: true) }

    // Step 6: Schedule (Persian week starting Saturday)
    var selectedDays by remember(state.schedule) { mutableStateOf(state.schedule?.days ?: DEFAULT_DAYS) }
    var usualTime by remember(state.schedule) { mutableStateOf(state.schedule?.time ?: LocalTime.of(18, 0)) }
    var canReschedule by remember(state.schedule) { mutableStateOf(state.schedule?.canReschedule ?: true) }

    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val healthRequesters = remember { allHealthQuestionKeys().associateWith { BringIntoViewRequester() } }
    var highlightedHealthKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(effectiveStep, healthSavedAndBlocked) {
        scrollState.scrollTo(0)
        highlightedHealthKey = null
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("onboarding_wizard"),
    ) {
        // Top header with step counter & back button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgElev)
                .statusBarsPadding()
                .displayCutoutPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (stepNumber > 1 && !healthSavedAndBlocked) {
                    Surface(
                        onClick = {
                            viewedStep = when (effectiveStep) {
                                OnboardingStep.PROFILE -> OnboardingStep.DISCLAIMER
                                OnboardingStep.HEALTH -> OnboardingStep.PROFILE
                                OnboardingStep.EQUIPMENT -> OnboardingStep.HEALTH
                                OnboardingStep.TRAINING_STYLE -> OnboardingStep.EQUIPMENT
                                OnboardingStep.SCHEDULE -> OnboardingStep.TRAINING_STYLE
                                else -> OnboardingStep.DISCLAIMER
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .testTag("onb_back_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgSubtle,
                        border = BorderStroke(1.dp, colors.border),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.onb_back),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.ink,
                            )
                        }
                    }
                } else {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.first_run),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                        )
                    }
                }

                Text(
                    text = stringResource(
                        R.string.onb_step_counter,
                        formatPersianInt(stepNumber),
                        formatPersianInt(6),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accent,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.testTag("onb_step_counter"),
                )
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(colors.border)) {
                Box(
                    Modifier
                        .fillMaxWidth(stepNumber / 6f)
                        .fillMaxHeight()
                        .background(colors.accent),
                )
            }
        }

        // Scrollable step body
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (healthSavedAndBlocked) {
                ClosedGateCard(
                    gate = gate,
                    screening = screening,
                    onConfirmClearance = { onConfirmClearance(today) },
                    onOpenSpecialistLimits = onOpenSpecialistLimits,
                    onEditHealthAnswers = { viewedStep = OnboardingStep.HEALTH },
                )
            } else {
                when (effectiveStep) {
                    OnboardingStep.DISCLAIMER -> {
                        Text(
                            text = stringResource(R.string.onb_disclaimer_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.onb_disclaimer_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.bgElev)
                                .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.onb_disclaimer_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.notice_unreviewed_rules),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.warnInk,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.warnBg)
                                    .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                            )
                        }

                        Surface(
                            onClick = { disclaimerChecked = !disclaimerChecked },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = BadansaziThemeTokens.touchMin)
                                .testTag("onb_disclaimer_checkbox"),
                            shape = RoundedCornerShape(10.dp),
                            color = if (disclaimerChecked) colors.accentSoft else colors.bgElev,
                            border = BorderStroke(
                                1.5.dp,
                                if (disclaimerChecked) colors.accent else colors.borderStrong,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (disclaimerChecked) colors.accent else colors.bgSubtle)
                                        .border(1.5.dp, if (disclaimerChecked) colors.accent else colors.borderStrong, RoundedCornerShape(6.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (disclaimerChecked) {
                                        Text("✓", color = colors.accentInk, fontWeight = FontWeight.Black)
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.onb_disclaimer_checkbox),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        BadansaziSecondaryButton(
                            text = stringResource(R.string.onb_restore_backup),
                            onClick = onRestoreBackup,
                            modifier = Modifier.testTag("onb_restore_backup"),
                        )
                    }

                    OnboardingStep.PROFILE -> {
                        Text(
                            text = stringResource(R.string.onb_profile_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.onb_profile_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )

                        // Goal selector
                        Text(stringResource(R.string.onb_goal_label), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                        GoalType.entries.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { option ->
                                    SelectPill(
                                        label = stringResource(option.labelRes()),
                                        selected = goal == option,
                                        tag = "onb_goal_${option.name}",
                                        onClick = { goal = option },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        if (goal == GoalType.MUSCLE_FOCUS) {
                            Text(stringResource(R.string.onb_focus_muscle_label), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                            Muscle.entries.chunked(3).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    row.forEach { m ->
                                        SelectPill(
                                            label = stringResource(m.labelRes()),
                                            selected = focusMuscle == m,
                                            tag = "onb_muscle_${m.name}",
                                            onClick = { focusMuscle = m },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }

                        // Age stepper
                        Text(stringResource(R.string.onb_age_label), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StepSquare("+", "onb_age_plus") { ageYears = (ageYears + 1).coerceAtMost(85) }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.bgElev)
                                    .border(1.dp, colors.border, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = formatPersianInt(ageYears),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = colors.ink,
                                )
                            }
                            StepSquare("−", "onb_age_minus") { ageYears = (ageYears - 1).coerceAtLeast(15) }
                        }

                        // Experience selector
                        Text(stringResource(R.string.onb_experience_label), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Experience.entries.forEach { exp ->
                                SelectPill(
                                    label = stringResource(exp.labelRes()),
                                    selected = experience == exp,
                                    tag = "onb_exp_${exp.name}",
                                    onClick = { experience = exp },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // Typical duration selector
                        Text(stringResource(R.string.onb_duration_label), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                        Text(stringResource(R.string.onb_duration_short_hint), style = MaterialTheme.typography.labelSmall, color = colors.inkMuted)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DURATION_PRESETS.forEach { mins ->
                                SelectPill(
                                    label = stringResource(R.string.onb_duration_min, formatPersianInt(mins)),
                                    selected = durationMinutes == mins,
                                    tag = "onb_duration_$mins",
                                    onClick = { durationMinutes = mins },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // Optional body weight (NO height field — ONB-05)
                        Text(stringResource(R.string.onb_weight_optional_label), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                        OutlinedTextField(
                            visualTransformation = PersianNumberTransformation,
                            value = weightText,
                            onValueChange = { weightText = it },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.onb_weight_optional_placeholder),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkFaint,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onb_weight_optional_input"),
                            shape = RoundedCornerShape(8.dp),
                        )
                        Text(
                            text = stringResource(R.string.onb_weight_optional_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                        )
                    }

                    OnboardingStep.HEALTH -> {
                        Text(
                            text = stringResource(R.string.onb_health_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.onb_health_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                        HealthQuestionnaireForm(
                            answers = healthAnswers,
                            onAnswersChange = { updated ->
                                healthAnswers = updated
                                if (highlightedHealthKey != null && updated.firstUnansweredKey() != highlightedHealthKey) {
                                    highlightedHealthKey = null
                                }
                            },
                            showUnreviewedNotice = !screening.rulesReviewed,
                            requesters = healthRequesters,
                            highlightedKey = highlightedHealthKey,
                        )
                    }

                    OnboardingStep.EQUIPMENT -> {
                        Text(
                            text = stringResource(R.string.onb_equipment_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.onb_equipment_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                        EquipmentEditorContent(
                            items = gymItems,
                            dumbbellMode = dumbbellMode,
                            onDumbbellModeChange = { dumbbellMode = it },
                            onItemChange = { updated ->
                                gymItems = gymItems.map { if (it.id == updated.id) updated else it }
                            },
                        )
                    }

                    OnboardingStep.TRAINING_STYLE -> {
                        Text(
                            text = stringResource(R.string.onb_style_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.onb_style_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                        StyleToggleCard(
                            title = stringResource(R.string.onb_style_bw_title),
                            description = stringResource(R.string.onb_style_bw_desc),
                            checked = allowBodyweight,
                            tag = "onb_style_bodyweight",
                            onCheckedChange = { allowBodyweight = it },
                        )
                        StyleToggleCard(
                            title = stringResource(R.string.onb_style_cluster_title),
                            description = stringResource(R.string.onb_style_cluster_desc),
                            checked = allowClusters,
                            tag = "onb_style_clusters",
                            onCheckedChange = { allowClusters = it },
                        )
                    }

                    OnboardingStep.SCHEDULE, OnboardingStep.COMPLETE -> {
                        Text(
                            text = stringResource(R.string.onb_schedule_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.onb_schedule_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )

                        Text(
                            text = stringResource(R.string.onb_schedule_days_label, formatPersianInt(selectedDays.size)),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                        PERSIAN_WEEK_DAYS.chunked(4).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                row.forEach { day ->
                                    val isSelected = day in selectedDays
                                    SelectPill(
                                        label = stringResource(day.persianLabelRes()),
                                        selected = isSelected,
                                        tag = "onb_day_${day.name}",
                                        onClick = {
                                            selectedDays = if (isSelected && selectedDays.size > 1) {
                                                selectedDays - day
                                            } else {
                                                selectedDays + day
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }

                        Text(
                            text = stringResource(R.string.onb_schedule_time_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TIME_PRESETS.forEach { preset ->
                                SelectPill(
                                    label = formatTimeHhMm(preset),
                                    selected = usualTime == preset,
                                    tag = "onb_time_${preset.hour}",
                                    onClick = { usualTime = preset },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.bgElev)
                                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.onb_schedule_reschedule),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = canReschedule,
                                onCheckedChange = { canReschedule = it },
                                modifier = Modifier.testTag("onb_reschedule_switch"),
                            )
                        }
                    }
                }
            }
        }

        // Bottom primary action bar (hidden when stopped at closed gate)
        if (!healthSavedAndBlocked) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgDock)
                    .border(1.dp, colors.border)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(14.dp),
            ) {
                when (effectiveStep) {
                    OnboardingStep.DISCLAIMER -> {
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.onb_disclaimer_accept),
                            enabled = disclaimerChecked,
                            onClick = {
                                onSaveStep(OnboardingAnswer.Disclaimer(nowProvider()))
                                viewedStep = OnboardingStep.PROFILE
                            },
                            modifier = Modifier.testTag("onb_continue_button"),
                        )
                    }
                    OnboardingStep.PROFILE -> {
                        val parsedBodyWeight = weightText.trim().takeIf { it.isNotEmpty() }?.let {
                            parseWeightInputToGrams(it, allowNegative = false)
                        }
                        val weightValid = weightText.isBlank() || parsedBodyWeight != null
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.onb_next),
                            enabled = weightValid,
                            onClick = {
                                onSaveStep(
                                    OnboardingAnswer.Profile(
                                        goal = goal,
                                        ageYears = ageYears,
                                        experience = experience,
                                        durationMinutes = durationMinutes,
                                        bodyWeightGrams = parsedBodyWeight,
                                        focus = if (goal == GoalType.MUSCLE_FOCUS) focusMuscle else null,
                                    ),
                                )
                                viewedStep = OnboardingStep.HEALTH
                            },
                            modifier = Modifier.testTag("onb_continue_button"),
                        )
                    }
                    OnboardingStep.HEALTH -> {
                        val remaining = healthAnswers.remainingUnansweredCount()
                        if (healthAnswers.complete) {
                            BadansaziPrimaryButton(
                                text = stringResource(R.string.onb_health_save_continue),
                                onClick = {
                                    onSaveStep(OnboardingAnswer.Health(healthAnswers))
                                    viewedStep = OnboardingStep.EQUIPMENT
                                },
                                modifier = Modifier.testTag("onb_continue_button"),
                            )
                        } else {
                            BadansaziSecondaryButton(
                                text = stringResource(
                                    R.string.onb_health_remaining_button,
                                    formatPersianInt(remaining),
                                ),
                                onClick = {
                                    val firstOpen = healthAnswers.firstUnansweredKey()
                                    highlightedHealthKey = firstOpen
                                    if (firstOpen != null) {
                                        scope.launch { healthRequesters[firstOpen]?.bringIntoView() }
                                    }
                                },
                                modifier = Modifier.testTag("onb_continue_button"),
                            )
                        }
                    }
                    OnboardingStep.EQUIPMENT -> {
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.onb_next),
                            onClick = {
                                onSaveStep(OnboardingAnswer.Gym(gymItems, dumbbellMode))
                                viewedStep = OnboardingStep.TRAINING_STYLE
                            },
                            modifier = Modifier.testTag("onb_continue_button"),
                        )
                    }
                    OnboardingStep.TRAINING_STYLE -> {
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.onb_next),
                            onClick = {
                                onSaveStep(OnboardingAnswer.TrainingStyle(allowBodyweight, allowClusters))
                                viewedStep = OnboardingStep.SCHEDULE
                            },
                            modifier = Modifier.testTag("onb_continue_button"),
                        )
                    }
                    OnboardingStep.SCHEDULE, OnboardingStep.COMPLETE -> {
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.onb_finish),
                            enabled = selectedDays.isNotEmpty(),
                            onClick = {
                                onSaveStep(OnboardingAnswer.Schedule(selectedDays, usualTime, canReschedule))
                            },
                            modifier = Modifier.testTag("onb_continue_button"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectPill(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 50.dp)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.accent else colors.bgElev,
        border = BorderStroke(1.5.dp, if (selected) colors.accent else colors.border),
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                color = if (selected) colors.accentInk else colors.ink,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StepSquare(symbol: String, tag: String, onClick: () -> Unit) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(56.dp)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = colors.bgElev,
        border = BorderStroke(1.5.dp, colors.borderStrong),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(symbol, style = MaterialTheme.typography.headlineSmall, color = colors.ink)
        }
    }
}

@Composable
private fun StyleToggleCard(
    title: String,
    description: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) colors.accentSoft else colors.bgElev)
            .border(1.5.dp, if (checked) colors.accent else colors.border, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(tag),
            )
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )
        Text(
            text = stringResource(if (checked) R.string.onb_style_on else R.string.onb_style_off),
            style = MaterialTheme.typography.labelSmall,
            color = if (checked) colors.accent else colors.inkFaint,
            fontWeight = FontWeight.Bold,
        )
    }
}
