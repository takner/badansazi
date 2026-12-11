package tech.levian.body.ui.goals

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.components.LoadMeaningText
import tech.levian.body.ui.format.*
import tech.levian.body.ui.session.BadansaziBottomSheetOverlay
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Dedicated Goal Report page (GOL-03, GOL-04, GOL-05, PRD 9.8).
 * Shows weight, circumference (waist/arm), and strength separately, plus one overall percent
 * that opens the formula breakdown sheet. Every number carries its date and sample count.
 */
@Composable
fun GoalReportScreen(
    goal: Goal?,
    report: GoalReport?,
    dumbbellMode: DumbbellEntryMode,
    zoneId: ZoneId,
    exerciseLookup: (String) -> Exercise?,
    equipmentLookup: (String) -> Equipment?,
    onSetNumbersVisible: suspend (Boolean) -> SaveResult,
    onOpenGoalSetup: () -> Unit,
    onOpenMeasurements: (MeasureKind) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()
    var showFormulaSheet by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("goal_report_screen"),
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onBack,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("goal_report_back"),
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
                    text = stringResource(R.string.goal_report_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = onOpenGoalSetup,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("goal_report_edit_button"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.accent),
                ) {
                    Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(
                                if (goal == null) R.string.home_goal_setup_btn else R.string.goal_report_edit_btn,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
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
                errorRes?.let { res ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.painBg)
                            .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("goal_report_error"),
                    ) {
                        Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                    }
                }

                when {
                    goal == null || report == null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.bgElev)
                                .border(1.5.dp, colors.border, RoundedCornerShape(14.dp))
                                .padding(16.dp)
                                .testTag("goal_report_no_goal_card"),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.goal_report_no_goal_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.goal_report_no_goal_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted,
                            )
                            BadansaziPrimaryButton(
                                text = stringResource(R.string.home_goal_setup_btn),
                                onClick = onOpenGoalSetup,
                                modifier = Modifier.testTag("goal_report_setup_cta"),
                            )
                            BadansaziSecondaryButton(
                                text = stringResource(R.string.goal_report_measures_btn),
                                onClick = { onOpenMeasurements(MeasureKind.WEIGHT) },
                                modifier = Modifier.testTag("goal_report_measures_cta"),
                            )
                        }
                    }

                    report.numbersHidden -> {
                        NumbersHiddenCard(
                            onShowNumbers = {
                                scope.launch {
                                    val res = onSetNumbersVisible(true)
                                    errorRes = res.messageRes()
                                }
                            },
                        )
                    }

                    else -> {
                        // Overall percent card (tappable for formula explanation)
                        OverallPercentCard(
                            goal = goal,
                            report = report,
                            onOpenFormula = { showFormulaSheet = true },
                        )

                        // Quick actions row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                onClick = { onOpenMeasurements(MeasureKind.WEIGHT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .heightIn(min = 48.dp)
                                    .testTag("goal_report_add_weight_btn"),
                                shape = RoundedCornerShape(10.dp),
                                color = colors.bgElev,
                                border = BorderStroke(1.dp, colors.borderStrong),
                            ) {
                                Box(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.home_quick_weight_btn),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.ink,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Surface(
                                onClick = { onOpenMeasurements(MeasureKind.WAIST) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .heightIn(min = 48.dp)
                                    .testTag("goal_report_add_circumference_btn"),
                                shape = RoundedCornerShape(10.dp),
                                color = colors.bgElev,
                                border = BorderStroke(1.dp, colors.borderStrong),
                            ) {
                                Box(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.goal_report_measures_btn),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.ink,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        // Section 1: Weight
                        val weightInd = report.indicators.firstOrNull { it.kind == IndicatorKind.WEIGHT }
                        if (weightInd != null) {
                            IndicatorDetailCard(
                                title = stringResource(R.string.goal_report_section_weight),
                                indicator = weightInd,
                                maintainToleranceGrams = goal.maintainToleranceGrams,
                                zoneId = zoneId,
                                onUpdateGoal = onOpenGoalSetup,
                                cardTag = "goal_indicator_weight",
                            )
                        }

                        // Section 2: Circumference (Waist & Arm separately)
                        val circumferences = report.indicators.filter {
                            it.kind == IndicatorKind.WAIST || it.kind == IndicatorKind.ARM
                        }
                        if (circumferences.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.goal_report_section_circumference),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink,
                                )
                                circumferences.forEach { ind ->
                                    IndicatorDetailCard(
                                        title = stringResource(ind.kind.labelRes()),
                                        indicator = ind,
                                        maintainToleranceGrams = null,
                                        zoneId = zoneId,
                                        onUpdateGoal = onOpenGoalSetup,
                                        cardTag = "goal_indicator_${ind.kind.name.lowercase()}",
                                    )
                                }
                            }
                        }

                        // Section 3: Strength & individual key lifts
                        val strengthInd = report.indicators.firstOrNull { it.kind == IndicatorKind.STRENGTH }
                        if (strengthInd != null || report.lifts.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("goal_indicator_strength_section"),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.goal_report_section_strength),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.ink,
                                    )
                                    strengthInd?.progress?.let { p ->
                                        Text(
                                            text = "${formatPersianInt((p * 100.0).roundToInt())}٪",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = colors.accent,
                                            fontWeight = FontWeight.Black,
                                        )
                                    }
                                }
                                report.lifts.forEach { liftInd ->
                                    LiftIndicatorCard(
                                        indicator = liftInd,
                                        dumbbellMode = dumbbellMode,
                                        zoneId = zoneId,
                                        exerciseLookup = exerciseLookup,
                                        equipmentLookup = equipmentLookup,
                                        onUpdateGoal = onOpenGoalSetup,
                                    )
                                }
                            }
                        }

                        // Quiet option to hide numbers anytime
                        BadansaziSecondaryButton(
                            text = stringResource(R.string.goal_report_hide_numbers_btn),
                            onClick = {
                                scope.launch {
                                    val res = onSetNumbersVisible(false)
                                    errorRes = res.messageRes()
                                }
                            },
                            modifier = Modifier.testTag("goal_report_hide_numbers_button"),
                        )
                    }
                }
            }
        }

        if (showFormulaSheet && report != null && !report.numbersHidden) {
            GoalFormulaSheet(
                report = report,
                onDismiss = { showFormulaSheet = false },
            )
        }
    }
}

