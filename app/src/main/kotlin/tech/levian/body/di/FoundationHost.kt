package tech.levian.body.di

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.platform.RestControls

/** Replacing the implementation here does not change AppRoot's signature. */
@Composable
fun FoundationHost(content: @Composable (AppContainer) -> Unit) {
    val application = LocalContext.current.applicationContext as GymApplication
    val real by produceState<AppContainer?>(null, application) { value = application.dependencies.await() }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = if (androidx.compose.foundation.isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
            ProvideTextStyle(TextStyle(fontFamily = FontFamily(Font(R.font.vazirmatn_regular)))) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        real?.let { actual ->
                            BuildDependencies(actual) { selected ->
                                if (selected === actual) RestControls(application, selected)
                                content(selected)
                            }
                        }
                    }
                }
            }
        }
    }
}
