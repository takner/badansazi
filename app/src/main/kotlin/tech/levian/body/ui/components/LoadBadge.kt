package tech.levian.body.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.model.DumbbellEntryMode
import tech.levian.body.model.LoadType
import tech.levian.body.ui.format.displayGramsForMode
import tech.levian.body.ui.format.formatWeightKg
import tech.levian.body.ui.format.loadTypeLabel
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Displays a numeric load value paired with its mandatory SES-06 LoadType label.
 * Guarantees no weight number is ever rendered without its unit and meaning.
 */
@Composable
fun LoadValueWithLabel(
    loadGrams: Int?,
    loadType: LoadType,
    modifier: Modifier = Modifier,
    implementCount: Int = 2,
    dumbbellMode: DumbbellEntryMode = DumbbellEntryMode.PER_HAND,
    barWeightGrams: Int? = null,
) {
    val colors = BadansaziThemeTokens.colors
    val meaning = loadTypeLabel(
        loadType = loadType,
        grams = loadGrams,
        implementCount = implementCount,
        dumbbellMode = dumbbellMode,
        barWeightGrams = barWeightGrams,
    )
    val valueText = when {
        loadGrams == null -> stringResource(R.string.load_empty_dash)
        loadType == LoadType.BODYWEIGHT && loadGrams == 0 -> stringResource(R.string.load_bodyweight)
        loadType == LoadType.BODYWEIGHT -> "${formatWeightKg(loadGrams, showPlusSign = true)} ${stringResource(R.string.unit_kg_short)}"
        else -> {
            val display = displayGramsForMode(loadGrams, loadType, implementCount, dumbbellMode)
            "${formatWeightKg(display)} ${stringResource(R.string.unit_kg_short)}"
        }
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = valueText,
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            maxLines = 1,
        )
        if (!(loadType == LoadType.BODYWEIGHT && loadGrams == 0)) {
            Text(
                text = meaning,
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Compact inline badge for LoadType meaning (used in preview rows and headers). */
@Composable
fun LoadMeaningText(
    loadType: LoadType,
    modifier: Modifier = Modifier,
    loadGrams: Int? = null,
    implementCount: Int = 2,
    dumbbellMode: DumbbellEntryMode = DumbbellEntryMode.PER_HAND,
    barWeightGrams: Int? = null,
    emphasized: Boolean = true,
) {
    val colors = BadansaziThemeTokens.colors
    val label = loadTypeLabel(
        loadType = loadType,
        grams = loadGrams,
        implementCount = implementCount,
        dumbbellMode = dumbbellMode,
        barWeightGrams = barWeightGrams,
    )
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (emphasized) colors.accent else colors.inkMuted,
        fontWeight = if (emphasized) FontWeight.ExtraBold else FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
