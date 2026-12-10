package tech.levian.body.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import tech.levian.body.R
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.components.LoadMeaningText
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/** Reusable in-hierarchy bottom sheet overlay that renders cleanly on device and in Roborazzi. */
@Composable
fun BadansaziBottomSheetOverlay(
    title: String,
    onDismiss: () -> Unit,
    sheetTag: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(colors.bg)
                .border(
                    width = 1.5.dp,
                    color = colors.borderStrong,
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .testTag(sheetTag),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("${sheetTag}_close"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgElev,
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.keypad_close),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

/** Equipment-derived available loads for quick-pick chips and nearest-load suggestion (SES-03). */
internal fun computeAvailableLoads(gear: Equipment?): List<Int> {
    if (gear == null || !gear.available || gear.stepGrams <= 0 || gear.maxGrams < gear.minGrams) return emptyList()
    return ((gear.minGrams..gear.maxGrams step gear.stepGrams) + gear.extraLoadsGrams).distinct().sorted()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeightKeypadSheet(
    initialStoredGrams: Int?,
    loadType: LoadType,
    equipment: Equipment?,
    implementCount: Int,
    dumbbellMode: DumbbellEntryMode,
    onConfirmStoredGrams: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val allowNegative = loadType == LoadType.BODYWEIGHT
    val meaning = loadTypeLabel(
        loadType = loadType,
        grams = initialStoredGrams,
        implementCount = implementCount,
        dumbbellMode = dumbbellMode,
        barWeightGrams = equipment?.barWeightGrams,
    )
    var rawText by remember(initialStoredGrams) {
        val initialText = initialStoredGrams?.let { stored ->
            val shown = displayGramsForMode(stored, loadType, implementCount, dumbbellMode)
            toLatinDigits(formatWeightKg(shown)).replace("\u2066", "").replace("\u2069", "")
        } ?: ""
        mutableStateOf(initialText)
    }

    val parsedDisplayGrams = parseWeightInputToGrams(rawText, allowNegative = allowNegative)
    val parsedStoredGrams = parsedDisplayGrams?.let {
        storageGramsFromDisplay(it, loadType, implementCount, dumbbellMode)
    }
    val allAvailableStored = remember(equipment) { computeAvailableLoads(equipment) }
    val quickChipsStored = remember(allAvailableStored, initialStoredGrams) {
        if (allAvailableStored.size <= 7) {
            allAvailableStored
        } else {
            val pivot = initialStoredGrams ?: allAvailableStored[allAvailableStored.size / 3]
            val idx = allAvailableStored.indexOfFirst { it >= pivot }.let { if (it < 0) allAvailableStored.lastIndex else it }
            val start = (idx - 3).coerceIn(0, (allAvailableStored.size - 7).coerceAtLeast(0))
            allAvailableStored.subList(start, (start + 7).coerceAtMost(allAvailableStored.size))
        }
    }
    val nearestAvailableStored = remember(parsedStoredGrams, allAvailableStored) {
        if (parsedStoredGrams == null || allAvailableStored.isEmpty() || parsedStoredGrams in allAvailableStored) null
        else allAvailableStored.minByOrNull { abs(it - parsedStoredGrams) }
    }

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.keypad_title, meaning),
        onDismiss = onDismiss,
        sheetTag = "weight_keypad_sheet",
    ) {
        // Big display box
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bgElev)
                .border(2.dp, colors.borderStrong, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (rawText.isEmpty()) stringResource(R.string.load_empty_dash) else toPersianDigits(rawText),
                style = MaterialTheme.typography.displayMedium,
                color = colors.ink,
                modifier = Modifier.testTag("keypad_value_display"),
            )
            Text(
                text = stringResource(R.string.unit_kg),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkMuted,
            )
        }

        // Direct text field supporting both Persian and Latin keyboard input
        OutlinedTextField(
            value = rawText,
            onValueChange = { rawText = it },
            singleLine = true,
            placeholder = {
                Text(
                    text = stringResource(R.string.keypad_input_placeholder),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkFaint,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("keypad_text_input"),
            shape = RoundedCornerShape(8.dp),
        )

        // Nearest available load hint when user enters an off-step real weight (SES-03)
        if (nearestAvailableStored != null) {
            val nearestDisplay = displayGramsForMode(nearestAvailableStored, loadType, implementCount, dumbbellMode)
            val nearestFormatted = formatWeightKg(nearestDisplay)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.warnBg)
                    .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.keypad_nearest_suggestion, nearestFormatted),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warnInk,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = {
                        rawText = toLatinDigits(nearestFormatted).replace("\u2066", "").replace("\u2069", "")
                    },
                    shape = RoundedCornerShape(6.dp),
                    color = colors.bgElev,
                    border = BorderStroke(1.dp, colors.warnBorder),
                ) {
                    Text(
                        text = stringResource(R.string.keypad_use_nearest, nearestFormatted),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.warnInk,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Equipment quick-select chips
        if (quickChipsStored.isNotEmpty() && equipment != null) {
            val stepDisplay = displayGramsForMode(equipment.stepGrams, loadType, implementCount, dumbbellMode)
            Text(
                text = stringResource(
                    R.string.keypad_available_header,
                    equipment.nameFa,
                    formatWeightKg(stepDisplay),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = colors.inkMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                quickChipsStored.forEach { storedChip ->
                    val displayChip = displayGramsForMode(storedChip, loadType, implementCount, dumbbellMode)
                    val selected = parsedStoredGrams == storedChip
                    val chipLabel = formatWeightKg(displayChip, showPlusSign = allowNegative)
                    Surface(
                        onClick = {
                            rawText = toLatinDigits(formatWeightKg(displayChip))
                                .replace("\u2066", "")
                                .replace("\u2069", "")
                        },
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("quick_load_$storedChip"),
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) colors.accent else colors.bgElev,
                        contentColor = if (selected) colors.accentInk else colors.ink,
                        border = BorderStroke(1.5.dp, if (selected) colors.accent else colors.border),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = chipLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (selected) colors.accentInk else colors.ink,
                            )
                        }
                    }
                }
            }
        }

        if (allowNegative) {
            BadansaziSecondaryButton(
                text = stringResource(R.string.keypad_toggle_sign),
                onClick = {
                    rawText = if (rawText.startsWith("-")) rawText.removePrefix("-") else "-$rawText"
                },
                strongBorder = false,
            )
        }

        // Tactile 3x4 Persian numeric keypad in LTR order (1-2-3 left to right)
        val backspaceCd = stringResource(R.string.cd_backspace)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf(".", "0", "BACK"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        row.forEach { key ->
                            val label = when (key) {
                                "BACK" -> "⌫"
                                "." -> "٫"
                                else -> toPersianDigits(key)
                            }
                            Surface(
                                onClick = {
                                    when (key) {
                                        "BACK" -> if (rawText.isNotEmpty()) rawText = rawText.dropLast(1)
                                        "." -> if (!rawText.contains(".") && !rawText.contains("٫")) {
                                            rawText = if (rawText.isEmpty() || rawText == "-") "${rawText}0." else "$rawText."
                                        }
                                        else -> if (rawText.length < 8) rawText += key
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .semantics {
                                        if (key == "BACK") contentDescription = backspaceCd
                                    }
                                    .testTag("key_$key"),
                                shape = RoundedCornerShape(8.dp),
                                color = colors.bgElev,
                                border = BorderStroke(1.dp, colors.border),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = colors.ink,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.keypad_confirm),
            enabled = parsedStoredGrams != null,
            onClick = { parsedStoredGrams?.let(onConfirmStoredGrams) },
            modifier = Modifier.testTag("keypad_confirm_button"),
        )
    }
}

@Composable
fun PainReportSheet(
    exerciseName: String,
    onSubmit: (BodyArea, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    var selectedArea by remember { mutableStateOf<BodyArea?>(BodyArea.SHOULDER) }
    var note by remember { mutableStateOf("") }

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.pain_sheet_title, exerciseName),
        onDismiss = onDismiss,
        sheetTag = "pain_sheet",
    ) {
        // Explicit product rule: pain is never recorded as "heavy"
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.painBg)
                .border(1.5.dp, colors.painBorder, RoundedCornerShape(10.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.pain_sheet_warning_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.painInk,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = stringResource(R.string.pain_sheet_warning_body),
                style = MaterialTheme.typography.bodySmall,
                color = colors.painInk,
            )
        }

        Text(
            text = stringResource(R.string.pain_sheet_pick_area),
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
        )

        // 3-column grid of BodyArea options
        val areas = BodyArea.entries
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            areas.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rowItems.forEach { area ->
                        val selected = selectedArea == area
                        Surface(
                            onClick = { selectedArea = area },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pain_area_${area.name}"),
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) colors.painBg else colors.bgElev,
                            border = BorderStroke(1.5.dp, if (selected) colors.painBorder else colors.border),
                        ) {
                            Box(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(area.labelRes()),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (selected) colors.painInk else colors.ink,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.pain_sheet_note_label),
                style = MaterialTheme.typography.labelMedium,
                color = colors.inkMuted,
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = stringResource(R.string.pain_sheet_note_placeholder),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkFaint,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pain_note_input"),
                shape = RoundedCornerShape(8.dp),
            )
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.pain_sheet_submit),
            enabled = selectedArea != null,
            containerColor = colors.painSolidBg,
            contentColor = colors.painSolidInk,
            onClick = { selectedArea?.let { onSubmit(it, note.trim().ifEmpty { null }) } },
            modifier = Modifier.testTag("pain_submit_button"),
        )

        Text(
            text = stringResource(R.string.pain_sheet_footer),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun SubstitutePickerSheet(
    originalExerciseName: String,
    substitutes: List<Exercise>,
    dumbbellMode: DumbbellEntryMode,
    allowSkipSlot: Boolean,
    onSelect: (Exercise) -> Unit,
    onSkipSlot: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.sub_sheet_title, originalExerciseName),
        onDismiss = onDismiss,
        sheetTag = "substitute_sheet",
    ) {
        Text(
            text = stringResource(R.string.sub_sheet_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )

        if (substitutes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.sub_sheet_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                )
            }
        } else {
            substitutes.forEach { ex ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = ex.nameFa,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = "${stringResource(ex.primaryMuscle.labelRes())} · ${formatPersianInt(ex.repMin)} تا ${formatPersianInt(ex.repMax)} ${stringResource(R.string.unit_reps)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                        LoadMeaningText(
                            loadType = ex.loadType,
                            implementCount = ex.implementCount,
                            dumbbellMode = dumbbellMode,
                            emphasized = false,
                        )
                    }
                    Surface(
                        onClick = { onSelect(ex) },
                        modifier = Modifier
                            .heightIn(min = BadansaziThemeTokens.touchMin)
                            .testTag("sub_select_${ex.id}"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.accent,
                        contentColor = colors.accentInk,
                    ) {
                        Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.sub_sheet_select),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.accentInk,
                            )
                        }
                    }
                }
            }
        }

        if (allowSkipSlot) {
            BadansaziSecondaryButton(
                text = stringResource(R.string.sub_sheet_skip_slot),
                onClick = onSkipSlot,
                modifier = Modifier.testTag("sub_skip_slot_button"),
            )
        }
    }
}

