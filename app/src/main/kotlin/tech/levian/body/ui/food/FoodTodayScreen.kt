package tech.levian.body.ui.food

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import java.time.LocalTime
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.session.BadansaziBottomSheetOverlay
import tech.levian.body.ui.theme.BadansaziThemeTokens

private data class TimelineNode(
    val time: LocalTime,
    val title: String,
    val subtitle: String,
    val isTraining: Boolean = false,
    val isMeal: Boolean = false,
)

private data class LogSheetDraft(
    val mealIndex: Int,
    val dishId: String?,
    val dishNameFa: String?,
)

/**
 * Today's Food screen (NUT-02..NUT-08, PRD 9.10):
 * - Visible unreviewed notice when !day.reviewed.
 * - Simple visual timeline of eating window, meals, and training.
 * - Calm gap + un-preselected choices for fasted & after-window training (never suggests breaking fast).
 * - Referral state: zero numbers, zero timing, plain dish ideas, and open meal log.
 * - One-tap swap alternatives, «تخمینی» protein estimates with 1-tap source sheet, and neutral meal logging.
 */
@Composable
fun FoodTodayScreen(
    todayDate: LocalDate,
    profile: FoodProfile?,
    day: FoodDay?,
    todayLogs: List<MealLog>,
    onChooseDayOption: suspend (DayChoice, LocalDate) -> SaveResult,
    onReplaceMeal: suspend (Int, String, LocalDate) -> SaveResult,
    onAddLog: suspend (LocalDate, Int, String?, String?) -> SaveResult,
    onDeleteLog: suspend (Long) -> SaveResult,
    onOpenSetup: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceSheetDish by remember { mutableStateOf<Dish?>(null) }
    var logSheetDraft by remember { mutableStateOf<LogSheetDraft?>(null) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    val effectiveDate = day?.date ?: todayDate

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("food_today_screen"),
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
                        .testTag("food_today_back"),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.food_today_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Text(
                        text = formatJalaliDate(effectiveDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                    )
                }
                Surface(
                    onClick = onOpenSetup,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("food_today_edit_setup"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.accent),
                ) {
                    Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.food_today_edit_btn),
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
                // Always visible unreviewed notice until dietitian review (PRD / prompt)
                if (day == null || !day.reviewed || FoodReason.UNREVIEWED in day.notices) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.warnBg)
                            .border(1.dp, colors.warnBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("food_unreviewed_banner"),
                    ) {
                        Text(
                            text = stringResource(R.string.food_reason_unreviewed),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warnInk,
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
                            .testTag("food_today_error"),
                    ) {
                        Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                    }
                }

                feedbackBanner?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.easyBg)
                            .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("food_today_feedback"),
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = colors.easyInk, fontWeight = FontWeight.Bold)
                    }
                }

                if (profile == null || day == null) {
                    // No food profile yet
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.bgElev)
                            .border(1.5.dp, colors.border, RoundedCornerShape(14.dp))
                            .padding(16.dp)
                            .testTag("food_no_profile_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.home_food_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.home_food_setup_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.home_food_setup_btn),
                            onClick = onOpenSetup,
                            modifier = Modifier.testTag("food_setup_cta_button"),
                        )
                    }
                } else {
                    if (day.referral) {
                        // Referral state (NUT-06): zero numbers, zero fasting timing, referral text + plain dish ideas
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.warnBg)
                                .border(1.5.dp, colors.warnBorder, RoundedCornerShape(12.dp))
                                .padding(14.dp)
                                .testTag("food_referral_card"),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.food_referral_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.warnInk,
                            )
                            Text(
                                text = stringResource(R.string.food_referral_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.warnInk,
                            )
                        }
                    } else {
                        // Normal mode: visual timeline of window, meals, and training
                        DayTimelineCard(day = day)

                        // Short fasting window notice (calm, non-blocking)
                        if (FoodReason.SHORT_FASTING_WINDOW in day.notices) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.bgSubtle)
                                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                                    .testTag("food_short_window_notice"),
                            ) {
                                Text(
                                    text = stringResource(R.string.food_reason_short_fasting),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted,
                                )
                            }
                        }

                        // Fasted or After-Window card: gap + calm un-preselected choices
                        if (day.shape == DayShape.FASTED || day.shape == DayShape.AFTER_WINDOW) {
                            FastedOrLateCard(
                                day = day,
                                isWorking = isWorking,
                                onChoose = { choice ->
                                    scope.launch {
                                        isWorking = true
                                        errorRes = null
                                        try {
                                            when (val res = onChooseDayOption(choice, day.date)) {
                                                SaveResult.SAVED -> {
                                                    feedbackBanner = context.getString(R.string.food_choice_applied_banner)
                                                }
                                                else -> errorRes = res.messageRes()
                                            }
                                        } finally {
                                            isWorking = false
                                        }
                                    }
                                },
                            )
                        }
                    }

                    // Meals list (or plain dish ideas during referral)
                    day.meals.forEachIndexed { idx, meal ->
                        MealPlanCard(
                            mealIndex = idx,
                            meal = meal,
                            referral = day.referral,
                            isWorking = isWorking,
                            onShowSource = { dish -> sourceSheetDish = dish },
                            onSwapDish = { dishId ->
                                scope.launch {
                                    isWorking = true
                                    errorRes = null
                                    try {
                                        errorRes = onReplaceMeal(idx, dishId, day.date).messageRes()
                                    } finally {
                                        isWorking = false
                                    }
                                }
                            },
                            onQuickLogMeal = { dish ->
                                logSheetDraft = LogSheetDraft(
                                    mealIndex = idx,
                                    dishId = dish?.id,
                                    dishNameFa = dish?.nameFa,
                                )
                            },
                            onEditFilters = onOpenSetup,
                        )
                    }
                }

                // Today's meal log (always available, even in referral state or before setup! NUT-07)
                MealLogSection(
                    logs = todayLogs,
                    onOpenCustomLog = {
                        logSheetDraft = LogSheetDraft(
                            mealIndex = 0,
                            dishId = null,
                            dishNameFa = null,
                        )
                    },
                    onDeleteLog = { id ->
                        scope.launch {
                            errorRes = onDeleteLog(id).messageRes()
                        }
                    },
                )
            }
        }

        // Source detail sheet (NUT-03: 1 tap away from any «تخمینی» number)
        sourceSheetDish?.let { dish ->
            BadansaziBottomSheetOverlay(
                title = stringResource(R.string.food_source_sheet_title),
                onDismiss = { sourceSheetDish = null },
                sheetTag = "food_source_sheet",
                footer = {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.keypad_close),
                        onClick = { sourceSheetDish = null },
                        modifier = Modifier.testTag("food_source_close_button"),
                    )
                },
            ) {
                Text(
                    text = stringResource(R.string.food_source_sheet_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
                dish.protein?.let { est ->
                    Text(
                        text = stringResource(R.string.food_source_dish_label, est.source),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                    )
                }
                dish.portions.forEach { portion ->
                    portion.food.proteinPer100g?.let { est ->
                        Text(
                            text = "• " + stringResource(
                                R.string.food_source_item_label,
                                portion.food.nameFa,
                                formatDoublePersian(est.grams),
                                est.source,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.ink,
                        )
                    }
                }
            }
        }

        // 2-tap Meal Log sheet (neutral, no score, no judgement)
        logSheetDraft?.let { draft ->
            MealLogSheet(
                draft = draft,
                maxMeals = (day?.meals?.size ?: 2).coerceIn(2, 3),
                isWorking = isWorking,
                onSave = { mealIdx, dishId, note ->
                    scope.launch {
                        isWorking = true
                        errorRes = null
                        try {
                            when (val res = onAddLog(effectiveDate, mealIdx, dishId, note)) {
                                SaveResult.SAVED -> {
                                    logSheetDraft = null
                                    feedbackBanner = context.getString(R.string.food_log_saved_banner)
                                }
                                else -> {
                                    logSheetDraft = null
                                    errorRes = res.messageRes()
                                }
                            }
                        } finally {
                            isWorking = false
                        }
                    }
                },
                onDismiss = { logSheetDraft = null },
            )
        }
    }
}

