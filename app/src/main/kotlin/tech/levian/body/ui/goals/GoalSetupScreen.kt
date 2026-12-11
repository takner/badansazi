package tech.levian.body.ui.goals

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
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.session.BadansaziBottomSheetOverlay
import tech.levian.body.ui.theme.BadansaziThemeTokens

private val MAINTAIN_TOLERANCE_OPTIONS_GRAMS = listOf(500, 1000, 1500, 2000)

/** Returns true if editing [existing] with [draft] changes any existing start baseline (GOL-01). */
internal fun hasGoalStartChanged(existing: Goal?, draft: GoalDraft): Boolean {
    if (existing == null) return false
    if (existing.weight != null && draft.weight != null && existing.weight!!.start != draft.weight!!.start) return true
    if (existing.waist != null && draft.waist != null && existing.waist!!.start != draft.waist!!.start) return true
    if (existing.arm != null && draft.arm != null && existing.arm!!.start != draft.arm!!.start) return true
    for ((id, oldSpan) in existing.keyLifts) {
        val newSpan = draft.keyLifts[id]
        if (newSpan != null && newSpan.start != oldSpan.start) return true
    }
    return false
}

/**
 * 4-step one-decision-per-screen Goal Setup wizard (GOL-01):
 * 1. Direction (CUT / MAINTAIN / GAIN)
 * 2. Weight target or maintain range (optional)
 * 3. Waist & Arm circumference targets (optional)
 * 4. Key lifts targets (optional, up to 4)
 * Explicit confirmation sheet when changing any start point on an existing goal.
 */
