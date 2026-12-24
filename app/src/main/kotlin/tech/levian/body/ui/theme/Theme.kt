package tech.levian.body.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

val BadansaziShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

object BadansaziThemeTokens {
    val colors: BadansaziColors
        @Composable get() = LocalBadansaziColors.current

    val touchMin = 56.dp
}

private fun BadansaziColors.toMaterialColorScheme() = if (isDark) {
    darkColorScheme(
        primary = accent,
        onPrimary = accentInk,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        secondary = clusterAccent,
        onSecondary = bg,
        secondaryContainer = clusterSoft,
        onSecondaryContainer = clusterAccent,
        error = painBorder,
        onError = painSolidInk,
        errorContainer = painBg,
        onErrorContainer = painInk,
        background = bg,
        onBackground = ink,
        surface = bgElev,
        onSurface = ink,
        surfaceVariant = bgSubtle,
        onSurfaceVariant = inkMuted,
        outline = border,
        outlineVariant = border,
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = accentInk,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        secondary = clusterAccent,
        onSecondary = accentInk,
        secondaryContainer = clusterSoft,
        onSecondaryContainer = clusterAccent,
        error = painBorder,
        onError = painSolidInk,
        errorContainer = painBg,
        onErrorContainer = painInk,
        background = bg,
        onBackground = ink,
        surface = bgElev,
        onSurface = ink,
        surfaceVariant = bgSubtle,
        onSurfaceVariant = inkMuted,
        outline = border,
        outlineVariant = border,
    )
}

@Composable
fun BadansaziTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkBadansaziColors else LightBadansaziColors
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalBadansaziColors provides palette,
    ) {
        MaterialTheme(
            colorScheme = palette.toMaterialColorScheme(),
            typography = BadansaziTypography,
            shapes = BadansaziShapes,
            content = content,
        )
    }
}