@Composable
private fun DayTimelineCard(day: FoodDay) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val events = remember(day) {
        buildList {
            day.windowStart?.let {
                add(
                    TimelineNode(
                        time = it,
                        title = context.getString(R.string.food_today_timeline_window_start),
                        subtitle = "",
                    ),
                )
            }
            day.meals.forEachIndexed { index, meal ->
                meal.at?.let { at ->
                    add(
                        TimelineNode(
                            time = at,
                            title = formatMealIndexLabel(index, context),
                            subtitle = context.getString(meal.moment.labelRes()),
                            isMeal = true,
                        ),
                    )
                }
            }
            day.trainingTime?.let {
                add(
                    TimelineNode(
                        time = it,
                        title = context.getString(R.string.food_today_timeline_training),
                        subtitle = day.shape?.let { s -> context.getString(s.labelRes()) } ?: "",
                        isTraining = true,
                    ),
                )
            }
            day.windowEnd?.let {
                add(
                    TimelineNode(
                        time = it,
                        title = context.getString(R.string.food_today_timeline_window_end),
                        subtitle = "",
                    ),
                )
            }
        }.sortedBy { it.time }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("food_timeline_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.food_today_timeline_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            day.shape?.let { shape ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("food_day_shape_badge"),
                ) {
                    Text(
                        text = stringResource(shape.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        events.forEach { node ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        when {
                            node.isTraining -> colors.accentSoft
                            node.isMeal -> colors.bgSubtle
                            else -> colors.bg
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatTimeHhMm(node.time),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (node.isTraining) colors.accent else colors.ink,
                    fontWeight = FontWeight.Black,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.ink,
                        fontWeight = if (node.isTraining || node.isMeal) FontWeight.Bold else FontWeight.Medium,
                    )
                    if (node.subtitle.isNotBlank()) {
                        Text(
                            text = node.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (node.isTraining) colors.accent else colors.inkMuted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FastedOrLateCard(
    day: FoodDay,
    isWorking: Boolean,
    onChoose: (DayChoice) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.5.dp, colors.accent, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("food_timing_choices_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                if (day.shape == DayShape.FASTED) R.string.food_reason_fasted
                else R.string.food_reason_late,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = colors.ink,
        )
        day.minutesUntilNextMealAfterTraining?.let { gap ->
            Text(
                text = stringResource(R.string.food_today_gap_label, formatMinutesAsPersianDuration(gap, context)),
                style = MaterialTheme.typography.titleSmall,
                color = colors.accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("food_gap_text"),
            )
        }
        if (day.choices.isNotEmpty()) {
            Text(
                text = stringResource(R.string.food_today_choices_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
            )
            Text(
                text = stringResource(R.string.food_today_choices_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted,
            )
            day.choices.forEachIndexed { idx, choice ->
                Surface(
                    onClick = { if (!isWorking) onChoose(choice) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("food_day_choice_$idx"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgSubtle,
                    border = BorderStroke(1.dp, colors.borderStrong),
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = formatDayChoiceLabel(choice, context),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.ink,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MealPlanCard(
    mealIndex: Int,
    meal: MealPlan,
    referral: Boolean,
    isWorking: Boolean,
    onShowSource: (Dish) -> Unit,
    onSwapDish: (String) -> Unit,
    onQuickLogMeal: (Dish?) -> Unit,
    onEditFilters: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val dish = meal.dish

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(14.dp)
            .testTag("food_meal_card_$mealIndex"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header row: meal label + time + moment badge (hidden in referral!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (!referral && meal.at != null) {
                    "${mealIndexLabel(mealIndex)} · ${formatTimeHhMm(meal.at!!)}"
                } else {
                    mealIndexLabel(mealIndex)
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            if (!referral) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (meal.moment == MealMoment.REGULAR) colors.bgSubtle else colors.accentSoft,
                        )
                        .border(
                            1.dp,
                            if (meal.moment == MealMoment.REGULAR) colors.border else colors.accent,
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = stringResource(meal.moment.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (meal.moment == MealMoment.REGULAR) colors.inkMuted else colors.accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Why this meal is here
        Text(
            text = stringResource(meal.reason.labelRes()),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )

        if (dish == null || meal.reason == FoodReason.NO_MATCH) {
            // Nothing left after hard filtering
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.painBg)
                    .border(1.dp, colors.painBorder, RoundedCornerShape(10.dp))
                    .padding(12.dp)
                    .testTag("food_no_match_card_$mealIndex"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.food_meal_no_match_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.painInk,
                )
                Text(
                    text = stringResource(R.string.food_meal_no_match_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.painInk,
                )
                BadansaziSecondaryButton(
                    text = stringResource(R.string.food_meal_edit_filters_btn),
                    onClick = onEditFilters,
                    modifier = Modifier.testTag("food_no_match_edit_filters_$mealIndex"),
                )
            }
        } else {
            Text(
                text = dish.nameFa,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.ink,
                modifier = Modifier.testTag("food_meal_dish_name_$mealIndex"),
            )

            // Ingredients with approximate amounts
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = stringResource(R.string.food_meal_ingredients_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.inkMuted,
                )
                dish.portions.forEach { portion ->
                    val line = if (!referral && portion.grams != null) {
                        stringResource(
                            R.string.food_meal_portion_grams,
                            portion.food.nameFa,
                            portion.amountFa,
                            formatPersianInt(portion.grams!!),
                        )
                    } else {
                        stringResource(R.string.food_meal_portion_plain, portion.food.nameFa, portion.amountFa)
                    }
                    Text(
                        text = "• $line",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.ink,
                    )
                }
            }

            // Protein estimate + target share + shake (ONLY when !referral, ALWAYS with «تخمینی» + source 1 tap away)
            if (!referral) {
                dish.protein?.let { est ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgSubtle)
                            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.food_meal_protein_estimate, formatDoublePersian(est.grams)),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = { onShowSource(dish) },
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("food_meal_source_btn_$mealIndex"),
                            shape = RoundedCornerShape(6.dp),
                            color = colors.bgElev,
                            border = BorderStroke(1.dp, colors.borderStrong),
                        ) {
                            Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.food_meal_source_btn),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accent,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                meal.targetShareGrams?.let { share ->
                    Text(
                        text = stringResource(R.string.food_meal_target_share, formatPersianInt(share)),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.ink,
                        modifier = Modifier.testTag("food_meal_target_share_$mealIndex"),
                    )
                }

                if (meal.shakeIncluded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.clusterSoft)
                            .border(1.dp, colors.clusterAccent, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("food_meal_shake_card_$mealIndex"),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.food_meal_shake_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.clusterAccent,
                            fontWeight = FontWeight.Bold,
                        )
                        meal.remainingAfterShakeGrams?.let { rem ->
                            Text(
                                text = stringResource(R.string.food_meal_shake_remaining, formatPersianInt(rem)),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.ink,
                            )
                        }
                    }
                }
            }

            // One-tap swap alternatives
            if (meal.alternatives.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.food_meal_alternatives_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.inkMuted,
                    )
                    meal.alternatives.forEach { alt ->
                        Surface(
                            onClick = { if (!isWorking) onSwapDish(alt.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("food_swap_${mealIndex}_${alt.id}"),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.bgSubtle,
                            border = BorderStroke(1.dp, colors.border),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = alt.nameFa,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = stringResource(R.string.food_meal_swap_btn),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accent,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.food_reason_no_alternative),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                )
            }

            // 2-tap log button
            BadansaziSecondaryButton(
                text = stringResource(R.string.food_meal_log_this_btn),
                onClick = { onQuickLogMeal(dish) },
                modifier = Modifier.testTag("food_meal_log_btn_$mealIndex"),
            )
        }
    }
}

@Composable
private fun MealLogSection(
    logs: List<MealLog>,
    onOpenCustomLog: () -> Unit,
    onDeleteLog: (Long) -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(14.dp)
            .testTag("food_log_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.food_log_section_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
        BadansaziSecondaryButton(
            text = stringResource(R.string.food_log_add_custom_btn),
            onClick = onOpenCustomLog,
            modifier = Modifier.testTag("food_log_add_custom_button"),
        )
        if (logs.isEmpty()) {
            Text(
                text = stringResource(R.string.food_log_empty),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
                modifier = Modifier.testTag("food_log_empty"),
            )
        } else {
            logs.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgSubtle)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("food_log_row_${entry.id}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = mealIndexLabel(entry.meal),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                        )
                        val title = listOfNotNull(
                            entry.dishNameFa?.takeIf { it.isNotBlank() },
                            entry.noteFa?.takeIf { it.isNotBlank() },
                        ).joinToString(" — ")
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                        )
                    }
                    Surface(
                        onClick = { onDeleteLog(entry.id) },
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("food_log_delete_${entry.id}"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.painBg,
                        border = BorderStroke(1.dp, colors.painBorder),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.food_log_delete_btn),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.painInk,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MealLogSheet(
    draft: LogSheetDraft,
    maxMeals: Int,
    isWorking: Boolean,
    onSave: (mealIndex: Int, dishId: String?, noteFa: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    var selectedMeal by remember(draft) { mutableIntStateOf(draft.mealIndex.coerceIn(0, maxMeals - 1)) }
    var noteText by remember(draft) { mutableStateOf("") }
    var validationError by remember { mutableStateOf(false) }

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.food_log_sheet_title),
        onDismiss = onDismiss,
        sheetTag = "food_log_sheet",
        footer = {
            BadansaziPrimaryButton(
                text = stringResource(R.string.food_log_sheet_save_btn),
                enabled = !isWorking,
                onClick = {
                    val trimmed = noteText.trim().takeIf { it.isNotEmpty() }
                    if (draft.dishId == null && trimmed == null) {
                        validationError = true
                    } else {
                        onSave(selectedMeal, draft.dishId, trimmed)
                    }
                },
                modifier = Modifier.testTag("food_log_sheet_save_button"),
            )
            BadansaziSecondaryButton(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (0 until maxMeals).forEach { idx ->
                val active = selectedMeal == idx
                Surface(
                    onClick = { selectedMeal = idx },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("food_log_sheet_meal_$idx"),
                    shape = RoundedCornerShape(8.dp),
                    color = if (active) colors.accent else colors.bgElev,
                    border = BorderStroke(1.dp, if (active) colors.accent else colors.borderStrong),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                        Text(
                            text = mealIndexLabel(idx),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) colors.accentInk else colors.ink,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        draft.dishNameFa?.let { name ->
            Text(
                text = stringResource(R.string.food_log_sheet_dish_label, name),
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
            )
        }

        OutlinedTextField(
            value = noteText,
            onValueChange = {
                noteText = it
                validationError = false
            },
            label = { Text(stringResource(R.string.food_log_sheet_note_label)) },
            placeholder = { Text(stringResource(R.string.food_log_sheet_note_placeholder)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("food_log_sheet_note_input"),
        )

        if (validationError) {
            Text(
                text = stringResource(R.string.save_result_invalid),
                style = MaterialTheme.typography.bodySmall,
                color = colors.painInk,
            )
        }
    }
}