@Composable
fun GoalSetupScreen(
    existingGoal: Goal?,
    availableKeyLifts: List<LiftSeries>,
    latestWeightGrams: Int?,
    latestWaistMm: Int?,
    latestArmMm: Int?,
    exerciseLookup: (String) -> Exercise?,
    onSaveGoal: suspend (GoalDraft, Boolean) -> SaveResult,
    onSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()

    var step by remember { mutableIntStateOf(0) } // 0..3
    var direction by remember(existingGoal) {
        mutableStateOf(existingGoal?.direction ?: GoalDirection.CUT)
    }

    // Step 2: Weight
    var weightEnabled by remember(existingGoal) {
        mutableStateOf(existingGoal == null || existingGoal.weight != null)
    }
    var weightStartText by remember(existingGoal, latestWeightGrams) {
        val grams = existingGoal?.weight?.start ?: latestWeightGrams
        mutableStateOf(grams?.let { formatBodyWeightKg(it) } ?: "")
    }
    var weightTargetText by remember(existingGoal) {
        val grams = existingGoal?.weight?.target
        mutableStateOf(grams?.let { formatBodyWeightKg(it) } ?: "")
    }
    var maintainTolGrams by remember(existingGoal) {
        mutableIntStateOf(existingGoal?.maintainToleranceGrams ?: 1000)
    }

    // Step 3: Waist & Arm
    var waistEnabled by remember(existingGoal) { mutableStateOf(existingGoal?.waist != null) }
    var waistStartText by remember(existingGoal, latestWaistMm) {
        val mm = existingGoal?.waist?.start ?: latestWaistMm
        mutableStateOf(mm?.let { formatCmFromMm(it) } ?: "")
    }
    var waistTargetText by remember(existingGoal) {
        mutableStateOf(existingGoal?.waist?.target?.let { formatCmFromMm(it) } ?: "")
    }
    var armEnabled by remember(existingGoal) { mutableStateOf(existingGoal?.arm != null) }
    var armStartText by remember(existingGoal, latestArmMm) {
        val mm = existingGoal?.arm?.start ?: latestArmMm
        mutableStateOf(mm?.let { formatCmFromMm(it) } ?: "")
    }
    var armTargetText by remember(existingGoal) {
        mutableStateOf(existingGoal?.arm?.target?.let { formatCmFromMm(it) } ?: "")
    }

    // Step 4: Key lifts (up to 4)
    val liftIds = availableKeyLifts.map { it.exerciseId }.distinct()
    var liftEnabled by remember(existingGoal) {
        mutableStateOf(existingGoal?.keyLifts.orEmpty().keys.associateWith { true })
    }
    var liftStartText by remember(existingGoal) {
        mutableStateOf(
            existingGoal?.keyLifts.orEmpty().mapValues { (_, span) -> formatWeightKg(span.start) },
        )
    }
    var liftTargetText by remember(existingGoal) {
        mutableStateOf(
            existingGoal?.keyLifts.orEmpty().mapValues { (_, span) -> formatWeightKg(span.target) },
        )
    }

    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var pendingResetDraft by remember { mutableStateOf<GoalDraft?>(null) }

    fun bodyWeight(text: String, previous: Int?): Int? =
        previous?.takeIf { formatBodyWeightKg(it) == toPersianDigits(text) } ?: parseWeightInputToGrams(text)

    fun validateCurrentStepAndBuild(): GoalDraft? {
        errorRes = null
        val weightSpan: Span? = if (weightEnabled) {
            val target = bodyWeight(weightTargetText, existingGoal?.weight?.target)
            if (target == null || target <= 0) {
                errorRes = R.string.goal_setup_invalid_span
                return null
            }
            if (direction == GoalDirection.MAINTAIN) {
                val start = existingGoal?.weight?.start?.takeIf { existingGoal.direction == GoalDirection.MAINTAIN && it == target }
                    ?: target
                Span(start = start, target = target)
            } else {
                val start = bodyWeight(weightStartText, existingGoal?.weight?.start ?: latestWeightGrams)
                if (start == null || start <= 0) {
                    errorRes = R.string.goal_setup_invalid_span
                    return null
                }
                Span(start = start, target = target)
            }
        } else null

        val waistSpan: Span? = if (waistEnabled) {
            val s = parseCmInputToMm(waistStartText)
            val t = parseCmInputToMm(waistTargetText)
            if (s == null || t == null) {
                errorRes = R.string.goal_setup_invalid_span
                return null
            }
            Span(start = s, target = t)
        } else null

        val armSpan: Span? = if (armEnabled) {
            val s = parseCmInputToMm(armStartText)
            val t = parseCmInputToMm(armTargetText)
            if (s == null || t == null) {
                errorRes = R.string.goal_setup_invalid_span
                return null
            }
            Span(start = s, target = t)
        } else null

        val keyLifts = buildMap {
            // Keep saved targets for temporarily unavailable lifts when editing another field.
            putAll(existingGoal?.keyLifts.orEmpty().filterKeys { it !in liftIds })
            for (id in liftIds) {
                if (liftEnabled[id] == true) {
                    val isBw = exerciseLookup(id)?.loadType == LoadType.BODYWEIGHT
                    val s = parseWeightInputToGrams(liftStartText[id].orEmpty(), allowNegative = isBw)
                    val t = parseWeightInputToGrams(liftTargetText[id].orEmpty(), allowNegative = isBw)
                    if (s == null || t == null || (!isBw && (s <= 0 || t <= 0))) {
                        errorRes = R.string.goal_setup_invalid_span
                        return null
                    }
                    put(id, Span(start = s, target = t))
                }
            }
        }

        return GoalDraft(
            direction = direction,
            weight = weightSpan,
            maintainToleranceGrams = if (direction == GoalDirection.MAINTAIN) maintainTolGrams else existingGoal?.maintainToleranceGrams ?: 1000,
            waist = waistSpan,
            arm = armSpan,
            keyLifts = keyLifts,
        )
    }

    fun validateStepOnly(currentStep: Int): Boolean {
        errorRes = null
        return when (currentStep) {
            0 -> true
            1 -> {
                if (!weightEnabled) return true
                val target = bodyWeight(weightTargetText, existingGoal?.weight?.target)
                if (target == null || target <= 0) {
                    errorRes = R.string.goal_setup_invalid_span
                    false
                } else if (direction != GoalDirection.MAINTAIN) {
                    val start = bodyWeight(weightStartText, existingGoal?.weight?.start ?: latestWeightGrams)
                    if (start == null || start <= 0) {
                        errorRes = R.string.goal_setup_invalid_span
                        false
                    } else true
                } else true
            }
            2 -> {
                if (waistEnabled && (parseCmInputToMm(waistStartText) == null || parseCmInputToMm(waistTargetText) == null)) {
                    errorRes = R.string.goal_setup_invalid_span
                    return false
                }
                if (armEnabled && (parseCmInputToMm(armStartText) == null || parseCmInputToMm(armTargetText) == null)) {
                    errorRes = R.string.goal_setup_invalid_span
                    return false
                }
                true
            }
            else -> validateCurrentStepAndBuild() != null
        }
    }

    fun commitSave(draft: GoalDraft, resetStart: Boolean) {
        if (isSaving) return
        scope.launch {
            isSaving = true
            try {
                when (val result = onSaveGoal(draft, resetStart)) {
                    SaveResult.SAVED -> {
                        pendingResetDraft = null
                        errorRes = null
                        onSaved()
                    }
                    else -> {
                        pendingResetDraft = null
                        errorRes = result.messageRes()
                    }
                }
            } finally {
                isSaving = false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("goal_setup_screen"),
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
                    onClick = {
                        errorRes = null
                        if (step > 0) step -= 1 else onBack()
                    },
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("goal_setup_back"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgSubtle,
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(if (step > 0) R.string.onb_back else R.string.preview_back),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.goal_setup_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(
                            R.string.goal_setup_step_counter,
                            formatPersianInt(step + 1),
                            formatPersianInt(4),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accent,
                    )
                }
            }

            // Progress bar
            Box(Modifier.fillMaxWidth().height(3.dp).background(colors.border)) {
                Box(
                    Modifier
                        .fillMaxWidth((step + 1) / 4f)
                        .fillMaxHeight()
                        .background(colors.accent),
                )
            }

            // Scrollable body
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
                            .testTag("goal_setup_error_banner"),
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
                            text = stringResource(R.string.goal_setup_step1_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.goal_setup_step1_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                        GoalDirection.entries.forEach { option ->
                            val selected = direction == option
                            Surface(
                                onClick = { direction = option },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 64.dp)
                                    .testTag("goal_direction_${option.name}"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) colors.accentSoft else colors.bgElev,
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) colors.accent else colors.border,
                                ),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = stringResource(option.labelRes()),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (selected) colors.accent else colors.ink,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                    Text(
                                        text = stringResource(option.descRes()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted,
                                    )
                                }
                            }
                        }
                    }

                    1 -> {
                        Text(
                            text = stringResource(R.string.goal_setup_step2_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(
                                if (direction == GoalDirection.MAINTAIN) R.string.goal_setup_step2_desc_maintain
                                else R.string.goal_setup_step2_desc_cut_gain,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                        OptionalToggleCard(
                            title = stringResource(R.string.goal_setup_enable_weight),
                            checked = weightEnabled,
                            tag = "goal_weight_toggle",
                            onToggle = { weightEnabled = !weightEnabled },
                        )
                        if (weightEnabled) {
                            if (direction != GoalDirection.MAINTAIN) {
                                OutlinedTextField(
                                    visualTransformation = PersianNumberTransformation,
                                    value = weightStartText,
                                    onValueChange = { weightStartText = it },
                                    label = { Text(stringResource(R.string.goal_setup_start_weight)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("goal_weight_start_input"),
                                )
                            }
                            OutlinedTextField(
                                visualTransformation = PersianNumberTransformation,
                                value = weightTargetText,
                                onValueChange = { weightTargetText = it },
                                label = { Text(stringResource(R.string.goal_setup_target_weight)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("goal_weight_target_input"),
                            )
                            if (direction == GoalDirection.MAINTAIN) {
                                Text(
                                    text = stringResource(R.string.goal_setup_maintain_tolerance),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.ink,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MAINTAIN_TOLERANCE_OPTIONS_GRAMS.forEach { tol ->
                                        val selected = maintainTolGrams == tol
                                        Surface(
                                            onClick = { maintainTolGrams = tol },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("goal_tolerance_$tol"),
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (selected) colors.accent else colors.bgElev,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) colors.accent else colors.borderStrong,
                                            ),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "±${formatWeightKg(tol)}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = if (selected) colors.accentInk else colors.ink,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        Text(
                            text = stringResource(R.string.goal_setup_step3_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.goal_setup_step3_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                        OptionalToggleCard(
                            title = stringResource(R.string.goal_setup_enable_waist),
                            checked = waistEnabled,
                            tag = "goal_waist_toggle",
                            onToggle = { waistEnabled = !waistEnabled },
                        )
                        if (waistEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    visualTransformation = PersianNumberTransformation,
                                    value = waistStartText,
                                    onValueChange = { waistStartText = it },
                                    label = { Text(stringResource(R.string.goal_setup_start_waist)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("goal_waist_start_input"),
                                )
                                OutlinedTextField(
                                    visualTransformation = PersianNumberTransformation,
                                    value = waistTargetText,
                                    onValueChange = { waistTargetText = it },
                                    label = { Text(stringResource(R.string.goal_setup_target_waist)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("goal_waist_target_input"),
                                )
                            }
                        }

                        OptionalToggleCard(
                            title = stringResource(R.string.goal_setup_enable_arm),
                            checked = armEnabled,
                            tag = "goal_arm_toggle",
                            onToggle = { armEnabled = !armEnabled },
                        )
                        if (armEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    visualTransformation = PersianNumberTransformation,
                                    value = armStartText,
                                    onValueChange = { armStartText = it },
                                    label = { Text(stringResource(R.string.goal_setup_start_arm)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("goal_arm_start_input"),
                                )
                                OutlinedTextField(
                                    visualTransformation = PersianNumberTransformation,
                                    value = armTargetText,
                                    onValueChange = { armTargetText = it },
                                    label = { Text(stringResource(R.string.goal_setup_target_arm)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("goal_arm_target_input"),
                                )
                            }
                        }
                    }

                    3 -> {
                        Text(
                            text = stringResource(R.string.goal_setup_step4_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.goal_setup_step4_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                        liftIds.forEach { id ->
                            val ex = exerciseLookup(id)
                            val title = ex?.nameFa ?: id
                            val enabled = liftEnabled[id] == true
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.bgElev)
                                    .border(1.dp, if (enabled) colors.accent else colors.border, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OptionalToggleCard(
                                    title = title,
                                    checked = enabled,
                                    tag = "goal_lift_toggle_$id",
                                    onToggle = { liftEnabled = liftEnabled + (id to !enabled) },
                                    flat = true,
                                )
                                if (enabled) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedTextField(
                                            visualTransformation = PersianNumberTransformation,
                                            value = liftStartText[id].orEmpty(),
                                            onValueChange = { liftStartText = liftStartText + (id to it) },
                                            label = { Text(stringResource(R.string.goal_setup_start_load)) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("goal_lift_start_$id"),
                                        )
                                        OutlinedTextField(
                                            visualTransformation = PersianNumberTransformation,
                                            value = liftTargetText[id].orEmpty(),
                                            onValueChange = { liftTargetText = liftTargetText + (id to it) },
                                            label = { Text(stringResource(R.string.goal_setup_target_load)) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("goal_lift_target_$id"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Fixed footer above system nav bar & IME
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgDock)
                    .border(1.dp, colors.border)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (step < 3) {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.onb_next),
                        onClick = {
                            if (validateStepOnly(step)) {
                                step += 1
                            }
                        },
                        modifier = Modifier.testTag("goal_setup_next_button"),
                    )
                    if (step == 1 && weightEnabled) {
                        BadansaziSecondaryButton(
                            text = stringResource(R.string.goal_setup_skip_step),
                            onClick = {
                                weightEnabled = false
                                errorRes = null
                                step += 1
                            },
                            modifier = Modifier.testTag("goal_setup_skip_button"),
                        )
                    }
                } else {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.goal_setup_save_btn),
                        enabled = !isSaving,
                        onClick = {
                            val draft = validateCurrentStepAndBuild() ?: return@BadansaziPrimaryButton
                            if (hasGoalStartChanged(existingGoal, draft)) {
                                pendingResetDraft = draft
                            } else {
                                commitSave(draft, resetStart = false)
                            }
                        },
                        modifier = Modifier.testTag("goal_setup_save_button"),
                    )
                }
            }
        }

        // Explicit start-point reset confirmation sheet (GOL-01)
        pendingResetDraft?.let { draft ->
            BadansaziBottomSheetOverlay(
                title = stringResource(R.string.goal_reset_confirm_title),
                onDismiss = { pendingResetDraft = null },
                sheetTag = "goal_reset_confirm_sheet",
                footer = {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.goal_reset_confirm_yes),
                        enabled = !isSaving,
                        onClick = { commitSave(draft, resetStart = true) },
                        modifier = Modifier.testTag("goal_reset_confirm_yes"),
                    )
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.goal_reset_confirm_no),
                        enabled = !isSaving,
                        onClick = { commitSave(draft, resetStart = false) },
                        modifier = Modifier.testTag("goal_reset_confirm_no"),
                    )
                },
            ) {
                Text(
                    text = stringResource(R.string.goal_reset_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                )
            }
        }
    }
}

@Composable
private fun OptionalToggleCard(
    title: String,
    checked: Boolean,
    tag: String,
    onToggle: () -> Unit,
    flat: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = if (flat) colors.bgSubtle else colors.bgElev,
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
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
