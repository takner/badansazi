package tech.levian.body.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.model.DumbbellEntryMode
import tech.levian.body.model.Equipment
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.format.formatWeightKg
import tech.levian.body.ui.theme.BadansaziThemeTokens

private val STEP_PRESETS_GRAMS = listOf(1_250, 2_500, 5_000, 10_000)
private val BAR_WEIGHT_PRESETS_GRAMS = listOf(10_000, 15_000, 20_000)

/**
 * Reusable Equipment & Dumbbell Entry Mode editor (ONB-03, ONB-06).
 * Used both inside Onboarding Step 4 and as a standalone editor from Home.
 */
@Composable
fun EquipmentEditorContent(
    items: List<Equipment>,
    dumbbellMode: DumbbellEntryMode,
    onDumbbellModeChange: (DumbbellEntryMode) -> Unit,
    onItemChange: (Equipment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    var expandedItemId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Dumbbell entry mode card (ONB-03)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.bgElev)
                .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.equip_dumbbell_mode_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModeChoiceButton(
                    label = stringResource(R.string.load_per_hand),
                    selected = dumbbellMode == DumbbellEntryMode.PER_HAND,
                    tag = "dumbbell_mode_per_hand",
                    onClick = { onDumbbellModeChange(DumbbellEntryMode.PER_HAND) },
                    modifier = Modifier.weight(1f),
                )
                ModeChoiceButton(
                    label = stringResource(R.string.load_both_hands),
                    selected = dumbbellMode == DumbbellEntryMode.BOTH_HANDS,
                    tag = "dumbbell_mode_both_hands",
                    onClick = { onDumbbellModeChange(DumbbellEntryMode.BOTH_HANDS) },
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = stringResource(R.string.equip_dumbbell_mode_note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
        }

        // Equipment availability and weight-step cards
        items.forEach { gear ->
            val isExpanded = expandedItemId == gear.id
            val hasWeightSteps = gear.maxGrams > 0 && gear.stepGrams > 1
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.bgElev)
                    .border(
                        1.dp,
                        if (gear.available) colors.border else colors.border.copy(alpha = 0.55f),
                        RoundedCornerShape(10.dp),
                    )
                    .padding(12.dp)
                    .testTag("equipment_row_${gear.id}"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = gear.nameFa,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (gear.available) colors.ink else colors.inkFaint,
                        )
                        if (hasWeightSteps) {
                            val parts = buildList {
                                add(stringResource(R.string.equip_step_summary, formatWeightKg(gear.stepGrams)))
                                gear.barWeightGrams?.let { bar ->
                                    add(stringResource(R.string.equip_bar_summary, formatWeightKg(bar)))
                                }
                            }
                            Text(
                                text = parts.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted,
                            )
                        } else {
                            Text(
                                text = stringResource(
                                    if (gear.available) R.string.equip_available else R.string.equip_unavailable,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted,
                            )
                        }
                    }

                    if (hasWeightSteps && gear.available) {
                        Surface(
                            onClick = { expandedItemId = if (isExpanded) null else gear.id },
                            modifier = Modifier
                                .heightIn(min = 42.dp)
                                .testTag("equipment_edit_${gear.id}"),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.bgSubtle,
                            border = BorderStroke(1.dp, colors.border),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(
                                        if (isExpanded) R.string.equip_done_steps else R.string.equip_edit_steps,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.ink,
                                )
                            }
                        }
                    }

                    Switch(
                        checked = gear.available,
                        onCheckedChange = { checked -> onItemChange(gear.copy(available = checked)) },
                        modifier = Modifier.testTag("equipment_toggle_${gear.id}"),
                    )
                }

                if (isExpanded && gear.available && hasWeightSteps) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.equip_step_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkMuted,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            STEP_PRESETS_GRAMS.forEach { preset ->
                                val selected = gear.stepGrams == preset
                                Surface(
                                    onClick = { onItemChange(gear.copy(stepGrams = preset)) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .testTag("equipment_step_${gear.id}_$preset"),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) colors.accent else colors.bgSubtle,
                                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = formatWeightKg(preset),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) colors.accentInk else colors.ink,
                                        )
                                    }
                                }
                            }
                        }

                        if (gear.barWeightGrams != null) {
                            Text(
                                text = stringResource(R.string.equip_bar_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.inkMuted,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BAR_WEIGHT_PRESETS_GRAMS.forEach { barPreset ->
                                    val selected = gear.barWeightGrams == barPreset
                                    Surface(
                                        onClick = {
                                            onItemChange(
                                                gear.copy(
                                                    barWeightGrams = barPreset,
                                                    minGrams = barPreset,
                                                ),
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                            .testTag("equipment_bar_${gear.id}_$barPreset"),
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) colors.accent else colors.bgSubtle,
                                        border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = formatWeightKg(barPreset),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) colors.accentInk else colors.ink,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EquipmentEditorScreen(
    initialItems: List<Equipment>,
    initialDumbbellMode: DumbbellEntryMode,
    onSave: (List<Equipment>, DumbbellEntryMode) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    var draftItems by remember(initialItems) { mutableStateOf(initialItems) }
    var draftMode by remember(initialDumbbellMode) { mutableStateOf(initialDumbbellMode) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("equipment_editor_screen"),
    ) {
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
                    .testTag("equipment_back_button"),
                shape = RoundedCornerShape(8.dp),
                color = colors.bgSubtle,
                border = BorderStroke(1.dp, colors.border),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.preview_back), style = MaterialTheme.typography.labelMedium, color = colors.ink)
                }
            }
            Text(
                text = stringResource(R.string.equip_screen_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
        ) {
            EquipmentEditorContent(
                items = draftItems,
                dumbbellMode = draftMode,
                onDumbbellModeChange = { draftMode = it },
                onItemChange = { updated ->
                    draftItems = draftItems.map { if (it.id == updated.id) updated else it }
                },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgDock)
                .border(1.dp, colors.border)
                .navigationBarsPadding()
                .imePadding()
                .padding(14.dp),
        ) {
            BadansaziPrimaryButton(
                text = stringResource(R.string.equip_save_changes),
                onClick = { onSave(draftItems, draftMode) },
                modifier = Modifier.testTag("equipment_save_button"),
            )
        }
    }
}

@Composable
private fun ModeChoiceButton(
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
        color = if (selected) colors.accent else colors.bgSubtle,
        border = BorderStroke(1.5.dp, if (selected) colors.accent else colors.border),
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                color = if (selected) colors.accentInk else colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