@Composable
fun LoggedSetsSheet(
    records: List<SetRecord>,
    exerciseLookup: (String) -> Exercise?,
    equipmentLookup: (String) -> Equipment?,
    dumbbellMode: DumbbellEntryMode,
    onEditRecord: (SetRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val workRecords = records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }.reversed()

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.edit_list_title),
        onDismiss = onDismiss,
        sheetTag = "logged_sets_sheet",
    ) {
        if (workRecords.isEmpty()) {
            Text(
                text = stringResource(R.string.edit_list_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkMuted,
            )
        } else {
            workRecords.forEach { rec ->
                val ex = exerciseLookup(rec.exerciseId)
                val gear = equipmentLookup(rec.equipmentId)
                val loadText = rec.loadGrams?.let { g ->
                    if (rec.loadType == LoadType.BODYWEIGHT) {
                        if (g == 0) stringResource(R.string.load_bodyweight)
                        else "${formatWeightKg(g, showPlusSign = true)} ${stringResource(R.string.unit_kg_short)}"
                    } else {
                        val shown = displayGramsForMode(g, rec.loadType, ex?.implementCount ?: 2, dumbbellMode)
                        "${formatWeightKg(shown)} ${stringResource(R.string.unit_kg_short)}"
                    }
                } ?: stringResource(R.string.load_empty_dash)
                val meaning = loadTypeLabel(
                    loadType = rec.loadType,
                    grams = rec.loadGrams,
                    implementCount = ex?.implementCount ?: 2,
                    dumbbellMode = dumbbellMode,
                    barWeightGrams = gear?.barWeightGrams,
                )
                val repsStr = if (rec.reps.size > 1) formatClusterReps(rec.reps) else formatPersianInt(rec.reps.firstOrNull() ?: 0)
                val ratingStr = rec.rating?.let { stringResource(it.labelRes()) } ?: ""

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = ex?.nameFa ?: rec.exerciseId,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                        Text(
                            text = "$loadText ($meaning) × $repsStr · $ratingStr",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                    Surface(
                        onClick = { onEditRecord(rec) },
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("edit_record_${rec.id}"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgSubtle,
                        border = BorderStroke(1.dp, colors.borderStrong),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.edit_btn),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.ink,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditSetSheet(
    record: SetRecord,
    exercise: Exercise?,
    equipment: Equipment?,
    dumbbellMode: DumbbellEntryMode,
    stepLoad: (fromGrams: Int, up: Boolean) -> Int?,
    onSave: (loadGrams: Int, reps: List<Int>, rating: SetRating) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    var loadGrams by remember(record.id) { mutableIntStateOf(record.loadGrams ?: 0) }
    var reps by remember(record.id) { mutableStateOf(record.reps) }
    var rating by remember(record.id) { mutableStateOf(record.rating ?: SetRating.OK) }
    val stepGrams = equipment?.stepGrams ?: 2500
    val implementCount = exercise?.implementCount ?: 2

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.edit_set_title, exercise?.nameFa ?: record.exerciseId),
        onDismiss = onDismiss,
        sheetTag = "edit_set_sheet",
    ) {
        // Load editor with mandatory SES-06 label
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.session_weight_header), style = MaterialTheme.typography.titleSmall, color = colors.inkMuted)
                LoadMeaningText(
                    loadType = record.loadType,
                    loadGrams = loadGrams,
                    implementCount = implementCount,
                    dumbbellMode = dumbbellMode,
                    barWeightGrams = equipment?.barWeightGrams,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = {
                        loadGrams = stepLoad(loadGrams, true) ?: (loadGrams + stepGrams)
                    },
                    modifier = Modifier.size(56.dp).testTag("edit_load_plus"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgElev,
                    border = BorderStroke(1.5.dp, colors.borderStrong),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("+", style = MaterialTheme.typography.headlineSmall, color = colors.ink)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val shown = if (record.loadType == LoadType.BODYWEIGHT) {
                        formatWeightKg(loadGrams, showPlusSign = true)
                    } else {
                        formatWeightKg(displayGramsForMode(loadGrams, record.loadType, implementCount, dumbbellMode))
                    }
                    Text(
                        text = "$shown ${stringResource(R.string.unit_kg_short)}",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                }
                Surface(
                    onClick = {
                        val candidate = stepLoad(loadGrams, false) ?: (loadGrams - stepGrams)
                        if (candidate >= 0 || record.loadType == LoadType.BODYWEIGHT) loadGrams = candidate
                    },
                    modifier = Modifier.size(56.dp).testTag("edit_load_minus"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgElev,
                    border = BorderStroke(1.5.dp, colors.borderStrong),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("−", style = MaterialTheme.typography.headlineSmall, color = colors.ink)
                    }
                }
            }
        }

        // Per-part reps editors (1 for normal set, N for cluster set)
        reps.forEachIndexed { idx, value ->
            val minForPart = if (reps.size > 1) 0 else 1
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (reps.size > 1) {
                        stringResource(R.string.edit_set_part_label, formatPersianInt(idx + 1))
                    } else {
                        stringResource(R.string.session_reps_header)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.inkMuted,
                    modifier = Modifier.width(72.dp),
                )
                Surface(
                    onClick = {
                        reps = reps.toMutableList().also { it[idx] = (value + 1).coerceAtMost(99) }
                    },
                    modifier = Modifier.size(48.dp).testTag("edit_reps_plus_$idx"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgElev,
                    border = BorderStroke(1.5.dp, colors.borderStrong),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("+", style = MaterialTheme.typography.titleLarge, color = colors.ink)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(formatPersianInt(value), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                }
                Surface(
                    onClick = {
                        reps = reps.toMutableList().also { it[idx] = (value - 1).coerceAtLeast(minForPart) }
                    },
                    modifier = Modifier.size(48.dp).testTag("edit_reps_minus_$idx"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgElev,
                    border = BorderStroke(1.5.dp, colors.borderStrong),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("−", style = MaterialTheme.typography.titleLarge, color = colors.ink)
                    }
                }
            }
        }

        // Rating picker
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SetRating.entries.forEach { option ->
                val selected = rating == option
                Surface(
                    onClick = { rating = option },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("edit_rating_${option.name}"),
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) colors.accent else colors.bgElev,
                    border = BorderStroke(1.5.dp, if (selected) colors.accent else colors.border),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(option.labelRes()),
                            style = MaterialTheme.typography.titleSmall,
                            color = if (selected) colors.accentInk else colors.ink,
                        )
                    }
                }
            }
        }

        BadansaziPrimaryButton(
            text = stringResource(R.string.edit_set_save),
            onClick = { onSave(loadGrams, reps, rating) },
            modifier = Modifier.testTag("edit_save_button"),
        )
        BadansaziSecondaryButton(
            text = stringResource(R.string.edit_set_delete),
            onClick = onDelete,
            modifier = Modifier.testTag("edit_delete_button"),
        )
    }
}

@Composable
fun SkipSlotConfirmSheet(
    exerciseName: String,
    onConfirmSkip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.skip_slot_confirm_title),
        onDismiss = onDismiss,
        sheetTag = "skip_slot_sheet",
    ) {
        Text(
            text = stringResource(R.string.skip_slot_confirm_body, exerciseName),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.inkMuted,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BadansaziPrimaryButton(
                text = stringResource(R.string.skip_slot_confirm_yes),
                onClick = onConfirmSkip,
                modifier = Modifier
                    .weight(1f)
                    .testTag("skip_slot_confirm_button"),
            )
            BadansaziSecondaryButton(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
