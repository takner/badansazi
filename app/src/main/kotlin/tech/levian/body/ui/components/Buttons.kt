package tech.levian.body.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tech.levian.body.R
import tech.levian.body.model.DumbbellEntryMode
import tech.levian.body.model.LoadType
import tech.levian.body.model.SetRating
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziIcons
import tech.levian.body.ui.theme.BadansaziThemeTokens

/** Primary thumb-reach action button (>= 56dp, modern gradient coral-flame surface). */
@Composable
fun BadansaziPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color? = null,
    contentColor: Color? = null,
    icon: ImageVector? = null,
) {
    val colors = BadansaziThemeTokens.colors
    val fg = contentColor ?: colors.accentInk
    val shape = RoundedCornerShape(16.dp)
    val bgModifier = if (containerColor != null) {
        Modifier.background(if (enabled) containerColor else containerColor.copy(alpha = 0.42f))
    } else {
        Modifier.background(
            Brush.horizontalGradient(
                if (enabled) listOf(colors.accent, colors.accentEnd)
                else listOf(colors.accent.copy(alpha = 0.42f), colors.accentEnd.copy(alpha = 0.42f)),
            ),
        )
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BadansaziThemeTokens.touchMin)
            .clip(shape),
        shape = shape,
        color = Color.Transparent,
        contentColor = if (enabled) fg else fg.copy(alpha = 0.8f),
        shadowElevation = if (enabled) 4.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BadansaziThemeTokens.touchMin)
                .then(bgModifier)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) fg else fg.copy(alpha = 0.8f),
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = if (enabled) fg else fg.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Secondary modern tonal button (>= 56dp, soft surface + subtle hairline border). */
@Composable
fun BadansaziSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    strongBorder: Boolean = true,
    icon: ImageVector? = null,
) {
    val colors = BadansaziThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BadansaziThemeTokens.touchMin),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (strongBorder) colors.borderStrong else colors.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.bgElev,
            contentColor = colors.ink,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Distinct "I had pain" pill button kept away from rating buttons so it is never hit by accident (SES-05).
 */
@Composable
fun PainActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 44.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .testTag("pain_button"),
        shape = RoundedCornerShape(999.dp),
        color = colors.painBg,
        contentColor = colors.painInk,
        border = BorderStroke(1.dp, colors.painBorder.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = BadansaziIcons.AlertTriangle,
                contentDescription = null,
                tint = colors.painInk,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = stringResource(R.string.pain_button),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = colors.painInk,
                maxLines = 1,
            )
        }
    }
}

/**
 * Three one-tap rating buttons: Easy / OK / Hard (SES-03, SES-04).
 * Includes the 400ms arming delay after appearing (TMR-01) to prevent accidental taps
 * when switching from rest timer back to set logging.
 */