/**
 * Compact, complete Goal Report card embedded inside [tech.levian.body.ui.session.SessionSummaryScreen] (GOL-03).
 * Shows weight, circumference, and strength separately plus tappable overall percent.
 */
@Composable
fun GoalReportSummaryCard(
    goal: Goal?,
    report: GoalReport?,
    zoneId: ZoneId,
    onSetNumbersVisible: suspend (Boolean) -> SaveResult,
    onOpenGoalReport: () -> Unit,
    onOpenGoalSetup: () -> Unit,
    onOpenFormula: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()
    var errorRes by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("summary_goal_report_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.goal_report_section_summary_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )

        errorRes?.let { res ->
            Text(
                text = stringResource(res),
                style = MaterialTheme.typography.bodySmall,
                color = colors.painInk,
            )
        }

        when {
            goal == null || report == null -> {
                Text(
                    text = stringResource(R.string.home_goal_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
                BadansaziSecondaryButton(
                    text = stringResource(R.string.home_goal_setup_btn),
                    onClick = onOpenGoalSetup,
                    modifier = Modifier.testTag("summary_setup_goal_button"),
                )
            }

            report.numbersHidden -> {
                NumbersHiddenCard(
                    onShowNumbers = {
                        scope.launch {
                            errorRes = onSetNumbersVisible(true).messageRes()
                        }
                    },
                    compact = true,
                )
            }

            else -> {
                // Tappable overall percent row
                Surface(
                    onClick = onOpenFormula,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("summary_goal_overall_button"),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.accent),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.goal_report_overall_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.goal_report_overall_tap_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                            )
                        }
                        Text(
                            text = report.overallPercent?.let { "${formatPersianInt(it)}٪" } ?: "—",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }

                // Separate compact rows for Weight, Waist/Arm, and Strength
                report.indicators.forEach { ind ->
                    SummaryIndicatorRow(
                        indicator = ind,
                        maintainToleranceGrams = goal.maintainToleranceGrams,
                        zoneId = zoneId,
                    )
                }

                BadansaziSecondaryButton(
                    text = stringResource(R.string.goal_report_open_full_page),
                    onClick = onOpenGoalReport,
                    modifier = Modifier.testTag("summary_open_goal_report_button"),
                )
            }
        }
    }
}

