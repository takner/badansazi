package tech.levian.body.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.R
import tech.levian.body.model.DumbbellEntryMode
import tech.levian.body.model.LoadType
import tech.levian.body.model.TimerKind
import tech.levian.body.ui.components.*
import tech.levian.body.ui.theme.BadansaziTheme
import tech.levian.body.ui.theme.BadansaziThemeTokens
import tech.levian.body.ui.theme.DarkBadansaziColors
import tech.levian.body.ui.theme.LightBadansaziColors

/**
 * Verifies B2 design system components in Light & Dark themes and all 5 SES-06 LoadType labels.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class DesignSystemScreenshotTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    @Test fun workSetTextContrast() {
        for (colors in listOf(LightBadansaziColors, DarkBadansaziColors)) with(colors) {
            val pairs = listOf(
                accentInk to accent, accentInk to accentEnd, accent to accentSoft, inkFaint to bgSubtle,
                easyInk to easyBg, okInk to okBg, hardInk to hardBg, painInk to painBg,
                (if (isDark) bg else accentInk) to clusterAccent, clusterAccent to clusterSoft,
            )
            for ((ink, surface) in pairs) {
                val a = ink.luminance() + 0.05f
                val b = surface.luminance() + 0.05f
                val ratio = maxOf(a, b) / minOf(a, b)
                assertTrue("Contrast of $ink on $surface is $ratio", ratio >= 4.5f)
            }
        }
    }

    @Test fun designSystemLight() {
        compose.setContent { DesignSystemShowcase(darkTheme = false) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b2-design-system-light-360x800.png")
    }

    @Test fun designSystemDark() {
        compose.setContent { DesignSystemShowcase(darkTheme = true) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b2-design-system-dark-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun designSystemLargeFont() {
        compose.setContent { DesignSystemShowcase(darkTheme = false) }
        compose.onRoot().captureRoboImage("src/test/screenshots/b2-design-system-130-360x800.png")
    }
}

@Composable
private fun DesignSystemShowcase(darkTheme: Boolean) {
    BadansaziTheme(darkTheme = darkTheme) {
        val colors = BadansaziThemeTokens.colors
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_background),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text("سامانهٔ طراحی بدن‌سازی", style = MaterialTheme.typography.titleLarge, color = colors.ink)
                }
                PainActionButton(onClick = {})
            }

            // All 5 SES-06 LoadTypes + signed Bodyweight + single/both hands
            LoadValueWithLabel(loadGrams = 12_500, loadType = LoadType.PER_HAND, implementCount = 2, dumbbellMode = DumbbellEntryMode.PER_HAND)
            LoadValueWithLabel(loadGrams = 12_500, loadType = LoadType.PER_HAND, implementCount = 2, dumbbellMode = DumbbellEntryMode.BOTH_HANDS)
            LoadValueWithLabel(loadGrams = 17_500, loadType = LoadType.PER_HAND, implementCount = 1, dumbbellMode = DumbbellEntryMode.BOTH_HANDS)
            LoadValueWithLabel(loadGrams = 70_000, loadType = LoadType.TOTAL, barWeightGrams = 20_000)
            LoadValueWithLabel(loadGrams = 80_000, loadType = LoadType.PLATES_ADDED)
            LoadValueWithLabel(loadGrams = 45_000, loadType = LoadType.MACHINE_STACK)
            LoadValueWithLabel(loadGrams = 0, loadType = LoadType.BODYWEIGHT)
            LoadValueWithLabel(loadGrams = 10_000, loadType = LoadType.BODYWEIGHT)
            LoadValueWithLabel(loadGrams = -20_000, loadType = LoadType.BODYWEIGHT)

            RatingButtonsRow(enabled = true, onRate = {}, armingDelayMs = 0L)

            RestTimerDock(
                kind = TimerKind.REST,
                remainingSeconds = 76,
                totalSeconds = 90,
                canUndo = true,
                canEditLast = true,
                onAdjustSeconds = {},
                onSkip = {},
                onUndo = {},
                onEditLast = {},
            )
        }
    }
}
