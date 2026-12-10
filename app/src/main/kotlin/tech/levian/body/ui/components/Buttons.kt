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
import androidx.compose.ui.graphics.Color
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
import tech.levian.body.ui.theme.BadansaziThemeTokens

/** Primary thumb-reach action button (>= 56dp, Direction A signal orange). */
@Composable
fun BadansaziPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color? = null,
    contentColor: Color? = null,
) {
    val colors = BadansaziThemeTokens.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BadansaziThemeTokens.touchMin),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor ?: colors.accent,
            contentColor = contentColor ?: colors.accentInk,
            disabledContainerColor = (containerColor ?: colors.accent).copy(alpha = 0.42f),
            disabledContentColor = (contentColor ?: colors.accentInk).copy(alpha = 0.8f),
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Secondary quiet button (>= 56dp, elevated surface + crisp border). */
@Composable
fun BadansaziSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    strongBorder: Boolean = true,
) {
    val colors = BadansaziThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BadansaziThemeTokens.touchMin),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(if (strongBorder) 1.5.dp else 1.dp, if (strongBorder) colors.borderStrong else colors.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.bgElev,
            contentColor = colors.ink,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Distinct "I had pain" button kept away from rating buttons so it is never hit by accident (SES-05).
 */
@Composable
fun PainActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = BadansaziThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("pain_button"),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.5.dp, colors.painBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.painBg,
            contentColor = colors.painInk,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = stringResource(R.string.pain_button),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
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
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RatingButtonCard(
            title = stringResource(R.string.rating_easy),
            subtitle = stringResource(R.string.rating_easy_sub),
            containerColor = colors.easyBg,
            borderColor = colors.easyBorder,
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
            borderColor = colors.hardBorder,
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
            .heightIn(min = 66.dp)
            .alpha(if (visualEnabled) 1f else 0.45f)
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        contentColor = textColor,
        border = BorderStroke(1.5.dp, borderColor),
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
                color = textColor.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Direction A full-width Weight stepper row: large tabular Persian weight in center (tap opens keypad),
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

    Column(modifier = modifier.fillMaxWidth()) {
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
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.bgElev)
                    .border(
                        width = if (loadGrams == null) 2.dp else 1.5.dp,
                        color = if (loadGrams == null) colors.accent else colors.border,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .clickable(enabled = !locked, role = Role.Button, onClick = onOpenKeypad)
                    .testTag("weight_display")
                    .padding(horizontal = 8.dp, vertical = 4.dp),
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

/** Direction A full-width Reps stepper row: large tabular Persian reps in center, flanked by ±1 buttons. */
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
    Column(modifier = modifier.fillMaxWidth()) {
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
            Text(
                text = rangeHint,
                style = MaterialTheme.typography.labelMedium,
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.bgElev)
                    .border(1.5.dp, colors.border, RoundedCornerShape(10.dp))
                    .testTag("reps_display")
                    .padding(horizontal = 8.dp, vertical = 4.dp),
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
            .width(62.dp)
            .heightIn(min = 60.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .semantics { contentDescription = cd }
            .testTag(tag),
        shape = RoundedCornerShape(10.dp),
        color = colors.bgElev,
        contentColor = colors.ink,
        border = BorderStroke(1.5.dp, colors.borderStrong),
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
