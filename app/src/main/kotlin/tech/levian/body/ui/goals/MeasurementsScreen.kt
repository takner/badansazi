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
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.model.MeasureKind
import tech.levian.body.model.Measurement
import tech.levian.body.model.SaveResult
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.session.BadansaziBottomSheetOverlay
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Quick body-weight entry bottom sheet reachable in 1 tap from Home (total <= 3 taps, GOL-02).
 * Fixed footer stays above system nav bar and IME.
 */
@Composable
fun QuickWeightSheet(
    latestWeight: Measurement?,
    zoneId: ZoneId,
    onSaveWeight: suspend (Int) -> SaveResult,
    onOpenFullMeasurements: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()

    var weightGrams by remember(latestWeight?.id) {
        mutableIntStateOf(latestWeight?.value ?: 80_000)
    }
    var rawText by remember(latestWeight?.id) {
        mutableStateOf(formatBodyWeightKg(latestWeight?.value ?: 80_000))
    }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    fun adjustBy(deltaGrams: Int) {
        val base = parseWeightInputToGrams(rawText, allowNegative = false) ?: weightGrams
        val updated = (base + deltaGrams).coerceIn(20_000, 300_000)
        weightGrams = updated
        rawText = formatBodyWeightKg(updated)
        errorRes = null
    }

    BadansaziBottomSheetOverlay(
        title = stringResource(R.string.quick_weight_sheet_title),
        onDismiss = onDismiss,
        sheetTag = "quick_weight_sheet",
        footer = {
            BadansaziPrimaryButton(
                text = stringResource(R.string.quick_weight_save_btn),
                enabled = !isSaving,
                onClick = {
                    val parsed = parseWeightInputToGrams(rawText, allowNegative = false)
                    if (parsed == null || parsed <= 0) {
                        errorRes = R.string.save_result_invalid
                        return@BadansaziPrimaryButton
                    }
                    scope.launch {
                        isSaving = true
                        try {
                            when (val res = onSaveWeight(parsed)) {
                                SaveResult.SAVED -> onDismiss()
                                else -> errorRes = res.messageRes()
                            }
                        } finally {
                            isSaving = false
                        }
                    }
                },
                modifier = Modifier.testTag("quick_weight_save_button"),
            )
            BadansaziSecondaryButton(
                text = stringResource(R.string.quick_weight_more_measures),
                onClick = {
                    onDismiss()
                    onOpenFullMeasurements()
                },
                modifier = Modifier.testTag("quick_weight_more_button"),
            )
        },
    ) {
        Text(
            text = if (latestWeight != null) {
                stringResource(
                    R.string.quick_weight_latest_hint,
                    formatBodyWeightKg(latestWeight.value),
                    formatJalaliDate(latestWeight.at, zoneId),
                )
            } else {
                stringResource(R.string.quick_weight_no_history_hint)
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )

        errorRes?.let { res ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.painBg)
                    .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                    .padding(10.dp)
                    .testTag("quick_weight_error"),
            ) {
                Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
            }
        }

        OutlinedTextField(
            visualTransformation = PersianNumberTransformation,
            value = rawText,
            onValueChange = {
                rawText = it
                errorRes = null
            },
            singleLine = true,
            suffix = { Text(stringResource(R.string.unit_kg_short)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quick_weight_input"),
        )

        // Quick ±0.1 / ±1 kg steppers on a dedicated row with LTR-isolated signs (crisp at 130% font)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WeightAdjustChip(
                label = formatStepDelta(1000, positive = false),
                tag = "quick_weight_minus_1",
                modifier = Modifier.weight(1f),
            ) { adjustBy(-1000) }
            WeightAdjustChip(
                label = formatStepDelta(100, positive = false),
                tag = "quick_weight_minus_01",
                modifier = Modifier.weight(1f),
            ) { adjustBy(-100) }
            WeightAdjustChip(
                label = formatStepDelta(100, positive = true),
                tag = "quick_weight_plus_01",
                modifier = Modifier.weight(1f),
            ) { adjustBy(100) }
            WeightAdjustChip(
                label = formatStepDelta(1000, positive = true),
                tag = "quick_weight_plus_1",
                modifier = Modifier.weight(1f),
            ) { adjustBy(1000) }
        }
    }
}