@Composable
fun RatingButtonsRow(
    enabled: Boolean,
    onRate: (SetRating) -> Unit,
    modifier: Modifier = Modifier,
    armKey: Any? = Unit,
    armingDelayMs: Long = 400L,
) {
    val colors = BadansaziThemeTokens.colors
    var armed by remember(armKey) { mutableStateOf(armingDelayMs <= 0L) }
    LaunchedEffect(armKey, armingDelayMs) {
        if (armingDelayMs > 0L) {
            armed = false
            delay(armingDelayMs)
            armed = true
        } else {
            armed = true
        }
    }
    val interactive = enabled && armed

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RatingButtonCard(
            title = stringResource(R.string.rating_easy),
            subtitle = stringResource(R.string.rating_easy_sub),
            containerColor = colors.easyBg,
            borderColor = colors.easyBorder.copy(alpha = 0.55f),
            textColor = colors.easyInk,
            enabled = interactive,
            visualEnabled = enabled,
            tag = "rate_easy",
            onClick = { onRate(SetRating.EASY) },
            modifier = Modifier.weight(1f),
        )
        RatingButtonCard(
            title = stringResource(R.string.rating_ok),
            subtitle = stringResource(R.string.rating_ok_sub),
            containerColor = colors.okBg,
            borderColor = colors.okBorder,
            textColor = colors.okInk,
            enabled = interactive,
            visualEnabled = enabled,
            tag = "rate_ok",
            onClick = { onRate(SetRating.OK) },
            modifier = Modifier.weight(1f),
        )
        RatingButtonCard(
            title = stringResource(R.string.rating_hard),
            subtitle = stringResource(R.string.rating_hard_sub),
            containerColor = colors.hardBg,
            borderColor = colors.hardBorder.copy(alpha = 0.55f),
            textColor = colors.hardInk,
            enabled = interactive,
            visualEnabled = enabled,
            tag = "rate_hard",
            onClick = { onRate(SetRating.HARD) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RatingButtonCard(
    title: String,
    subtitle: String,
    containerColor: Color,
    borderColor: Color,
    textColor: Color,
    enabled: Boolean,
    visualEnabled: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 68.dp)
            .alpha(if (visualEnabled) 1f else 0.42f)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = textColor,
        border = BorderStroke(1.2.dp, borderColor),
        shadowElevation = if (visualEnabled) 2.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = textColor.copy(alpha = 0.82f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Full-width modern Weight stepper card: large tabular Persian weight in center (tap opens keypad),
 * flanked by >= 56dp +step / -step buttons, with the mandatory SES-06 LoadType label in the header.
 */
@Composable
fun WeightStepperRow(
    loadGrams: Int?,
    loadType: LoadType,
    stepDisplayGrams: Int,
    canStepUp: Boolean,
    canStepDown: Boolean,
    onStepUp: () -> Unit,
    onStepDown: () -> Unit,
    onOpenKeypad: () -> Unit,
    modifier: Modifier = Modifier,
    implementCount: Int = 2,
    dumbbellMode: DumbbellEntryMode = DumbbellEntryMode.PER_HAND,
    barWeightGrams: Int? = null,
    locked: Boolean = false,
) {
    val colors = BadansaziThemeTokens.colors
    val valueText = when {
        loadGrams == null -> stringResource(R.string.load_empty_dash)
        loadType == LoadType.BODYWEIGHT -> formatWeightKg(loadGrams, showPlusSign = true)
        else -> {
            val shown = displayGramsForMode(loadGrams, loadType, implementCount, dumbbellMode)
            formatWeightKg(shown)
        }
    }
    val subText = when {
        loadGrams == null -> stringResource(R.string.load_empty_hint)
        else -> stringResource(R.string.load_tap_for_keypad)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.bgElev)
            .border(
                width = if (loadGrams == null) 1.5.dp else 1.dp,
                color = if (loadGrams == null) colors.accent else colors.border,
                shape = RoundedCornerShape(18.dp),
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.session_weight_header),
                style = MaterialTheme.typography.titleSmall,
                color = colors.inkMuted,
            )
            LoadMeaningText(
                loadType = loadType,
                loadGrams = loadGrams,
                implementCount = implementCount,
                dumbbellMode = dumbbellMode,
                barWeightGrams = barWeightGrams,
                emphasized = true,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepperSquareButton(
                symbol = "+",
                stepText = formatWeightKg(stepDisplayGrams),
                enabled = !locked && canStepUp,
                cd = stringResource(R.string.cd_increase_weight),
                tag = "weight_plus",
                onClick = onStepUp,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 60.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.bgSubtle)
                    .clickable(enabled = !locked, role = Role.Button, onClick = onOpenKeypad)
                    .testTag("weight_display")
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 34.sp, lineHeight = 38.sp),
                        color = if (loadGrams == null) colors.accent else colors.ink,
                        maxLines = 1,
                    )
                    Text(
                        text = subText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            StepperSquareButton(
                symbol = "−",
                stepText = formatWeightKg(stepDisplayGrams),
                enabled = !locked && canStepDown,
                cd = stringResource(R.string.cd_decrease_weight),
                tag = "weight_minus",
                onClick = onStepDown,
            )
        }
    }
}

/** Full-width modern Reps stepper card: large tabular Persian reps in center, flanked by ±1 buttons. */
@Composable
fun RepsStepperRow(
    reps: Int,
    headerTitle: String,
    rangeHint: String,
    minReps: Int,
    onStepUp: () -> Unit,
    onStepDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headerTitle,
                style = MaterialTheme.typography.titleSmall,
                color = colors.inkMuted,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.bgSubtle)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = rangeHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepperSquareButton(
                symbol = "+",
                stepText = formatPersianInt(1),
                enabled = reps < 99,
                cd = stringResource(R.string.cd_increase_reps),
                tag = "reps_plus",
                onClick = onStepUp,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 58.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.bgSubtle)
                    .testTag("reps_display")
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formatPersianInt(reps),
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 34.sp, lineHeight = 38.sp),
                        color = colors.ink,
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(R.string.unit_reps),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                    )
                }
            }
            StepperSquareButton(
                symbol = "−",
                stepText = formatPersianInt(1),
                enabled = reps > minReps,
                cd = stringResource(R.string.cd_decrease_reps),
                tag = "reps_minus",
                onClick = onStepDown,
            )
        }
    }
}

@Composable
private fun StepperSquareButton(
    symbol: String,
    stepText: String,
    enabled: Boolean,
    cd: String,
    tag: String,
    onClick: () -> Unit,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .width(64.dp)
            .heightIn(min = 60.dp)
            .alpha(if (enabled) 1f else 0.32f)
            .semantics { contentDescription = cd }
            .testTag(tag),
        shape = RoundedCornerShape(14.dp),
        color = colors.bgSubtle,
        contentColor = colors.ink,
        border = BorderStroke(1.dp, colors.borderStrong),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = symbol,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = colors.ink,
            )
            Text(
                text = stepText,
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted,
                maxLines = 1,
            )
        }
    }
}
