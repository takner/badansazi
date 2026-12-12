package tech.levian.body.ui.food

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.Allergen
import tech.levian.body.model.FoodItem
import tech.levian.body.model.FoodProfile
import tech.levian.body.model.SaveResult
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

private fun minutesBetweenTimes(from: LocalTime, to: LocalTime): Int =
    Math.floorMod(ChronoUnit.MINUTES.between(from, to).toInt(), 1440)

private fun stepTimeByMinutes(time: LocalTime, deltaMinutes: Int): LocalTime {
    val total = Math.floorMod(time.hour * 60 + time.minute + deltaMinutes, 1440)
    return LocalTime.of(total / 60, total % 60)
}

/**
 * 3-step Food Setup wizard (NUT-01, NUT-03..05, NUT-08):
 * 1. Eating window, 2 meal times (+ optional 3rd), and usual training time (prefilled from schedule).
 * 2. Allergies, dislikes, and optional foods-at-home filter.
 * 3. Optional protein shake (label grams + meal) and optional daily protein target (owner/specialist note).
 * Everything is editable later and numeric fields render Persian digits.
 */
@Composable
fun FoodSetupScreen(
    existingProfile: FoodProfile?,
    catalog: List<FoodItem>,
    scheduleTrainingTime: LocalTime?,
    onSaveProfile: suspend (FoodProfile) -> SaveResult,
    onSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    referral: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()

    val firstStep = if (referral) 1 else 0
    val lastStep = if (referral) 1 else 2
    var step by remember(referral) { mutableIntStateOf(firstStep) }
    var windowStart by remember(existingProfile) {
        mutableStateOf(existingProfile?.windowStart ?: LocalTime.of(12, 0))
    }
    var windowEnd by remember(existingProfile) {
        mutableStateOf(existingProfile?.windowEnd ?: LocalTime.of(21, 0))
    }
    var hasThirdMeal by remember(existingProfile) {
        mutableStateOf((existingProfile?.meals?.size ?: 2) >= 3)
    }
    var meal1 by remember(existingProfile) {
        mutableStateOf(existingProfile?.meals?.getOrNull(0) ?: LocalTime.of(15, 0))
    }
    var meal2 by remember(existingProfile) {
        mutableStateOf(existingProfile?.meals?.getOrNull(1) ?: LocalTime.of(20, 0))
    }
    var meal3 by remember(existingProfile) {
        mutableStateOf(existingProfile?.meals?.getOrNull(2) ?: LocalTime.of(20, 30))
    }
    var hasTrainingTime by remember(existingProfile, scheduleTrainingTime) {
        mutableStateOf(
            if (existingProfile != null) existingProfile.trainingTime != null else true,
        )
    }
    var trainingTime by remember(existingProfile, scheduleTrainingTime) {
        mutableStateOf(existingProfile?.trainingTime ?: scheduleTrainingTime ?: LocalTime.of(18, 0))
    }

    // Step 2: Filters
    var allergens by remember(existingProfile) {
        mutableStateOf(existingProfile?.allergens ?: emptySet())
    }
    var dislikes by remember(existingProfile) {
        mutableStateOf(existingProfile?.dislikes ?: emptySet())
    }
    var limitAvailable by remember(existingProfile) {
        mutableStateOf(existingProfile?.available != null)
    }
    var availableIds by remember(existingProfile, catalog) {
        mutableStateOf(existingProfile?.available ?: catalog.map { it.id }.toSet())
    }

    // Step 3: Shake & Target (Persian digits in numeric inputs)
    var hasShake by remember(existingProfile) {
        mutableStateOf(existingProfile?.hasShake ?: false)
    }
    var shakeGramsText by remember(existingProfile) {
        mutableStateOf(existingProfile?.shakeProteinGrams?.let(::formatPersianInt) ?: "")
    }
    var shakeMealIndex by remember(existingProfile) {
        mutableStateOf(existingProfile?.shakeMeal)
    }
    var hasProteinTarget by remember(existingProfile) {
        mutableStateOf(existingProfile?.dailyProteinTargetGrams != null)
    }
    var targetGramsText by remember(existingProfile) {
        mutableStateOf(existingProfile?.dailyProteinTargetGrams?.let(::formatPersianInt) ?: "")
    }

    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val activeMeals = if (hasThirdMeal) listOf(meal1, meal2, meal3) else listOf(meal1, meal2)
    val windowMinutes = minutesBetweenTimes(windowStart, windowEnd)
    val fastingMinutes = if (windowMinutes == 0) 0 else 1440 - windowMinutes
    val shortFastingWarning = windowMinutes > 0 && fastingMinutes < 720

    fun validateTiming(): Boolean {
        if (windowMinutes == 0) {
            errorRes = R.string.food_setup_invalid_times
            return false
        }
        val offsets = activeMeals.map { minutesBetweenTimes(windowStart, it) }
        if (offsets.any { it > windowMinutes } || offsets.zipWithNext().any { (a, b) -> a >= b }) {
            errorRes = R.string.food_setup_invalid_times
            return false
        }
        errorRes = null
        return true
    }

    fun buildAndValidateProfile(): FoodProfile? {
        if (referral && existingProfile != null) return existingProfile.copy(
            allergens = allergens, dislikes = dislikes, available = availableIds.takeIf { limitAvailable },
        )
        if (!validateTiming()) return null
        val parsedShakeGrams = if (hasShake && shakeGramsText.isNotBlank()) {
            parsePositiveIntInput(shakeGramsText) ?: run {
                errorRes = R.string.save_result_invalid
                return null
            }
        } else null
        val parsedTarget = if (hasProteinTarget) {
            parsePositiveIntInput(targetGramsText) ?: run {
                errorRes = R.string.save_result_invalid
                return null
            }
        } else null
        val effectiveShakeMeal = if (hasShake) shakeMealIndex?.takeIf { it in activeMeals.indices } else null
        errorRes = null
        return FoodProfile(
            windowStart = windowStart,
            windowEnd = windowEnd,
            meals = activeMeals,
            trainingTime = trainingTime.takeIf { hasTrainingTime },
            allergens = allergens,
            dislikes = dislikes,
            available = availableIds.takeIf { limitAvailable },
            hasShake = hasShake,
            shakeProteinGrams = parsedShakeGrams,
            shakeMeal = effectiveShakeMeal,
            dailyProteinTargetGrams = parsedTarget,
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("food_setup_screen"),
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
                onClick = {
                    errorRes = null
                    if (step > firstStep) step -= 1 else onBack()
                },
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("food_setup_back"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(if (step > firstStep) R.string.onb_back else R.string.preview_back),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.food_setup_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                )
                if (!referral) Text(
                    text = stringResource(
                        R.string.food_setup_step_counter,
                        formatPersianInt(step + 1),
                        formatPersianInt(3),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent,
                )
            }
        }

        // Progress bar
        if (!referral) Box(Modifier.fillMaxWidth().height(3.dp).background(colors.border)) {
            Box(
                Modifier
                    .fillMaxWidth((step + 1) / 3f)
                    .fillMaxHeight()
                    .background(colors.accent),
            )
        }

        // Scrollable content
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            errorRes?.let { res ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.painBg)
                        .border(1.5.dp, colors.painBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                        .testTag("food_setup_error"),
                ) {
                    Text(
                        text = stringResource(res),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.painInk,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            when (step) {
                0 -> {
                    Text(
                        text = stringResource(R.string.food_setup_step1_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.food_setup_step1_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted,
                    )

                    TimeStepperCard(
                        label = stringResource(R.string.food_setup_window_start),
                        time = windowStart,
                        tagPrefix = "food_window_start",
                        onMinus = { windowStart = stepTimeByMinutes(windowStart, -30) },
                        onPlus = { windowStart = stepTimeByMinutes(windowStart, 30) },
                    )
                    TimeStepperCard(
                        label = stringResource(R.string.food_setup_window_end),
                        time = windowEnd,
                        tagPrefix = "food_window_end",
                        onMinus = { windowEnd = stepTimeByMinutes(windowEnd, -30) },
                        onPlus = { windowEnd = stepTimeByMinutes(windowEnd, 30) },
                    )

                    if (shortFastingWarning) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.warnBg)
                                .border(1.dp, colors.warnBorder, RoundedCornerShape(10.dp))
                                .padding(10.dp)
                                .testTag("food_short_fasting_note"),
                        ) {
                            Text(
                                text = stringResource(R.string.food_reason_short_fasting),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.warnInk,
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.food_setup_meals_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    TimeStepperCard(
                        label = mealIndexLabel(0),
                        time = meal1,
                        tagPrefix = "food_meal_0",
                        onMinus = { meal1 = stepTimeByMinutes(meal1, -30) },
                        onPlus = { meal1 = stepTimeByMinutes(meal1, 30) },
                    )
                    TimeStepperCard(
                        label = mealIndexLabel(1),
                        time = meal2,
                        tagPrefix = "food_meal_1",
                        onMinus = { meal2 = stepTimeByMinutes(meal2, -30) },
                        onPlus = { meal2 = stepTimeByMinutes(meal2, 30) },
                    )

                    FoodToggleCard(
                        title = stringResource(R.string.food_setup_third_meal_toggle),
                        checked = hasThirdMeal,
                        tag = "food_third_meal_toggle",
                        onToggle = {
                            val enable = !hasThirdMeal
                            hasThirdMeal = enable
                            if (enable) {
                                // Place meals evenly inside the window when enabling a 3rd meal
                                val span = minutesBetweenTimes(windowStart, windowEnd)
                                if (span >= 120) {
                                    meal1 = windowStart
                                    meal2 = stepTimeByMinutes(windowStart, (span / 2 / 30) * 30)
                                    meal3 = stepTimeByMinutes(windowEnd, -30)
                                }
                            }
                        },
                    )

                    if (hasThirdMeal) {
                        TimeStepperCard(
                            label = mealIndexLabel(2),
                            time = meal3,
                            tagPrefix = "food_meal_2",
                            onMinus = { meal3 = stepTimeByMinutes(meal3, -30) },
                            onPlus = { meal3 = stepTimeByMinutes(meal3, 30) },
                        )
                    }

                    FoodToggleCard(
                        title = stringResource(R.string.food_setup_training_toggle),
                        checked = hasTrainingTime,
                        tag = "food_training_toggle",
                        onToggle = { hasTrainingTime = !hasTrainingTime },
                    )
                    if (hasTrainingTime) {
                        TimeStepperCard(
                            label = stringResource(R.string.food_setup_training_time),
                            time = trainingTime,
                            tagPrefix = "food_training_time",
                            onMinus = { trainingTime = stepTimeByMinutes(trainingTime, -30) },
                            onPlus = { trainingTime = stepTimeByMinutes(trainingTime, 30) },
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.food_setup_training_rest_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                }

                1 -> {
                    Text(
                        text = stringResource(R.string.food_setup_step2_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(if (referral) R.string.food_referral_body else R.string.food_setup_step2_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted,
                    )

                    Text(
                        text = stringResource(R.string.food_setup_allergens_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Allergen.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { allergen ->
                                val selected = allergen in allergens
                                SelectableChipButton(
                                    label = stringResource(allergen.labelRes()),
                                    selected = selected,
                                    tag = "food_allergen_${allergen.name}",
                                    onClick = {
                                        allergens = if (selected) allergens - allergen else allergens + allergen
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }

                    if (catalog.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.food_setup_dislikes_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        catalog.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { item ->
                                    val selected = item.id in dislikes
                                    SelectableChipButton(
                                        label = item.nameFa,
                                        selected = selected,
                                        tag = "food_dislike_${item.id}",
                                        onClick = {
                                            dislikes = if (selected) dislikes - item.id else dislikes + item.id
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }

                        FoodToggleCard(
                            title = stringResource(R.string.food_setup_available_toggle),
                            checked = limitAvailable,
                            tag = "food_available_toggle",
                            onToggle = {
                                limitAvailable = !limitAvailable
                                if (limitAvailable && availableIds.isEmpty()) {
                                    availableIds = catalog.map { it.id }.toSet()
                                }
                            },
                        )
                        if (limitAvailable) {
                            Text(
                                text = stringResource(R.string.food_setup_available_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted,
                            )
                            catalog.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { item ->
                                        val selected = item.id in availableIds
                                        SelectableChipButton(
                                            label = item.nameFa,
                                            selected = selected,
                                            tag = "food_available_${item.id}",
                                            onClick = {
                                                availableIds = if (selected) availableIds - item.id else availableIds + item.id
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                2 -> {
                    Text(
                        text = stringResource(R.string.food_setup_step3_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.food_setup_step3_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted,
                    )

                    // Optional protein shake (NUT-05)
                    FoodToggleCard(
                        title = stringResource(R.string.food_setup_shake_toggle),
                        checked = hasShake,
                        tag = "food_shake_toggle",
                        onToggle = {
                            hasShake = !hasShake
                            if (!hasShake) {
                                shakeGramsText = ""
                                shakeMealIndex = null
                            } else if (shakeMealIndex == null) {
                                shakeMealIndex = activeMeals.lastIndex
                            }
                        },
                    )
                    if (hasShake) {
                        OutlinedTextField(
                            visualTransformation = PersianNumberTransformation,
                            value = shakeGramsText,
                            onValueChange = {
                                shakeGramsText = normalizePersianNumericInput(it, allowDecimal = false)
                                errorRes = null
                            },
                            label = { Text(stringResource(R.string.food_setup_shake_grams_label)) },
                            placeholder = { Text(stringResource(R.string.food_setup_shake_grams_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("food_shake_grams_input"),
                        )
                        Text(
                            text = stringResource(R.string.food_setup_shake_meal_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            activeMeals.indices.forEach { idx ->
                                SelectableChipButton(
                                    label = mealIndexLabel(idx),
                                    selected = shakeMealIndex == idx,
                                    tag = "food_shake_meal_$idx",
                                    onClick = { shakeMealIndex = idx },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            SelectableChipButton(
                                label = stringResource(R.string.food_setup_shake_meal_none),
                                selected = shakeMealIndex == null,
                                tag = "food_shake_meal_none",
                                onClick = { shakeMealIndex = null },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // Optional daily protein target (NUT-03 — explicit origin sentence!)
                    FoodToggleCard(
                        title = stringResource(R.string.food_setup_target_toggle),
                        checked = hasProteinTarget,
                        tag = "food_target_toggle",
                        onToggle = {
                            hasProteinTarget = !hasProteinTarget
                            if (!hasProteinTarget) targetGramsText = ""
                        },
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bgElev)
                            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .testTag("food_target_origin_note"),
                    ) {
                        Text(
                            text = stringResource(R.string.food_setup_target_origin_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                    if (hasProteinTarget) {
                        OutlinedTextField(
                            visualTransformation = PersianNumberTransformation,
                            value = targetGramsText,
                            onValueChange = {
                                targetGramsText = normalizePersianNumericInput(it, allowDecimal = false)
                                errorRes = null
                            },
                            label = { Text(stringResource(R.string.food_setup_target_grams_label)) },
                            placeholder = { Text(stringResource(R.string.food_setup_target_grams_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("food_target_grams_input"),
                        )
                    }
                }
            }
        }

        // Fixed footer above system nav bar & IME
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgDock)
                .border(1.dp, colors.border)
                .navigationBarsPadding()
                .imePadding()
                .padding(14.dp),
        ) {
            if (step < lastStep) {
                BadansaziPrimaryButton(
                    text = stringResource(R.string.onb_next),
                    onClick = {
                        if (step == 0 && !validateTiming()) return@BadansaziPrimaryButton
                        errorRes = null
                        step += 1
                    },
                    modifier = Modifier.testTag("food_setup_next_button"),
                )
            } else {
                BadansaziPrimaryButton(
                    text = stringResource(R.string.food_setup_save_btn),
                    enabled = !isSaving,
                    onClick = {
                        val draft = buildAndValidateProfile() ?: return@BadansaziPrimaryButton
                        scope.launch {
                            isSaving = true
                            try {
                                when (val res = onSaveProfile(draft)) {
                                    SaveResult.SAVED -> onSaved()
                                    else -> errorRes = res.messageRes()
                                }
                            } finally {
                                isSaving = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("food_setup_save_button"),
                )
            }
        }
    }
}

@Composable
private fun TimeStepperCard(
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
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                    Text("+", style = MaterialTheme.typography.titleLarge, color = colors.ink, fontWeight = FontWeight.Black)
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
                onClick = onMinus,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("${tagPrefix}_minus"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.borderStrong),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("−", style = MaterialTheme.typography.titleLarge, color = colors.ink, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun FoodToggleCard(
    title: String,
    checked: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, if (checked) colors.accent else colors.border),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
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
    }
}

@Composable
private fun SelectableChipButton(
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
            .heightIn(min = 48.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.accent else colors.bgElev,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.borderStrong),
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.accentInk else colors.ink,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}