@Composable
private fun WeightAdjustChip(
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 50.dp)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = colors.bgElev,
        border = BorderStroke(1.dp, colors.borderStrong),
    ) {
        Box(Modifier.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = colors.ink,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Full Measurements screen: add & delete body weight, waist, and arm measurements (GOL-02).
 */
@Composable
fun MeasurementsScreen(
    initialKind: MeasureKind,
    weights: List<Measurement>,
    waists: List<Measurement>,
    arms: List<Measurement>,
    zoneId: ZoneId,
    nowProvider: () -> Instant,
    onAddMeasurement: suspend (MeasureKind, Int, Instant) -> SaveResult,
    onDeleteMeasurement: suspend (Long) -> SaveResult,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()

    var selectedKind by remember(initialKind) { mutableStateOf(initialKind) }
    var inputText by remember(selectedKind) { mutableStateOf("") }
    var feedbackErrorRes by remember { mutableStateOf<Int?>(null) }
    var savedToast by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Measurement?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    val records = when (selectedKind) {
        MeasureKind.WEIGHT -> weights
        MeasureKind.WAIST -> waists
        MeasureKind.ARM -> arms
    }

    fun formatValueWithUnit(kind: MeasureKind, value: Int, unitKg: String, unitCm: String): String =
        when (kind) {
            MeasureKind.WEIGHT -> "${formatBodyWeightKg(value)} $unitKg"
            MeasureKind.WAIST, MeasureKind.ARM -> "${formatCmFromMm(value)} $unitCm"
        }

    val unitKg = stringResource(R.string.unit_kg_short)
    val unitCm = stringResource(R.string.unit_cm)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("measurements_screen"),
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
                        .testTag("measurements_back_button"),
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
                    text = stringResource(R.string.measures_screen_title),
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
                    .imePadding()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Kind selector tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgSubtle)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MeasureKind.entries.forEach { kind ->
                        val active = selectedKind == kind
                        Surface(
                            onClick = {
                                selectedKind = kind
                                feedbackErrorRes = null
                                savedToast = null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 46.dp)
                                .testTag("measure_tab_${kind.name}"),
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) colors.bgElev else colors.bgSubtle,
                            border = if (active) BorderStroke(1.5.dp, colors.accent) else null,
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                Text(
                                    text = stringResource(kind.labelRes()),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) colors.accent else colors.inkMuted,
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }

                // Entry card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        visualTransformation = PersianNumberTransformation,
                        value = inputText,
                        onValueChange = {
                            inputText = it
                            feedbackErrorRes = null
                            savedToast = null
                        },
                        label = {
                            Text(
                                stringResource(
                                    when (selectedKind) {
                                        MeasureKind.WEIGHT -> R.string.measures_add_weight_label
                                        MeasureKind.WAIST -> R.string.measures_add_waist_label
                                        MeasureKind.ARM -> R.string.measures_add_arm_label
                                    },
                                ),
                            )
                        },
                        placeholder = {
                            Text(
                                stringResource(
                                    if (selectedKind == MeasureKind.WEIGHT) R.string.measures_add_placeholder_weight
                                    else R.string.measures_add_placeholder_cm,
                                ),
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("measure_value_input"),
                    )

                    feedbackErrorRes?.let { res ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.painBg)
                                .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                                .testTag("measure_error_banner"),
                        ) {
                            Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                        }
                    }

                    savedToast?.let { msg ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.easyBg)
                                .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                                .testTag("measure_saved_banner"),
                        ) {
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = colors.easyInk)
                        }
                    }

                    BadansaziPrimaryButton(
                        text = stringResource(R.string.measures_save_btn),
                        enabled = !isWorking,
                        onClick = {
                            val parsed = when (selectedKind) {
                                MeasureKind.WEIGHT -> parseWeightInputToGrams(inputText, allowNegative = false)
                                MeasureKind.WAIST, MeasureKind.ARM -> parseCmInputToMm(inputText)
                            }
                            if (parsed == null || parsed <= 0) {
                                feedbackErrorRes = R.string.save_result_invalid
                                return@BadansaziPrimaryButton
                            }
                            scope.launch {
                                isWorking = true
                                try {
                                    when (val res = onAddMeasurement(selectedKind, parsed, nowProvider())) {
                                        SaveResult.SAVED -> {
                                            inputText = ""
                                            feedbackErrorRes = null
                                            savedToast = formatValueWithUnit(selectedKind, parsed, unitKg, unitCm)
                                        }
                                        else -> {
                                            feedbackErrorRes = res.messageRes()
                                            savedToast = null
                                        }
                                    }
                                } finally {
                                    isWorking = false
                                }
                            }
                        },
                        modifier = Modifier.testTag("measure_save_button"),
                    )

                    Text(
                        text = stringResource(R.string.measures_neutral_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                    )
                }

                // Records list
                Text(
                    text = stringResource(R.string.measures_list_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )

                if (records.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bgElev)
                            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                            .padding(16.dp)
                            .testTag("measures_empty_state"),
                    ) {
                        Text(
                            text = stringResource(R.string.measures_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                    }
                } else {
                    records.forEach { record ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.bgElev)
                                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("measure_row_${record.id}"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = formatValueWithUnit(record.kind, record.value, unitKg, unitCm),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    text = formatJalaliDateTime(record.at, zoneId),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted,
                                )
                            }
                            Surface(
                                onClick = { pendingDelete = record },
                                modifier = Modifier
                                    .heightIn(min = 42.dp)
                                    .testTag("delete_measure_${record.id}"),
                                shape = RoundedCornerShape(8.dp),
                                color = colors.painBg,
                                border = BorderStroke(1.dp, colors.painBorder),
                            ) {
                                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.measures_delete_btn),
                                        style = MaterialTheme.typography.labelMedium,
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

        pendingDelete?.let { record ->
            val valueStr = formatValueWithUnit(record.kind, record.value, unitKg, unitCm)
            val dateStr = formatJalaliDate(record.at, zoneId)
            BadansaziBottomSheetOverlay(
                title = stringResource(R.string.measures_delete_confirm_title),
                onDismiss = { pendingDelete = null },
                sheetTag = "measure_delete_confirm_sheet",
                footer = {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.measures_delete_confirm_yes),
                        enabled = !isWorking,
                        onClick = {
                            scope.launch {
                                isWorking = true
                                try {
                                    val res = onDeleteMeasurement(record.id)
                                    if (res == SaveResult.SAVED) {
                                        pendingDelete = null
                                        feedbackErrorRes = null
                                    } else {
                                        pendingDelete = null
                                        feedbackErrorRes = res.messageRes()
                                    }
                                } finally {
                                    isWorking = false
                                }
                            }
                        },
                        modifier = Modifier.testTag("measure_delete_confirm_yes"),
                    )
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.cancel),
                        onClick = { pendingDelete = null },
                    )
                },
            ) {
                Text(
                    text = stringResource(R.string.measures_delete_confirm_body, valueStr, dateStr),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                )
            }
        }
    }
}