@Composable
private fun SummaryIndicatorRow(
    indicator: Indicator,
    maintainToleranceGrams: Int?,
    zoneId: ZoneId,
) {
    val colors = BadansaziThemeTokens.colors
    val distanceText = formatGoalDistanceText(indicator)
    val metaText = formatIndicatorMeta(indicator, zoneId)
    val percentText = indicator.progress?.let { "${formatPersianInt((it * 100.0).roundToInt())}٪" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSubtle)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .testTag("summary_indicator_${indicator.kind.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(indicator.kind.labelRes()),
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
            )
            if (percentText != null) {
                Text(
                    text = percentText,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.accent,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        IndicatorStateBadge(state = indicator.state)
        if (distanceText != null) {
            Text(
                text = distanceText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.ink,
            )
        } else if (indicator.kind == IndicatorKind.WEIGHT && indicator.state == IndicatorState.NOT_ENOUGH_DATA) {
            Text(
                text = stringResource(R.string.goal_report_weight_need_3, formatPersianInt(indicator.samples)),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }
        Text(
            text = metaText,
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
        )
    }
}

@Composable
private fun OverallPercentCard(
    goal: Goal,
    report: GoalReport,
    onOpenFormula: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.accentSoft)
            .border(1.5.dp, colors.accent, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenFormula)
            .padding(16.dp)
            .testTag("goal_overall_percent_card"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.goal_report_overall_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Text(
                    text = stringResource(goal.direction.labelRes()),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accent,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = report.overallPercent?.let { "${formatPersianInt(it)}٪" } ?: "—",
                style = MaterialTheme.typography.displaySmall,
                color = colors.accent,
                fontWeight = FontWeight.Black,
                modifier = Modifier.testTag("goal_overall_percent_value"),
            )
        }
        Text(
            text = if (report.overallPercent != null) {
                stringResource(R.string.goal_report_overall_tap_hint)
            } else {
                stringResource(R.string.goal_report_overall_empty)
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )
    }
}

@Composable
private fun IndicatorDetailCard(
    title: String,
    indicator: Indicator,
    maintainToleranceGrams: Int?,
    zoneId: ZoneId,
    onUpdateGoal: () -> Unit,
    cardTag: String,
) {
    val colors = BadansaziThemeTokens.colors
    val isCm = indicator.kind == IndicatorKind.WAIST || indicator.kind == IndicatorKind.ARM
    val distanceText = formatGoalDistanceText(indicator)
    val metaText = formatIndicatorMeta(indicator, zoneId)
    val currentText = indicator.current?.let { value ->
        if (isCm) stringResource(R.string.goal_report_current_cm, formatCmFromMm(value))
        else stringResource(R.string.goal_report_current_kg, formatBodyWeightKg(value))
    }
    val spanText = indicator.span?.let { span ->
        when {
            isCm -> stringResource(
                R.string.goal_report_span_cm,
                formatCmFromMm(span.start),
                formatCmFromMm(span.target),
            )
            span.start == span.target && maintainToleranceGrams != null -> stringResource(
                R.string.goal_report_span_maintain,
                formatBodyWeightKg(span.target),
                formatBodyWeightKg(maintainToleranceGrams),
            )
            else -> stringResource(
                R.string.goal_report_span_kg,
                formatBodyWeightKg(span.start),
                formatBodyWeightKg(span.target),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(14.dp)
            .testTag(cardTag),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            indicator.progress?.let { p ->
                Text(
                    text = "${formatPersianInt((p * 100.0).roundToInt())}٪",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.accent,
                    fontWeight = FontWeight.Black,
                )
            }
        }

        IndicatorStateBadge(state = indicator.state)

        if (currentText != null) {
            Text(
                text = currentText,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.ink,
                fontWeight = FontWeight.Black,
            )
        }

        if (spanText != null) {
            Text(
                text = spanText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }

        if (distanceText != null) {
            Text(
                text = distanceText,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                fontWeight = FontWeight.SemiBold,
            )
        } else if (indicator.state == IndicatorState.NOT_ENOUGH_DATA) {
            Text(
                text = if (indicator.kind == IndicatorKind.WEIGHT) {
                    stringResource(R.string.goal_report_weight_need_3, formatPersianInt(indicator.samples))
                } else {
                    stringResource(R.string.goal_report_circumference_need_data)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }

        Text(
            text = metaText,
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
        )

        if (indicator.state == IndicatorState.PASSED_TARGET) {
            BadansaziSecondaryButton(
                text = stringResource(R.string.goal_report_update_goal_btn),
                onClick = onUpdateGoal,
                modifier = Modifier.testTag("${cardTag}_update_goal"),
            )
        }
    }
}

@Composable
private fun LiftIndicatorCard(
    indicator: Indicator,
    dumbbellMode: DumbbellEntryMode,
    zoneId: ZoneId,
    exerciseLookup: (String) -> Exercise?,
    equipmentLookup: (String) -> Equipment?,
    onUpdateGoal: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val liftSeries = indicator.lift
    val exercise = liftSeries?.exerciseId?.let(exerciseLookup)
    val equipment = liftSeries?.equipmentId?.let(equipmentLookup)
    val title = exercise?.nameFa ?: liftSeries?.exerciseId ?: stringResource(R.string.indicator_kind_strength)
    val loadType = liftSeries?.loadType ?: exercise?.loadType
    val distanceText = formatGoalDistanceText(indicator)
    val metaText = formatIndicatorMeta(indicator, zoneId)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("goal_lift_${liftSeries?.exerciseId ?: "unknown"}"),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            indicator.progress?.let { p ->
                Text(
                    text = "${formatPersianInt((p * 100.0).roundToInt())}٪",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.accent,
                    fontWeight = FontWeight.Black,
                )
            }
        }

        if (loadType != null) {
            LoadMeaningText(
                loadType = loadType,
                loadGrams = indicator.current,
                implementCount = exercise?.implementCount ?: 2,
                dumbbellMode = dumbbellMode,
                barWeightGrams = equipment?.barWeightGrams,
                emphasized = false,
            )
        }

        IndicatorStateBadge(state = indicator.state)

        indicator.current?.let { grams ->
            val shown = if (loadType == LoadType.BODYWEIGHT) {
                formatWeightKg(grams, showPlusSign = true)
            } else {
                formatWeightKg(grams)
            }
            Text(
                text = stringResource(R.string.goal_report_current_kg, shown),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                fontWeight = FontWeight.ExtraBold,
            )
        }

        indicator.span?.let { span ->
            val s = formatWeightKg(span.start, showPlusSign = loadType == LoadType.BODYWEIGHT && span.start > 0)
            val t = formatWeightKg(span.target, showPlusSign = loadType == LoadType.BODYWEIGHT && span.target > 0)
            Text(
                text = stringResource(R.string.goal_report_span_kg, s, t),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }

        if (distanceText != null) {
            Text(
                text = distanceText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.ink,
            )
        } else if (indicator.state == IndicatorState.NOT_ENOUGH_DATA) {
            Text(
                text = stringResource(R.string.goal_report_lift_need_data),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }

        Text(
            text = metaText,
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
        )

        if (indicator.state == IndicatorState.PASSED_TARGET) {
            BadansaziSecondaryButton(
                text = stringResource(R.string.goal_report_update_goal_btn),
                onClick = onUpdateGoal,
            )
        }
    }
}

@Composable
private fun IndicatorStateBadge(state: IndicatorState) {
    val colors = BadansaziThemeTokens.colors
    val (bg, border, fg) = when (state) {
        IndicatorState.OK, IndicatorState.IN_RANGE, IndicatorState.PASSED_TARGET ->
            Triple(colors.easyBg, colors.easyBorder, colors.easyInk)
        IndicatorState.STALE, IndicatorState.OUT_OF_RANGE, IndicatorState.OPPOSITE_DIRECTION ->
            Triple(colors.warnBg, colors.warnBorder, colors.warnInk)
        IndicatorState.NOT_ENOUGH_DATA ->
            Triple(colors.bgSubtle, colors.border, colors.inkMuted)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("indicator_state_${state.name.lowercase()}"),
    ) {
        Text(
            text = stringResource(state.labelRes()),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun formatIndicatorMeta(indicator: Indicator, zoneId: ZoneId): String {
    val date = indicator.measuredAt
    if (date == null || indicator.samples <= 0) {
        return stringResource(R.string.goal_report_meta_no_samples)
    }
    val dateStr = formatJalaliDate(date, zoneId)
    return if (indicator.kind == IndicatorKind.STRENGTH) {
        stringResource(R.string.goal_report_meta_sessions_date, formatPersianInt(indicator.samples), dateStr)
    } else {
        stringResource(R.string.goal_report_meta_samples_date, formatPersianInt(indicator.samples), dateStr)
    }
}

@Composable
private fun NumbersHiddenCard(
    onShowNumbers: () -> Unit,
    compact: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgSubtle)
            .border(1.5.dp, colors.borderStrong, RoundedCornerShape(12.dp))
            .padding(if (compact) 12.dp else 16.dp)
            .testTag("goal_numbers_hidden_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.goal_report_hidden_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
        Text(
            text = stringResource(R.string.goal_report_hidden_body),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )
        BadansaziSecondaryButton(
            text = stringResource(R.string.goal_report_show_numbers_btn),
            onClick = onShowNumbers,
            modifier = Modifier.testTag("goal_show_numbers_button"),
        )
    }
}

/**
 * Formula and input breakdown sheet opened when tapping the overall percent (GOL-03, PRD 9.8).
 */
@Composable
fun GoalFormulaSheet(
    report: GoalReport,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.goal_report_formula_title),
        onDismiss = onDismiss,
        sheetTag = "goal_formula_sheet",
        footer = {
            BadansaziPrimaryButton(
                text = stringResource(R.string.keypad_close),
                onClick = onDismiss,
                modifier = Modifier.testTag("goal_formula_close_button"),
            )
        },
    ) {
        Text(
            text = stringResource(R.string.goal_report_formula_intro),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgSubtle)
                .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                .padding(10.dp),
        ) {
            Text(
                text = stringResource(R.string.goal_report_formula_equation),
                style = MaterialTheme.typography.labelMedium,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Start,
            )
        }

        report.indicators.forEach { ind ->
            val weightPct = ((report.weights[ind.kind] ?: 0.0) * 100.0).roundToInt()
            val name = stringResource(ind.kind.labelRes())
            val line = if (ind.progress != null && weightPct > 0) {
                stringResource(
                    R.string.goal_report_formula_row,
                    name,
                    formatPersianInt((ind.progress!! * 100.0).roundToInt()),
                    formatPersianInt(weightPct),
                )
            } else {
                stringResource(R.string.goal_report_formula_row_excluded, name)
            }
            Text(
                text = listOfNotNull("• $line", ind.current?.let { current ->
                    if (ind.kind == IndicatorKind.WEIGHT) stringResource(R.string.goal_report_current_kg, formatBodyWeightKg(current))
                    else null
                }, formatGoalDistanceText(ind)).joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                color = if (ind.progress != null && weightPct > 0) colors.ink else colors.inkMuted,
            )
        }

        Text(
            text = report.overallPercent?.let {
                stringResource(R.string.goal_report_formula_result, formatPersianInt(it))
            } ?: stringResource(R.string.goal_report_formula_none),
            style = MaterialTheme.typography.titleMedium,
            color = colors.accent,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}
